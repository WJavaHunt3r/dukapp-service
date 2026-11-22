package com.ktk.dukappservice.data.mailing;

import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.data.users.UserService;
import com.ktk.dukappservice.service.microsoft.MicrosoftService;
import org.jsoup.Jsoup;
import org.jsoup.safety.Safelist;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Mailings to the members (users with {@code User.member}) and the other recipients outside the app
 * ({@link MailingExtraRecipientService}). The message is written in a rich text box, so it arrives
 * as HTML: it is cleaned of anything but formatting before it is stored or sent. The recipients are in blind copy of
 * mails sent in batches, from the mailing mailbox ({@code microsoft.app.mailingMail}).
 */
@Service
public class MailingService {
    private static final Logger LOG = LoggerFactory.getLogger(MailingService.class);
    /** Graph accepts up to 500 recipients per mail; smaller batches keep one failure from costing everybody. */
    static final int BATCH_SIZE = 50;
    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    private final UserService userService;
    private final MicrosoftService microsoftService;
    private final MailingRepository repository;
    private final MailingExtraRecipientService extraRecipients;

    public MailingService(UserService userService, MicrosoftService microsoftService, MailingRepository repository,
                          MailingExtraRecipientService extraRecipients) {
        this.userService = userService;
        this.microsoftService = microsoftService;
        this.repository = repository;
        this.extraRecipients = extraRecipients;
    }

    /**
     * {@code addresses} all usable addresses, each once (members first, then the other recipients);
     * {@code withoutEmail} the names of members that have none; {@code extra} how many of the addresses come only
     * from the other recipients (one that is also a member's address counts as the member's).
     */
    public record Recipients(List<String> addresses, List<String> withoutEmail, int extra) {
        public int membersWithoutEmail() {
            return withoutEmail.size();
        }

        public int members() {
            return addresses.size() - extra + withoutEmail.size();
        }
    }

    static boolean isAddress(String text) {
        return EMAIL.matcher(text).matches();
    }

    /** The addresses of the members and the other recipients, each once; members without a usable address are only counted. */
    public Recipients recipients() {
        Map<String, String> byLowerCase = new LinkedHashMap<>();
        List<String> without = new ArrayList<>();
        for (User user : userService.findMembers()) {
            String email = user.getEmail() == null ? "" : user.getEmail().strip();
            if (!EMAIL.matcher(email).matches()) {
                without.add(user.getFullName());
            } else {
                byLowerCase.putIfAbsent(email.toLowerCase(), email);
            }
        }
        int extra = 0;
        for (String address : extraRecipients.addresses()) {
            if (byLowerCase.putIfAbsent(address.toLowerCase(), address) == null) {
                extra++;
            }
        }
        return new Recipients(new ArrayList<>(byLowerCase.values()), without, extra);
    }

    /** Keeps formatting (bold, italic, underline, lists, headings, quotes, links, colors) and drops everything else. */
    public static String clean(String html) {
        Safelist safelist = Safelist.relaxed()
                .removeTags("img", "table", "caption", "col", "colgroup", "tbody", "td", "tfoot", "th", "thead", "tr")
                .addTags("s", "span")
                .addAttributes("span", "style")
                .addAttributes("p", "style")
                .addAttributes("a", "target")
                .addProtocols("a", "href", "http", "https", "mailto");
        return Jsoup.clean(html == null ? "" : html, "", safelist, new org.jsoup.nodes.Document.OutputSettings().prettyPrint(false));
    }

    private String requireMailbox() {
        if (!microsoftService.isMailingConfigured()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "The mailing mailbox is not set on the server.");
        }
        return microsoftService.getMailingAddress();
    }

    private static void validate(String subject, String html) {
        if (subject == null || subject.isBlank() || subject.length() > 200) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The subject needs 1 to 200 characters.");
        }
        if (Jsoup.parse(html == null ? "" : html).text().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The message is empty.");
        }
    }

    private static String wrap(String cleanedBody) {
        return "<div style=\"font-family:Segoe UI,Arial,sans-serif;font-size:15px;line-height:1.5;color:#222\">" + cleanedBody + "</div>"
                + "<hr style=\"border:none;border-top:1px solid #ddd;margin-top:24px\">"
                + "<p style=\"font-size:12px;color:#777\">Ezt a levelet a közösség levelezőlistájáról kapod. / "
                + "You get this message from the community's mailing list.</p>";
    }

    /** Sends the mailing to one address, the sender's, to see how it looks. Nothing is stored. */
    public void sendTest(String subject, String html, User sender) {
        validate(subject, html);
        String from = requireMailbox();
        if (sender.getEmail() == null || !EMAIL.matcher(sender.getEmail().strip()).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Your own account has no e-mail address to send the test to.");
        }
        try {
            microsoftService.sendMailing("[Teszt] " + subject.strip(), wrap(clean(html)), List.of(sender.getEmail().strip()), List.of());
        } catch (Exception e) {
            LOG.error("Test mailing failed (from {})", from, e);
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "The test mail could not be sent: " + e.getClass().getSimpleName());
        }
    }

    /** Sends the mailing to all members and the other recipients and records it. Batches that fail are counted, the others still go out. */
    public Mailing send(String subject, String html, User sender) {
        validate(subject, html);
        String from = requireMailbox();
        Recipients recipients = recipients();
        if (recipients.addresses().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "There are no recipients with an e-mail address.");
        }
        String cleaned = clean(html);
        String body = wrap(cleaned);
        int failed = 0;
        List<String> addresses = recipients.addresses();
        for (int start = 0; start < addresses.size(); start += BATCH_SIZE) {
            List<String> batch = addresses.subList(start, Math.min(start + BATCH_SIZE, addresses.size()));
            try {
                microsoftService.sendMailing(subject.strip(), body, List.of(from), batch);
            } catch (Exception e) {
                failed += batch.size();
                LOG.error("Mailing batch of {} addresses failed (from {})", batch.size(), from, e);
            }
        }
        Mailing mailing = new Mailing();
        mailing.setSubject(subject.strip());
        mailing.setBodyHtml(cleaned);
        mailing.setSentBy(sender);
        mailing.setSentDateTime(LocalDateTime.now());
        mailing.setRecipientCount(addresses.size());
        mailing.setFailedCount(failed);
        return repository.save(mailing);
    }

    public Page<Mailing> history(Pageable pageable) {
        return repository.findAllByOrderByIdDesc(pageable);
    }
}

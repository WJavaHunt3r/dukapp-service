package com.ktk.dukappservice.data.mailing;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.*;

/**
 * The addresses outside the app that get every mailing ({@link MailingExtraRecipient}). Several can be added at once:
 * each given text may hold more addresses, separated by commas, semicolons, spaces or line breaks (as pasted from a
 * spreadsheet or an e-mail).
 */
@Service
public class MailingExtraRecipientService {

    /** Plenty for a congregation's list; keeps a wrong paste from adding thousands. */
    static final int MAX_RECIPIENTS = 1000;
    static final int MAX_NAME = 100;

    private final MailingExtraRecipientRepository repository;

    public MailingExtraRecipientService(MailingExtraRecipientRepository repository) {
        this.repository = repository;
    }

    /** What an add did: the new rows, the addresses that were listed already, and the texts that are no address. */
    public record AddResult(List<MailingExtraRecipient> added, List<String> alreadyListed, List<String> invalid) {
    }

    public List<MailingExtraRecipient> list() {
        return repository.findAllByOrderByEmailAsc();
    }

    /** The addresses, in lower case. */
    public List<String> addresses() {
        return list().stream().map(MailingExtraRecipient::getEmail).toList();
    }

    @Transactional
    public AddResult add(Collection<String> texts, String name) {
        Set<String> wanted = new LinkedHashSet<>();
        List<String> invalid = new ArrayList<>();
        for (String text : texts == null ? List.<String>of() : texts) {
            for (String part : (text == null ? "" : text).split("[,;\\s]+")) {
                String address = part.strip();
                if (address.isEmpty()) {
                    continue;
                }
                if (address.length() > 200 || !MailingService.isAddress(address)) {
                    invalid.add(address);
                } else {
                    wanted.add(address.toLowerCase(Locale.ROOT));
                }
            }
        }
        if (wanted.isEmpty() && invalid.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "No e-mail address given.");
        }
        String cleanName = name == null || name.isBlank() ? null : name.strip();
        if (cleanName != null && cleanName.length() > MAX_NAME) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The name may have at most " + MAX_NAME + " characters.");
        }

        List<String> alreadyListed = repository.findByEmailIn(wanted).stream().map(MailingExtraRecipient::getEmail).sorted().toList();
        wanted.removeAll(alreadyListed);
        if (repository.count() + wanted.size() > MAX_RECIPIENTS) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "At most " + MAX_RECIPIENTS + " other recipients can be listed.");
        }
        LocalDateTime now = LocalDateTime.now();
        List<MailingExtraRecipient> added = new ArrayList<>();
        for (String address : wanted) {
            MailingExtraRecipient recipient = new MailingExtraRecipient();
            recipient.setEmail(address);
            recipient.setName(cleanName);
            recipient.setCreateDateTime(now);
            added.add(repository.save(recipient));
        }
        return new AddResult(added, alreadyListed, invalid);
    }

    @Transactional
    public void remove(Long id) {
        MailingExtraRecipient recipient = repository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No such recipient."));
        repository.delete(recipient);
    }
}

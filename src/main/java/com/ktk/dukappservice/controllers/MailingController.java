package com.ktk.dukappservice.controllers;

import com.ktk.dukappservice.data.auditlog.AuditLogService;
import com.ktk.dukappservice.data.mailing.Mailing;
import com.ktk.dukappservice.data.mailing.MailingExtraRecipient;
import com.ktk.dukappservice.data.mailing.MailingExtraRecipientService;
import com.ktk.dukappservice.data.mailing.MailingService;
import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.data.users.UserService;
import com.ktk.dukappservice.dto.MailingDto;
import com.ktk.dukappservice.dto.MailingExtraRecipientDto;
import com.ktk.dukappservice.dto.MailingRequestDto;
import com.ktk.dukappservice.enums.AuditAction;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * The mail list of the admin menu: mailings to the members and the other recipients outside the app, written in a rich
 * text box. Needs MAILING_SEND.
 */
@RestController
@RequestMapping("/api/mailing")
@PreAuthorize("hasAuthority('MAILING_SEND')")
public class MailingController {

    private final MailingService mailingService;
    private final UserService userService;
    private final AuditLogService auditLogService;
    private final MailingExtraRecipientService extraRecipientService;

    public MailingController(MailingService mailingService, UserService userService, AuditLogService auditLogService,
                             MailingExtraRecipientService extraRecipientService) {
        this.mailingService = mailingService;
        this.userService = userService;
        this.auditLogService = auditLogService;
        this.extraRecipientService = extraRecipientService;
    }

    /**
     * How many addresses a mailing would reach ({@code count}: members and other recipients), how many members have no
     * usable address, and how many of the addresses are other recipients only ({@code extra}).
     */
    @GetMapping("/recipients")
    public ResponseEntity<?> recipients() {
        MailingService.Recipients recipients = mailingService.recipients();
        return ResponseEntity.ok(Map.of(
                "count", recipients.addresses().size(),
                "members", recipients.members(),
                "extra", recipients.extra(),
                "withoutEmail", recipients.membersWithoutEmail(),
                // So an admin can see who needs an address (the first few)
                "withoutEmailNames", recipients.withoutEmail().stream().limit(20).toList()));
    }

    /** Sends the message to the signed-in user only, to see how it looks. */
    @PostMapping("/test")
    public ResponseEntity<?> sendTest(@Valid @RequestBody MailingRequestDto body, @AuthenticationPrincipal UserDetails userDetails) {
        mailingService.sendTest(body.getSubject(), body.getBody(), userService.getCurrentUser(userDetails));
        return ResponseEntity.ok("Test sent");
    }

    /** Sends the message to all members. */
    @PostMapping
    public ResponseEntity<?> send(@Valid @RequestBody MailingRequestDto body, @AuthenticationPrincipal UserDetails userDetails) {
        User sender = userService.getCurrentUser(userDetails);
        Mailing mailing = mailingService.send(body.getSubject(), body.getBody(), sender);
        auditLogService.record(AuditAction.CREATE, "Mailing", mailing.getId(),
                Map.of("subject", mailing.getSubject(), "recipients", mailing.getRecipientCount(), "failed", mailing.getFailedCount()));
        return ResponseEntity.ok(toDto(mailing));
    }

    public record ExtraRecipientsRequest(List<String> addresses, String name) {
    }

    /** The other recipients outside the app, by address. */
    @GetMapping("/extra-recipients")
    public ResponseEntity<List<MailingExtraRecipientDto>> extraRecipients() {
        return ResponseEntity.ok(extraRecipientService.list().stream().map(MailingController::toDto).toList());
    }

    /**
     * Adds one or more addresses (each text may hold several, separated by commas, semicolons, spaces or line breaks);
     * answers which were added, which were listed already, and which texts are no address.
     */
    @PostMapping("/extra-recipients")
    public ResponseEntity<?> addExtraRecipients(@RequestBody ExtraRecipientsRequest body) {
        MailingExtraRecipientService.AddResult result = extraRecipientService.add(body.addresses(), body.name());
        return ResponseEntity.ok(Map.of(
                "added", result.added().stream().map(MailingController::toDto).toList(),
                "alreadyListed", result.alreadyListed(),
                "invalid", result.invalid()));
    }

    @DeleteMapping("/extra-recipients/{id}")
    public ResponseEntity<Void> removeExtraRecipient(@PathVariable Long id) {
        extraRecipientService.remove(id);
        return ResponseEntity.noContent().build();
    }

    private static MailingExtraRecipientDto toDto(MailingExtraRecipient r) {
        return new MailingExtraRecipientDto(r.getId(), r.getEmail(), r.getName(), r.getCreateDateTime());
    }

    @GetMapping
    public ResponseEntity<?> history(@PageableDefault(size = 20) Pageable pageable) {
        Page<Mailing> page = mailingService.history(pageable);
        return ResponseEntity.ok(page.map(this::toDto));
    }

    private MailingDto toDto(Mailing m) {
        return new MailingDto(m.getId(), m.getSubject(), m.getBodyHtml(), m.getSentBy() == null ? null : m.getSentBy().getFullName(),
                m.getSentDateTime(), m.getRecipientCount(), m.getFailedCount());
    }
}

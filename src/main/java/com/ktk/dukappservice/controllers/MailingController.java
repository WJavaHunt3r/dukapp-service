package com.ktk.dukappservice.controllers;

import com.ktk.dukappservice.data.auditlog.AuditLogService;
import com.ktk.dukappservice.data.mailing.Mailing;
import com.ktk.dukappservice.data.mailing.MailingService;
import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.data.users.UserService;
import com.ktk.dukappservice.dto.MailingDto;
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

import java.util.Map;

/** The mail list of the admin menu: mailings to the members, written in a rich text box. Needs MAILING_SEND. */
@RestController
@RequestMapping("/api/mailing")
@PreAuthorize("hasAuthority('MAILING_SEND')")
public class MailingController {

    private final MailingService mailingService;
    private final UserService userService;
    private final AuditLogService auditLogService;

    public MailingController(MailingService mailingService, UserService userService, AuditLogService auditLogService) {
        this.mailingService = mailingService;
        this.userService = userService;
        this.auditLogService = auditLogService;
    }

    /** How many members a mailing would reach, and how many members have no usable address. */
    @GetMapping("/recipients")
    public ResponseEntity<?> recipients() {
        MailingService.Recipients recipients = mailingService.recipients();
        return ResponseEntity.ok(Map.of(
                "count", recipients.addresses().size(),
                "members", recipients.members(),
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

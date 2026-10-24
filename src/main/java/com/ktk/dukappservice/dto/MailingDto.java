package com.ktk.dukappservice.dto;

import java.time.LocalDateTime;

/** A sent mailing. */
public record MailingDto(Long id, String subject, String bodyHtml, String sentByName, LocalDateTime sentDateTime,
                         int recipientCount, int failedCount) {
}

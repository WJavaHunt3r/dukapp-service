package com.ktk.dukappservice.dto;

import java.time.LocalDateTime;

/** An address outside the app that gets every mailing. */
public record MailingExtraRecipientDto(Long id, String email, String name, LocalDateTime createDateTime) {
}

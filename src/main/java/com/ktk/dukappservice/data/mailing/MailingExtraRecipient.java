package com.ktk.dukappservice.data.mailing;

import com.ktk.dukappservice.data.BaseEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * An address outside the app that gets every mailing, next to the members: people without an account (or whose
 * account is not on the mail list) who still need the messages. Added and removed by mailing managers; audit logged.
 */
@Getter
@Setter
@Entity
@Table(name = "MAILING_EXTRA_RECIPIENTS")
public class MailingExtraRecipient extends BaseEntity<MailingExtraRecipient, Long> {

    /** Stored in lower case, so the same address can't be listed twice. */
    @Column(name = "EMAIL", length = 200, nullable = false, unique = true)
    private String email;

    /** Optional: who it is, for the list (e.g. "Kovács Anna, Budapest"). */
    @Column(name = "NAME", length = 100)
    private String name;

    @Column(name = "CREATE_DATE_TIME")
    private LocalDateTime createDateTime;
}

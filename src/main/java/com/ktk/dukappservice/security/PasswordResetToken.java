package com.ktk.dukappservice.security;

import com.ktk.dukappservice.data.BaseEntity;
import com.ktk.dukappservice.data.users.User;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldNameConstants;

import java.time.Instant;

/**
 * A one-time password reset link that was e-mailed to the user. Only the SHA-256 hash of the link's secret is stored,
 * so the table alone can't be used to reset anybody's password. Deleted when used, when a newer link is sent, and once
 * expired (daily cleanup).
 */
@Entity
@Table(name = "PASSWORD_RESET_TOKENS")
@Getter
@Setter
@FieldNameConstants
@NoArgsConstructor
public class PasswordResetToken extends BaseEntity<PasswordResetToken, Long> {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "USER_ID", nullable = false)
    private User user;

    @Column(name = "TOKEN_HASH", nullable = false, unique = true, length = 64)
    private String tokenHash;

    @Column(name = "CREATED_AT", nullable = false)
    private Instant createdAt;

    @Column(name = "EXPIRES_AT", nullable = false)
    private Instant expiresAt;
}

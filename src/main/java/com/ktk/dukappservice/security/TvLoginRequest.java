package com.ktk.dukappservice.security;

import com.ktk.dukappservice.data.BaseEntity;
import com.ktk.dukappservice.data.users.User;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * A TV asking to be signed in ({@link TvLoginService}): it shows {@link #userCode} as a QR code and as text, a signed-in
 * member confirms it on their phone ({@link #approvedBy}), and the TV, polling with its secret, then gets that user's
 * tokens once. Only the SHA-256 of the TV's secret is stored. Short-lived: deleted when the TV has its tokens and once
 * expired (daily cleanup).
 */
@Entity
@Table(name = "TV_LOGIN_REQUESTS")
@Getter
@Setter
@NoArgsConstructor
public class TvLoginRequest extends BaseEntity<TvLoginRequest, Long> {

    @Column(name = "USER_CODE", nullable = false, unique = true, length = 8)
    private String userCode;

    @Column(name = "SECRET_HASH", nullable = false, unique = true, length = 64)
    private String secretHash;

    @Column(name = "DEVICE_NAME", length = 100)
    private String deviceName;

    @Column(name = "CREATED_AT", nullable = false)
    private Instant createdAt;

    @Column(name = "EXPIRES_AT", nullable = false)
    private Instant expiresAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "APPROVED_BY")
    private User approvedBy;

    @Column(name = "APPROVED_AT")
    private Instant approvedAt;
}

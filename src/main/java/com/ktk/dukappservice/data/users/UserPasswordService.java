package com.ktk.dukappservice.data.users;

import com.ktk.dukappservice.data.auditlog.AuditLogService;
import com.ktk.dukappservice.enums.AuditAction;
import com.ktk.dukappservice.security.JwtUtils;
import com.ktk.dukappservice.security.RefreshTokenRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;

/**
 * Password changes that sign the account out everywhere: the user's own change (profile → password and security) and
 * a reset through an e-mailed link ({@code PasswordResetService}). Unlike the forced first change
 * ({@code /api/auth/changePassword}), the own change needs the current password, so a stolen session can't take the
 * account. Setting a password stamps {@code User.passwordChangedAt}, which makes older access tokens invalid, and
 * deletes the refresh tokens (all, or all but the device that made the change).
 */
@Service
public class UserPasswordService {

    public static final int MIN_LENGTH = 8;

    private final UserService userService;
    private final PasswordEncoder passwordEncoder;
    private final AuditLogService auditLogService;
    private final RefreshTokenRepository refreshTokenRepository;
    private final JwtUtils jwtUtils;

    public UserPasswordService(UserService userService, PasswordEncoder passwordEncoder, AuditLogService auditLogService,
                               RefreshTokenRepository refreshTokenRepository, JwtUtils jwtUtils) {
        this.userService = userService;
        this.passwordEncoder = passwordEncoder;
        this.auditLogService = auditLogService;
        this.refreshTokenRepository = refreshTokenRepository;
        this.jwtUtils = jwtUtils;
    }

    /**
     * @param keepRefreshToken the refresh token of the device making the change: it stays signed in (null = none)
     * @return a new access token for that device (its old one stops working with the change)
     * @throws ResponseStatusException 400 when the new password is too short or the current one is wrong
     */
    public String changeOwnPassword(User user, String currentPassword, String newPassword, String keepRefreshToken) {
        checkLength(newPassword);
        if (currentPassword == null || user.getPassword() == null || !passwordEncoder.matches(currentPassword, user.getPassword())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The current password is wrong");
        }
        setNewPassword(user, newPassword, keepRefreshToken);
        auditLogService.record(AuditAction.PASSWORD_CHANGE, "User", user.getId(), null);
        return jwtUtils.generateToken(user.getUsername());
    }

    /**
     * Sets the password and signs the user out on every device except the one holding {@code keepRefreshToken}.
     *
     * @throws ResponseStatusException 400 when the password is too short (nothing is changed then)
     */
    public void setNewPassword(User user, String newPassword, String keepRefreshToken) {
        checkLength(newPassword);
        user.setPassword(passwordEncoder.encode(newPassword));
        user.setChangedPassword(true);
        user.setPasswordChangedAt(Instant.now());
        userService.save(user);
        if (keepRefreshToken == null || keepRefreshToken.isBlank()) {
            refreshTokenRepository.deleteByUserId(user.getId());
        } else {
            refreshTokenRepository.deleteOtherTokens(user.getId(), keepRefreshToken);
        }
    }

    private static void checkLength(String newPassword) {
        if (newPassword == null || newPassword.length() < MIN_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The new password must be at least " + MIN_LENGTH + " characters long");
        }
    }
}

package com.ktk.dukappservice.security;

import com.ktk.dukappservice.data.auditlog.AuditLogService;
import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.data.users.UserPasswordService;
import com.ktk.dukappservice.data.users.UserService;
import com.ktk.dukappservice.enums.AuditAction;
import com.ktk.dukappservice.service.microsoft.MicrosoftService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;

/**
 * "Forgot password" and the admin's password reset: a one-time link (`<app.webUrl>/reset-password?token=...`) is
 * e-mailed to the user, who sets a new password there. The password itself only changes when the link is used, and
 * that signs the account out on every device. A link works for {@link #VALIDITY}, only once, and a newer one replaces
 * it; the public request answers the same whether the account exists or not.
 */
@Service
public class PasswordResetService {

    private static final Logger LOG = LoggerFactory.getLogger(PasswordResetService.class);

    static final Duration VALIDITY = Duration.ofHours(1);
    /** The public request sends no new link to the same user within this time (a link was just sent). */
    static final Duration RESEND_PAUSE = Duration.ofMinutes(2);

    private final SecureRandom random = new SecureRandom();
    private final PasswordResetTokenRepository tokenRepository;
    private final UserService userService;
    private final UserPasswordService userPasswordService;
    private final MicrosoftService microsoftService;
    private final AuditLogService auditLogService;

    @Value("${app.webUrl:https://dukapp.bcc-ktk.org}")
    private String webUrl = "https://dukapp.bcc-ktk.org";

    public PasswordResetService(PasswordResetTokenRepository tokenRepository, UserService userService,
                                UserPasswordService userPasswordService, MicrosoftService microsoftService,
                                AuditLogService auditLogService) {
        this.tokenRepository = tokenRepository;
        this.userService = userService;
        this.userPasswordService = userPasswordService;
        this.microsoftService = microsoftService;
        this.auditLogService = auditLogService;
    }

    /**
     * The public "forgot password": e-mails a link when {@code usernameOrEmail} names an account with an e-mail address.
     * Never says whether it did, so nobody can probe which accounts exist; failures are only logged.
     */
    public void requestReset(String usernameOrEmail) {
        if (usernameOrEmail == null || usernameOrEmail.isBlank()) {
            return;
        }
        String name = usernameOrEmail.trim();
        Optional<User> user = userService.findByUsername(name).or(() -> userService.findByEmail(name));
        if (user.isEmpty() || !hasEmail(user.get())) {
            LOG.info("Password reset requested for an unknown account or one without e-mail");
            return;
        }
        Optional<PasswordResetToken> last = tokenRepository.findFirstByUserIdOrderByCreatedAtDesc(user.get().getId());
        if (last.isPresent() && last.get().getCreatedAt().isAfter(Instant.now().minus(RESEND_PAUSE))) {
            return;
        }
        try {
            sendResetLink(user.get(), null);
        } catch (Exception e) {
            LOG.warn("The password reset link for user {} could not be sent", user.get().getId(), e);
        }
    }

    /**
     * Creates a new link (earlier ones stop working) and e-mails it.
     *
     * @param requestedBy username of the admin who asked for it, null when the user asked
     * @throws ResponseStatusException 409 when the user has no e-mail address
     * @throws Exception when the mail could not be sent (the link is then dropped)
     */
    public void sendResetLink(User user, String requestedBy) throws Exception {
        if (!hasEmail(user)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The user has no e-mail address");
        }
        tokenRepository.deleteByUserId(user.getId());
        String secret = newSecret();
        PasswordResetToken token = new PasswordResetToken();
        token.setUser(user);
        token.setTokenHash(hash(secret));
        token.setCreatedAt(Instant.now());
        token.setExpiresAt(token.getCreatedAt().plus(VALIDITY));
        tokenRepository.save(token);
        try {
            microsoftService.sendPasswordResetLink(user, webUrl + "/reset-password?token=" + secret, VALIDITY.toMinutes());
        } catch (Exception e) {
            tokenRepository.delete(token);
            throw e;
        }
        auditLogService.record(AuditAction.PASSWORD_RESET_LINK, "User", user.getId(),
                requestedBy == null ? null : Map.of("by", requestedBy));
    }

    /** Whether the link can still be used (the reset page asks before showing the form). */
    public boolean isValid(String secret) {
        return find(secret).isPresent();
    }

    /**
     * Sets the new password, uses up the link and signs the account out everywhere.
     *
     * @throws ResponseStatusException 400 when the password is too short (the link stays usable), 410 when the link
     *                                 is unknown, used or expired
     */
    @Transactional
    public void confirm(String secret, String newPassword) {
        PasswordResetToken token = find(secret)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.GONE, "The link is invalid or has expired"));
        User user = token.getUser();
        userPasswordService.setNewPassword(user, newPassword, null);
        tokenRepository.deleteByUserId(user.getId());
        auditLogService.recordAs(user.getUsername(), AuditAction.PASSWORD_RESET, "User", user.getId(), null);
    }

    @Scheduled(cron = "0 5 3 * * ?")
    @Transactional
    public void purgeExpired() {
        tokenRepository.deleteByExpiresAtBefore(Instant.now());
    }

    private Optional<PasswordResetToken> find(String secret) {
        if (secret == null || secret.isBlank()) {
            return Optional.empty();
        }
        return tokenRepository.findByTokenHash(hash(secret.trim()))
                .filter(t -> t.getExpiresAt().isAfter(Instant.now()));
    }

    private String newSecret() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String hash(String secret) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(secret.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static boolean hasEmail(User user) {
        return user.getEmail() != null && user.getEmail().contains("@");
    }
}

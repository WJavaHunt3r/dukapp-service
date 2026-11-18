package com.ktk.dukappservice.security;

import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.enums.Permission;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Locale;
import java.util.Optional;

/**
 * Signing in a TV (Android TV / Google TV) without typing: like the device flow of OAuth. The TV starts a request and
 * shows a short code as a QR code ({@code <app.webUrl>/tv-login?code=...}) and as text; a signed-in member opens it on
 * their phone and confirms; the TV, polling with its secret, then gets that user's access and refresh tokens, once.
 * A code is valid for {@link #LIFETIME}; codes use letters and digits that can't be mixed up when typed by hand.
 */
@Service
public class TvLoginService {
    public static final Duration LIFETIME = Duration.ofMinutes(10);
    /** How often a TV should ask; it may ask more often, nothing is lost. */
    static final int POLL_SECONDS = 5;
    /** More open requests than this and starting one is refused (the start endpoint is public). */
    static final int MAX_OPEN = 500;
    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    private final TvLoginRequestRepository requests;
    private final SecureRandom random = new SecureRandom();
    private final Clock clock;

    @Autowired
    public TvLoginService(TvLoginRequestRepository requests) {
        this(requests, Clock.systemUTC());
    }

    /** For tests, which fix the time. */
    TvLoginService(TvLoginRequestRepository requests, Clock clock) {
        this.requests = requests;
        this.clock = clock;
    }

    /** What the TV gets when it starts: the code to show, its own secret for polling, and how long it is valid. */
    public record Started(String userCode, String secret, Instant expiresAt, int pollSeconds) {
    }

    /** The outcome of a poll: pending, or approved (by whom; the request is then gone). */
    public record Poll(boolean approved, User user) {
        static final Poll PENDING = new Poll(false, null);
    }

    @Transactional
    public Started start(String deviceName) {
        Instant now = clock.instant();
        if (requests.countByExpiresAtAfter(now) >= MAX_OPEN) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Too many TV sign-ins are waiting, try again later.");
        }
        String code;
        do {
            code = newCode();
        } while (requests.existsByUserCode(code));
        String secret = newSecret();
        TvLoginRequest request = new TvLoginRequest();
        request.setUserCode(code);
        request.setSecretHash(PasswordResetService.hash(secret));
        request.setDeviceName(clean(deviceName));
        request.setCreatedAt(now);
        request.setExpiresAt(now.plus(LIFETIME));
        requests.save(request);
        return new Started(code, secret, request.getExpiresAt(), POLL_SECONDS);
    }

    /** The waiting request of a code, for the phone to show before confirming (404 unknown, 410 expired or used). */
    public TvLoginRequest find(String userCode) {
        TvLoginRequest request = requests.findByUserCode(normalize(userCode))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No TV is waiting with this code."));
        if (!request.getExpiresAt().isAfter(clock.instant())) {
            throw new ResponseStatusException(HttpStatus.GONE, "The code has expired. Start again on the TV.");
        }
        return request;
    }

    /**
     * The signed-in [user] lets the TV of [userCode] in with their account. Only members ({@code MEMBER_AREA}): the TV
     * shows the live broadcasts, which are for members. 409 when it was already confirmed.
     */
    @Transactional
    public TvLoginRequest approve(String userCode, User user) {
        if (!user.hasPermission(Permission.MEMBER_AREA)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only members can sign in a TV.");
        }
        TvLoginRequest request = find(userCode);
        if (request.getApprovedBy() != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This TV has already been signed in.");
        }
        request.setApprovedBy(user);
        request.setApprovedAt(clock.instant());
        return requests.save(request);
    }

    /**
     * The TV asks whether it was confirmed. Approved: answers the user and deletes the request, so the tokens are
     * handed out once. 410 for an unknown secret or an expired request.
     */
    @Transactional
    public Poll poll(String secret) {
        Optional<TvLoginRequest> found = secret == null || secret.isBlank()
                ? Optional.empty() : requests.findBySecretHash(PasswordResetService.hash(secret.trim()));
        TvLoginRequest request = found.filter(r -> r.getExpiresAt().isAfter(clock.instant()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.GONE, "The sign-in has expired. Start again on the TV."));
        if (request.getApprovedBy() == null) {
            return Poll.PENDING;
        }
        User user = request.getApprovedBy();
        requests.delete(request);
        return new Poll(true, user);
    }

    @Scheduled(cron = "0 10 3 * * ?")
    public void purgeExpired() {
        requests.deleteByExpiresAtBefore(clock.instant());
    }

    /** "abcd-efgh", "ABCD EFGH" and "abcdefgh" are the same code. */
    static String normalize(String code) {
        return code == null ? "" : code.replaceAll("[^A-Za-z0-9]", "").toUpperCase(Locale.ROOT);
    }

    private String newCode() {
        StringBuilder code = new StringBuilder(8);
        for (int i = 0; i < 8; i++) {
            code.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }
        return code.toString();
    }

    private String newSecret() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String clean(String deviceName) {
        if (deviceName == null || deviceName.isBlank()) {
            return null;
        }
        String trimmed = deviceName.strip().replaceAll("\\p{Cntrl}", "");
        return trimmed.length() > 100 ? trimmed.substring(0, 100) : trimmed;
    }
}

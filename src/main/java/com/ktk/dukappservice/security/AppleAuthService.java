package com.ktk.dukappservice.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.data.users.UserService;
import io.jsonwebtoken.Jwts;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Duration;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * The server side of "Sign in with Apple" that needs a secret: trading the authorization code of a sign-in for a refresh
 * token, and revoking that token when the user's account is deleted (Apple requires it). Both calls are authenticated with
 * a short-lived JWT ("client secret") signed with the key created in the Apple Developer portal (Keys → Sign in with
 * Apple): {@code apple.auth.teamId}, {@code apple.auth.keyId} and {@code apple.auth.privateKeyFile} (the .p8 file; env
 * {@code APPLE_TEAM_ID}, {@code APPLE_KEY_ID}, {@code APPLE_PRIVATE_KEY_FILE}). Without them nothing here does anything.
 */
@Service
public class AppleAuthService {
    private static final Logger LOG = LoggerFactory.getLogger(AppleAuthService.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    static final String BASE = "https://appleid.apple.com";

    /** An answer of Apple's REST API. */
    public record Response(int status, String body) {
    }

    /** Sends a form to Apple; replaceable in tests. */
    public interface Http {
        Response postForm(String url, Map<String, String> form) throws Exception;
    }

    private final UserService userService;
    private final String clientId;
    private final String teamId;
    private final String keyId;
    private final PrivateKey privateKey;
    private final Http http;

    private String cachedSecret;
    private long cachedSecretExpires;

    @Autowired
    public AppleAuthService(UserService userService,
                            @Value("${apple.app.clientIds:com.ktk.dukapp}") List<String> clientIds,
                            @Value("${apple.auth.teamId:}") String teamId,
                            @Value("${apple.auth.keyId:}") String keyId,
                            @Value("${apple.auth.privateKeyFile:}") String privateKeyFile) {
        this(userService, clientIds.get(0), teamId, keyId, loadKey(privateKeyFile), new JavaHttp());
    }

    AppleAuthService(UserService userService, String clientId, String teamId, String keyId, PrivateKey privateKey, Http http) {
        this.userService = userService;
        this.clientId = clientId;
        this.teamId = teamId == null ? "" : teamId.strip();
        this.keyId = keyId == null ? "" : keyId.strip();
        this.privateKey = privateKey;
        this.http = http;
    }

    public boolean isConfigured() {
        return !teamId.isBlank() && !keyId.isBlank() && privateKey != null;
    }

    /** Trades the authorization code the app got from Apple for a refresh token; empty when not configured or Apple refuses. */
    public Optional<String> exchangeAuthorizationCode(String authorizationCode) {
        if (!isConfigured() || authorizationCode == null || authorizationCode.isBlank()) {
            return Optional.empty();
        }
        try {
            Response response = http.postForm(BASE + "/auth/token", Map.of(
                    "client_id", clientId, "client_secret", clientSecret(), "code", authorizationCode, "grant_type", "authorization_code"));
            if (response.status() != 200) {
                LOG.warn("Apple refused the authorization code: HTTP {} {}", response.status(), response.body());
                return Optional.empty();
            }
            String refresh = MAPPER.readTree(response.body()).path("refresh_token").asText("");
            return refresh.isBlank() ? Optional.empty() : Optional.of(refresh);
        } catch (Exception e) {
            LOG.warn("Could not exchange the Apple authorization code", e);
            return Optional.empty();
        }
    }

    /** Tells Apple the user no longer uses the app, so the app disappears from their "Sign in with Apple" list. */
    public boolean revoke(String refreshToken) {
        if (!isConfigured() || refreshToken == null || refreshToken.isBlank()) {
            return false;
        }
        try {
            Response response = http.postForm(BASE + "/auth/revoke", Map.of(
                    "client_id", clientId, "client_secret", clientSecret(), "token", refreshToken, "token_type_hint", "refresh_token"));
            if (response.status() == 200) {
                return true;
            }
            LOG.warn("Apple refused to revoke a token: HTTP {} {}", response.status(), response.body());
            return false;
        } catch (Exception e) {
            LOG.warn("Could not revoke an Apple token", e);
            return false;
        }
    }

    /** Revokes the stored Apple token of the user and forgets it. False when there was nothing to revoke or it failed. */
    public boolean revokeFor(User user) {
        String token = user.getAppleRefreshToken();
        if (token == null || token.isBlank() || !revoke(token)) {
            return false;
        }
        user.setAppleRefreshToken(null);
        userService.save(user);
        return true;
    }

    /** The JWT that authenticates this server to Apple, valid for 10 minutes and reused meanwhile. */
    private synchronized String clientSecret() {
        long now = System.currentTimeMillis();
        if (cachedSecret == null || now > cachedSecretExpires - 60_000) {
            cachedSecretExpires = now + Duration.ofMinutes(10).toMillis();
            cachedSecret = Jwts.builder().header().keyId(keyId).and()
                    .issuer(teamId).subject(clientId).audience().add(BASE).and()
                    .issuedAt(new Date(now)).expiration(new Date(cachedSecretExpires))
                    .signWith(privateKey, Jwts.SIG.ES256).compact();
        }
        return cachedSecret;
    }

    /** Reads the .p8 file (PKCS#8 PEM, EC key); null when no file is set or it can't be read. */
    static PrivateKey loadKey(String file) {
        if (file == null || file.isBlank()) {
            return null;
        }
        try {
            return parseKey(Files.readString(Path.of(file.strip())));
        } catch (Exception e) {
            LOG.error("The Apple private key file could not be read: {}", e.getMessage());
            return null;
        }
    }

    static PrivateKey parseKey(String pem) throws Exception {
        String base64 = pem.replaceAll("-----[A-Z ]+-----", "").replaceAll("\\s", "");
        return KeyFactory.getInstance("EC").generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(base64)));
    }

    /** The real thing: an HTTPS form post. */
    static class JavaHttp implements Http {
        private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

        @Override
        public Response postForm(String url, Map<String, String> form) throws Exception {
            String body = form.entrySet().stream()
                    .map(e -> URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8) + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                    .collect(Collectors.joining("&"));
            HttpResponse<String> response = client.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(10))
                            .header("Content-Type", "application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(body)).build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            return new Response(response.statusCode(), response.body());
        }
    }
}

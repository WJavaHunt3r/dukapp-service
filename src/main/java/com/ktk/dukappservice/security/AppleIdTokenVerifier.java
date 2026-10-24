package com.ktk.dukappservice.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigInteger;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.spec.RSAPublicKeySpec;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Checks the identity token the iOS app gets from "Sign in with Apple": its signature against Apple's published keys
 * (https://appleid.apple.com/auth/keys), the issuer, that it is meant for this app (audience = bundle id) and that it
 * hasn't expired. The result is the stable Apple user id and the e-mail address Apple vouches for.
 */
@Component
public class AppleIdTokenVerifier {
    static final String ISSUER = "https://appleid.apple.com";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** The verified identity behind a token. {@code privateEmail}: Apple's relay address, which says nothing about who the user is. */
    public record AppleIdentity(String subject, String email, boolean emailVerified, boolean privateEmail) {
    }

    /** Finds the public key Apple signed a token with; replaceable in tests. */
    public interface KeyProvider {
        PublicKey find(String keyId) throws Exception;
    }

    private final List<String> audiences;
    private final KeyProvider keys;

    @org.springframework.beans.factory.annotation.Autowired
    public AppleIdTokenVerifier(@Value("${apple.app.clientIds:com.ktk.dukapp}") List<String> audiences) {
        this(audiences, new JwksKeyProvider());
    }

    AppleIdTokenVerifier(List<String> audiences, KeyProvider keys) {
        this.audiences = audiences;
        this.keys = keys;
    }

    /** Returns the identity, or throws when the token is not valid for this app. */
    public AppleIdentity verify(String identityToken) throws Exception {
        if (identityToken == null || identityToken.isBlank()) {
            throw new IllegalArgumentException("No identity token");
        }
        String[] parts = identityToken.split("\\.");
        if (parts.length != 3) {
            throw new IllegalArgumentException("Not a JWT");
        }
        String keyId = MAPPER.readTree(Base64.getUrlDecoder().decode(parts[0])).path("kid").asText();
        PublicKey key = keys.find(keyId);
        if (key == null) {
            throw new IllegalArgumentException("Unknown signing key");
        }
        Claims claims = Jwts.parser().verifyWith(key).requireIssuer(ISSUER).build().parseSignedClaims(identityToken).getPayload();
        if (claims.getAudience() == null || claims.getAudience().stream().noneMatch(audiences::contains)) {
            throw new IllegalArgumentException("The token is for another app");
        }
        if (claims.getSubject() == null || claims.getSubject().isBlank()) {
            throw new IllegalArgumentException("No subject");
        }
        return new AppleIdentity(claims.getSubject(), claims.get("email", String.class),
                flag(claims.get("email_verified")), flag(claims.get("is_private_email")));
    }

    /** Apple sends these flags as booleans or as the strings "true" / "false". */
    private static boolean flag(Object value) {
        return value instanceof Boolean b ? b : value != null && "true".equalsIgnoreCase(value.toString());
    }

    /** Apple's keys, fetched once an hour (and again when a token names a key we don't have). */
    static class JwksKeyProvider implements KeyProvider {
        private static final Duration MAX_AGE = Duration.ofHours(1);
        private static final Duration MIN_REFETCH = Duration.ofMinutes(1);

        private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        private final Map<String, PublicKey> cache = new ConcurrentHashMap<>();
        private volatile long fetchedAt;

        @Override
        public PublicKey find(String keyId) throws Exception {
            long now = System.currentTimeMillis();
            PublicKey key = cache.get(keyId);
            boolean stale = now - fetchedAt > MAX_AGE.toMillis();
            if ((key == null && now - fetchedAt > MIN_REFETCH.toMillis()) || stale) {
                refresh();
                key = cache.get(keyId);
            }
            return key;
        }

        private synchronized void refresh() throws Exception {
            HttpResponse<String> response = http.send(
                    HttpRequest.newBuilder(URI.create(ISSUER + "/auth/keys")).timeout(Duration.ofSeconds(10)).GET().build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) {
                throw new IllegalStateException("Apple keys: HTTP " + response.statusCode());
            }
            KeyFactory factory = KeyFactory.getInstance("RSA");
            Map<String, PublicKey> fresh = new ConcurrentHashMap<>();
            for (JsonNode jwk : MAPPER.readTree(response.body()).path("keys")) {
                if (!"RSA".equals(jwk.path("kty").asText())) {
                    continue;
                }
                BigInteger n = new BigInteger(1, Base64.getUrlDecoder().decode(jwk.path("n").asText()));
                BigInteger e = new BigInteger(1, Base64.getUrlDecoder().decode(jwk.path("e").asText()));
                fresh.put(jwk.path("kid").asText(), factory.generatePublic(new RSAPublicKeySpec(n, e)));
            }
            cache.clear();
            cache.putAll(fresh);
            fetchedAt = System.currentTimeMillis();
        }
    }
}

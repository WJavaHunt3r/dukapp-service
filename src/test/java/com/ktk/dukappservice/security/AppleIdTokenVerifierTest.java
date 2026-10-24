package com.ktk.dukappservice.security;

import io.jsonwebtoken.Jwts;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AppleIdTokenVerifierTest {
    private KeyPair appleKey;
    private KeyPair otherKey;
    private AppleIdTokenVerifier verifier;

    @BeforeEach
    void setUp() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        appleKey = generator.generateKeyPair();
        otherKey = generator.generateKeyPair();
        // only the key id "apple-1" is known, as if it came from Apple's list
        verifier = new AppleIdTokenVerifier(List.of("com.ktk.dukapp"), id -> "apple-1".equals(id) ? appleKey.getPublic() : null);
    }

    private String token(KeyPair signer, String keyId, String issuer, String audience, Instant expires, Map<String, Object> extra) {
        return Jwts.builder().header().keyId(keyId).and()
                .issuer(issuer).audience().add(audience).and().subject("001234.abcdef.5678")
                .issuedAt(new Date()).expiration(Date.from(expires)).claims(extra)
                .signWith(signer.getPrivate(), Jwts.SIG.RS256).compact();
    }

    private String valid(Map<String, Object> extra) {
        return token(appleKey, "apple-1", AppleIdTokenVerifier.ISSUER, "com.ktk.dukapp", Instant.now().plusSeconds(600), extra);
    }

    @Test
    void aValidTokenGivesTheAppleIdAndTheVerifiedEmail() throws Exception {
        var identity = verifier.verify(valid(Map.of("email", "anna@example.org", "email_verified", "true")));

        assertThat(identity.subject()).isEqualTo("001234.abcdef.5678");
        assertThat(identity.email()).isEqualTo("anna@example.org");
        assertThat(identity.emailVerified()).isTrue();
        assertThat(identity.privateEmail()).isFalse();
    }

    @Test
    void appleSendsTheFlagsAsStringsOrBooleansAndMarksRelayAddresses() throws Exception {
        var identity = verifier.verify(valid(Map.of("email", "x@privaterelay.appleid.com", "email_verified", true, "is_private_email", "true")));

        assertThat(identity.emailVerified()).isTrue();
        assertThat(identity.privateEmail()).isTrue();
    }

    @Test
    void aTokenWithoutEmailIsStillValid() throws Exception {
        var identity = verifier.verify(valid(Map.of()));

        assertThat(identity.email()).isNull();
        assertThat(identity.emailVerified()).isFalse();
    }

    @Test
    void tokensForAnotherAppFromAnotherIssuerExpiredOrSignedByAnotherKeyAreRejected() {
        assertThatThrownBy(() -> verifier.verify(token(appleKey, "apple-1", AppleIdTokenVerifier.ISSUER, "com.someone.else",
                Instant.now().plusSeconds(600), Map.of()))).hasMessageContaining("another app");
        assertThatThrownBy(() -> verifier.verify(token(appleKey, "apple-1", "https://evil.example", "com.ktk.dukapp",
                Instant.now().plusSeconds(600), Map.of()))).isInstanceOf(Exception.class);
        assertThatThrownBy(() -> verifier.verify(token(appleKey, "apple-1", AppleIdTokenVerifier.ISSUER, "com.ktk.dukapp",
                Instant.now().minusSeconds(600), Map.of()))).isInstanceOf(Exception.class);
        // a forged token signed with a key Apple never published, claiming Apple's key id
        assertThatThrownBy(() -> verifier.verify(token(otherKey, "apple-1", AppleIdTokenVerifier.ISSUER, "com.ktk.dukapp",
                Instant.now().plusSeconds(600), Map.of()))).isInstanceOf(Exception.class);
        // a key id Apple doesn't have
        assertThatThrownBy(() -> verifier.verify(token(appleKey, "unknown", AppleIdTokenVerifier.ISSUER, "com.ktk.dukapp",
                Instant.now().plusSeconds(600), Map.of()))).hasMessageContaining("Unknown signing key");
    }

    @Test
    void garbageAndEmptyInputAreRejected() {
        assertThatThrownBy(() -> verifier.verify(null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> verifier.verify("not.a.token")).isInstanceOf(Exception.class);
        assertThatThrownBy(() -> verifier.verify("abc")).isInstanceOf(IllegalArgumentException.class);
    }
}

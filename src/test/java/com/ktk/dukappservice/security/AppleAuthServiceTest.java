package com.ktk.dukappservice.security;

import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.data.users.UserService;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class AppleAuthServiceTest {
    private record Call(String url, Map<String, String> form) {
    }

    private final UserService userService = mock(UserService.class);
    private final List<Call> calls = new ArrayList<>();
    private AppleAuthService.Response answer = new AppleAuthService.Response(200, "{}");
    private KeyPair key;
    private AppleAuthService service;

    @BeforeEach
    void setUp() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec("secp256r1"));
        key = generator.generateKeyPair();
        service = new AppleAuthService(userService, "com.ktk.dukapp", "TEAM123456", "KEY1234567", key.getPrivate(), (url, form) -> {
            calls.add(new Call(url, form));
            return answer;
        });
    }

    @Test
    void theClientSecretIsASignedJwtForThisAppAndTeam() {
        answer = new AppleAuthService.Response(200, "{\"refresh_token\":\"r123\"}");

        service.exchangeAuthorizationCode("code-1");

        String secret = calls.get(0).form().get("client_secret");
        Claims claims = Jwts.parser().verifyWith(key.getPublic()).build().parseSignedClaims(secret).getPayload();
        assertThat(claims.getIssuer()).isEqualTo("TEAM123456");
        assertThat(claims.getSubject()).isEqualTo("com.ktk.dukapp");
        assertThat(claims.getAudience()).contains("https://appleid.apple.com");
        assertThat(Jwts.parser().verifyWith(key.getPublic()).build().parseSignedClaims(secret).getHeader().getKeyId()).isEqualTo("KEY1234567");
    }

    @Test
    void theAuthorizationCodeIsTradedForARefreshToken() {
        answer = new AppleAuthService.Response(200, "{\"access_token\":\"a\",\"refresh_token\":\"r123\"}");

        Optional<String> token = service.exchangeAuthorizationCode("code-1");

        assertThat(token).contains("r123");
        assertThat(calls).singleElement().satisfies(c -> {
            assertThat(c.url()).isEqualTo("https://appleid.apple.com/auth/token");
            assertThat(c.form()).containsEntry("grant_type", "authorization_code").containsEntry("code", "code-1")
                    .containsEntry("client_id", "com.ktk.dukapp");
        });
    }

    @Test
    void aRefusedCodeOrAnUnconfiguredServiceGivesNothingAndCallsNothingWhenUnconfigured() {
        answer = new AppleAuthService.Response(400, "{\"error\":\"invalid_grant\"}");
        assertThat(service.exchangeAuthorizationCode("used-code")).isEmpty();

        calls.clear();
        AppleAuthService unconfigured = new AppleAuthService(userService, "com.ktk.dukapp", "", "", null, (u, f) -> {
            calls.add(new Call(u, f));
            return answer;
        });
        assertThat(unconfigured.isConfigured()).isFalse();
        assertThat(unconfigured.exchangeAuthorizationCode("code")).isEmpty();
        assertThat(unconfigured.revoke("token")).isFalse();
        assertThat(calls).isEmpty();
    }

    @Test
    void revokingSendsTheRefreshTokenAndForgetsItOnSuccess() {
        User user = new User();
        user.setAppleRefreshToken("r123");

        assertThat(service.revokeFor(user)).isTrue();

        assertThat(calls).singleElement().satisfies(c -> {
            assertThat(c.url()).isEqualTo("https://appleid.apple.com/auth/revoke");
            assertThat(c.form()).containsEntry("token", "r123").containsEntry("token_type_hint", "refresh_token");
        });
        assertThat(user.getAppleRefreshToken()).isNull();
        verify(userService).save(user);
    }

    @Test
    void aFailedRevocationKeepsTheTokenSoItCanBeRetriedAndUsersWithoutOneAreSkipped() {
        User user = new User();
        user.setAppleRefreshToken("r123");
        answer = new AppleAuthService.Response(400, "{\"error\":\"invalid_request\"}");

        assertThat(service.revokeFor(user)).isFalse();
        assertThat(user.getAppleRefreshToken()).isEqualTo("r123");
        verify(userService, never()).save(any());

        calls.clear();
        assertThat(service.revokeFor(new User())).isFalse();
        assertThat(calls).isEmpty();
    }

    @Test
    void theP8FileFormatIsUnderstood() throws Exception {
        String pem = "-----BEGIN PRIVATE KEY-----\n" + Base64.getMimeEncoder(64, "\n".getBytes()).encodeToString(key.getPrivate().getEncoded())
                + "\n-----END PRIVATE KEY-----\n";

        assertThat(AppleAuthService.parseKey(pem).getEncoded()).isEqualTo(key.getPrivate().getEncoded());
        assertThat(AppleAuthService.loadKey("")).isNull();
        assertThat(AppleAuthService.loadKey("/no/such/file.p8")).isNull();
    }
}

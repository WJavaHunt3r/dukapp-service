package com.ktk.dukappservice.security;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;

class JwtUtilsTest {

    private static final Instant CHANGE = Instant.parse("2026-10-25T12:00:00.700Z");

    @Test
    void tokensFromBeforeThePasswordChangeNoLongerCount() {
        assertThat(JwtUtils.issuedBefore(Date.from(Instant.parse("2026-10-25T11:59:59Z")), CHANGE)).isTrue();
    }

    @Test
    void theTokenIssuedWithTheChangeStillCounts() {
        // JWT times have whole seconds: the new token handed out with the change is from the same second
        assertThat(JwtUtils.issuedBefore(Date.from(Instant.parse("2026-10-25T12:00:00Z")), CHANGE)).isFalse();
        assertThat(JwtUtils.issuedBefore(Date.from(Instant.parse("2026-10-25T12:00:05Z")), CHANGE)).isFalse();
    }

    @Test
    void withoutAChangeEveryTokenCounts() {
        assertThat(JwtUtils.issuedBefore(Date.from(Instant.parse("2020-01-01T00:00:00Z")), null)).isFalse();
    }
}

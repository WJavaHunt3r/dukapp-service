package com.ktk.dukappservice.security;

import com.ktk.dukappservice.data.roles.AppRole;
import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.enums.Permission;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class TvLoginServiceTest {

    private final TvLoginRequestRepository repository = mock(TvLoginRequestRepository.class);
    private final List<TvLoginRequest> store = new ArrayList<>();
    private Instant now = Instant.parse("2026-11-13T10:00:00Z");
    private TvLoginService service;
    private User member, guest;

    private static User user(long id, Permission... permissions) {
        User u = new User();
        u.setId(id);
        u.setUsername("user" + id);
        AppRole role = AppRole.of("R" + id, "", permissions.length == 0 ? EnumSet.noneOf(Permission.class) : EnumSet.copyOf(Arrays.asList(permissions)));
        u.setRoles(new HashSet<>(Set.of(role)));
        return u;
    }

    private static void assertStatus(Runnable call, int status) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(ResponseStatusException.class,
                e -> assertThat(e.getStatusCode().value()).isEqualTo(status));
    }

    @BeforeEach
    void setUp() {
        service = new TvLoginService(repository, new Clock() {
            @Override
            public ZoneOffset getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(java.time.ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return now;
            }
        });
        member = user(1, Permission.MEMBER_AREA);
        guest = user(2, Permission.READING_PLAN);
        when(repository.save(any())).thenAnswer(i -> {
            TvLoginRequest r = i.getArgument(0);
            if (!store.contains(r)) {
                r.setId((long) store.size() + 1);
                store.add(r);
            }
            return r;
        });
        doAnswer(i -> store.remove((TvLoginRequest) i.getArgument(0))).when(repository).delete(any(TvLoginRequest.class));
        when(repository.findByUserCode(anyString())).thenAnswer(i -> store.stream().filter(r -> r.getUserCode().equals(i.getArgument(0))).findFirst());
        when(repository.findBySecretHash(anyString())).thenAnswer(i -> store.stream().filter(r -> r.getSecretHash().equals(i.getArgument(0))).findFirst());
        when(repository.existsByUserCode(anyString())).thenAnswer(i -> store.stream().anyMatch(r -> r.getUserCode().equals(i.getArgument(0))));
        when(repository.countByExpiresAtAfter(any())).thenAnswer(i -> store.stream().filter(r -> r.getExpiresAt().isAfter(i.getArgument(0))).count());
    }

    @Test
    void aTvGetsItsTokensOnceAfterAMemberConfirms() {
        TvLoginService.Started started = service.start("Nappali TV");
        assertThat(started.userCode()).matches("[A-Z2-9]{8}").doesNotContain("0", "O", "1", "I");
        assertThat(started.expiresAt()).isEqualTo(now.plus(TvLoginService.LIFETIME));
        assertThat(store.getFirst().getSecretHash()).isNotEqualTo(started.secret()).hasSize(64); // only the hash is kept

        assertThat(service.poll(started.secret()).approved()).isFalse(); // waiting

        String typed = started.userCode().substring(0, 4).toLowerCase() + "-" + started.userCode().substring(4);
        assertThat(service.find(typed).getDeviceName()).isEqualTo("Nappali TV"); // typed by hand, with a dash
        service.approve(typed, member);

        TvLoginService.Poll poll = service.poll(started.secret());
        assertThat(poll.approved()).isTrue();
        assertThat(poll.user()).isSameAs(member);
        assertStatus(() -> service.poll(started.secret()), 410); // the tokens are handed out once
    }

    @Test
    void onlyMembersCanSignInATvAndOnlyOnce() {
        TvLoginService.Started started = service.start(null);
        assertStatus(() -> service.approve(started.userCode(), guest), 403);
        service.approve(started.userCode(), member);
        assertStatus(() -> service.approve(started.userCode(), member), 409);
    }

    @Test
    void unknownExpiredOrEmptyCodesAndSecretsAreRefused() {
        TvLoginService.Started started = service.start(null);
        assertStatus(() -> service.find("ZZZZZZZZ"), 404);
        assertStatus(() -> service.poll("not-a-secret"), 410);
        assertStatus(() -> service.poll(" "), 410);
        assertStatus(() -> service.poll(null), 410);

        now = now.plus(TvLoginService.LIFETIME);
        assertStatus(() -> service.find(started.userCode()), 410);
        assertStatus(() -> service.approve(started.userCode(), member), 410);
        assertStatus(() -> service.poll(started.secret()), 410);
    }

    @Test
    void tooManyWaitingTvsAreRefused() {
        when(repository.countByExpiresAtAfter(any())).thenReturn((long) TvLoginService.MAX_OPEN);
        assertStatus(() -> service.start(null), 503);
    }

    @Test
    void theDeviceNameIsCleanedAndCut() {
        service.start("  TV\u0007" + "x".repeat(200));
        assertThat(store.getFirst().getDeviceName()).startsWith("TVxx").hasSize(100);
        service.start("   ");
        assertThat(store.get(1).getDeviceName()).isNull();
    }

    @Test
    void codesAreNormalised() {
        assertThat(TvLoginService.normalize("abcd-efgh")).isEqualTo("ABCDEFGH");
        assertThat(TvLoginService.normalize(" AB CD EF GH ")).isEqualTo("ABCDEFGH");
        assertThat(TvLoginService.normalize(null)).isEmpty();
    }
}

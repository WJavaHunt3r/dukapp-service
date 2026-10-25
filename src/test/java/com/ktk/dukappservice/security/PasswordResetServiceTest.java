package com.ktk.dukappservice.security;

import com.ktk.dukappservice.data.auditlog.AuditLogService;
import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.data.users.UserPasswordService;
import com.ktk.dukappservice.data.users.UserService;
import com.ktk.dukappservice.service.microsoft.MicrosoftService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PasswordResetServiceTest {

    private final PasswordResetTokenRepository tokens = mock(PasswordResetTokenRepository.class);
    private final UserService userService = mock(UserService.class);
    private final UserPasswordService passwords = mock(UserPasswordService.class);
    private final MicrosoftService mail = mock(MicrosoftService.class);
    private final PasswordResetService service =
            new PasswordResetService(tokens, userService, passwords, mail, mock(AuditLogService.class));

    /** What the repository holds, so a saved token can be found by its hash. */
    private final List<PasswordResetToken> stored = new ArrayList<>();
    private final User anna = new User();

    @BeforeEach
    void setUp() {
        anna.setId(7L);
        anna.setUsername("anna");
        anna.setEmail("anna@example.org");
        when(userService.findByUsername("anna")).thenReturn(Optional.of(anna));
        when(userService.findByUsername(argThat(n -> !"anna".equals(n)))).thenReturn(Optional.empty());
        when(userService.findByEmail(any())).thenReturn(Optional.empty());
        when(tokens.save(any())).thenAnswer(i -> {
            stored.add(i.getArgument(0));
            return i.getArgument(0);
        });
        when(tokens.findByTokenHash(any())).thenAnswer(i -> stored.stream()
                .filter(t -> t.getTokenHash().equals(i.getArgument(0))).findFirst());
        when(tokens.findFirstByUserIdOrderByCreatedAtDesc(any())).thenAnswer(i -> stored.stream()
                .reduce((a, b) -> b));
    }

    /** Requests a link and returns the secret from the mailed address. */
    private String requestAndReadLink() throws Exception {
        service.requestReset("anna");
        ArgumentCaptor<String> link = ArgumentCaptor.forClass(String.class);
        verify(mail).sendPasswordResetLink(eq(anna), link.capture(), eq(60L));
        assertThat(link.getValue()).startsWith("https://dukapp.bcc-ktk.org/reset-password?token=");
        return link.getValue().substring(link.getValue().indexOf("token=") + 6);
    }

    @Test
    void mailsALinkWhoseSecretIsOnlyStoredAsAHash() throws Exception {
        String secret = requestAndReadLink();

        assertThat(stored).hasSize(1);
        assertThat(stored.get(0).getTokenHash()).isEqualTo(PasswordResetService.hash(secret)).isNotEqualTo(secret);
        assertThat(service.isValid(secret)).isTrue();
        assertThat(service.isValid("guess")).isFalse();
    }

    @Test
    void anUnknownAccountGetsNothingButNoErrorEither() throws Exception {
        service.requestReset("nobody");

        verify(mail, never()).sendPasswordResetLink(any(), any(), anyLong());
        verify(tokens, never()).save(any());
    }

    @Test
    void doesNotSendAgainRightAway() throws Exception {
        requestAndReadLink();
        service.requestReset("anna");

        verify(mail, times(1)).sendPasswordResetLink(any(), any(), anyLong());
    }

    @Test
    void theLinkSetsThePasswordAndIsUsedUp() throws Exception {
        String secret = requestAndReadLink();

        service.confirm(secret, "new-secret");

        verify(passwords).setNewPassword(anna, "new-secret", null);
        verify(tokens, atLeastOnce()).deleteByUserId(7L);
    }

    @Test
    void anExpiredLinkIsRefused() throws Exception {
        String secret = requestAndReadLink();
        stored.get(0).setExpiresAt(Instant.now().minusSeconds(1));

        assertThat(service.isValid(secret)).isFalse();
        assertThatThrownBy(() -> service.confirm(secret, "new-secret"))
                .isInstanceOfSatisfying(ResponseStatusException.class, e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.GONE));
        verify(passwords, never()).setNewPassword(any(), any(), any());
    }

    @Test
    void theAdminResetNeedsAnEmailAddress() {
        User noMail = new User();
        noMail.setId(8L);
        assertThatThrownBy(() -> service.sendResetLink(noMail, "admin"))
                .isInstanceOfSatisfying(ResponseStatusException.class, e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    void aFailedMailDropsTheLink() throws Exception {
        doThrow(new RuntimeException("graph down")).when(mail).sendPasswordResetLink(any(), any(), anyLong());

        assertThatThrownBy(() -> service.sendResetLink(anna, "admin")).hasMessage("graph down");
        verify(tokens).delete(stored.get(0));
    }
}

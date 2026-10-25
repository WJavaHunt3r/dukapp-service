package com.ktk.dukappservice.data.users;

import com.ktk.dukappservice.data.auditlog.AuditLogService;
import com.ktk.dukappservice.security.JwtUtils;
import com.ktk.dukappservice.security.RefreshTokenRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

class UserPasswordServiceTest {

    private final PasswordEncoder encoder = new BCryptPasswordEncoder(4);
    private final UserService userService = mock(UserService.class);
    private final RefreshTokenRepository refreshTokens = mock(RefreshTokenRepository.class);
    private final JwtUtils jwtUtils = mock(JwtUtils.class);
    private final UserPasswordService service =
            new UserPasswordService(userService, encoder, mock(AuditLogService.class), refreshTokens, jwtUtils);

    @BeforeEach
    void setUp() {
        when(jwtUtils.generateToken(any())).thenReturn("new-access-token");
    }

    private User user() {
        User user = new User();
        user.setId(7L);
        user.setUsername("anna");
        user.setPassword(encoder.encode("old-secret"));
        return user;
    }

    @Test
    void changesThePasswordAndSignsOutTheOtherDevices() {
        User user = user();
        String token = service.changeOwnPassword(user, "old-secret", "new-secret", "this-device");

        assertThat(encoder.matches("new-secret", user.getPassword())).isTrue();
        assertThat(user.isChangedPassword()).isTrue();
        assertThat(user.getPasswordChangedAt()).isNotNull();
        assertThat(token).isEqualTo("new-access-token");
        verify(userService).save(user);
        verify(refreshTokens).deleteOtherTokens(7L, "this-device");
        verify(refreshTokens, never()).deleteByUserId(anyLong());
    }

    @Test
    void withoutARefreshTokenEveryDeviceIsSignedOut() {
        service.changeOwnPassword(user(), "old-secret", "new-secret", null);

        verify(refreshTokens).deleteByUserId(7L);
    }

    @Test
    void refusesAWrongCurrentPassword() {
        User user = user();
        assertThatThrownBy(() -> service.changeOwnPassword(user, "wrong", "new-secret", null))
                .isInstanceOfSatisfying(ResponseStatusException.class, e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
        assertThatThrownBy(() -> service.changeOwnPassword(user, null, "new-secret", null)).isInstanceOf(ResponseStatusException.class);
        verify(userService, never()).save(any());
        verifyNoInteractions(refreshTokens);
        assertThat(user.getPasswordChangedAt()).isNull();
    }

    @Test
    void refusesAShortNewPassword() {
        assertThatThrownBy(() -> service.changeOwnPassword(user(), "old-secret", "short", null))
                .isInstanceOf(ResponseStatusException.class);
        verify(userService, never()).save(any());
    }
}

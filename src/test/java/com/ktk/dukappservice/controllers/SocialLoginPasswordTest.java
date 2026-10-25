package com.ktk.dukappservice.controllers;

import com.ktk.dukappservice.data.auditlog.AuditLogService;
import com.ktk.dukappservice.data.roles.AppRole;
import com.ktk.dukappservice.data.roles.AppRoleService;
import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.data.users.UserService;
import com.ktk.dukappservice.dto.AppleLoginDto;
import com.ktk.dukappservice.security.PasswordResetService;
import com.ktk.dukappservice.security.AppleAuthService;
import com.ktk.dukappservice.security.AppleIdTokenVerifier;
import com.ktk.dukappservice.security.BookingJwtUtils;
import com.ktk.dukappservice.security.DukAppDetailsManager;
import com.ktk.dukappservice.security.JwtUtils;
import com.ktk.dukappservice.security.RefreshToken;
import com.ktk.dukappservice.security.RefreshTokenService;
import com.ktk.dukappservice.service.microsoft.MicrosoftService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * Sign in with Apple (and Google) must never lead to a "choose a password" screen: the app sends users whose
 * {@code changedPassword} is false there, so the sign-in marks them as done (App Review guideline 4.8 / 4).
 */
class SocialLoginPasswordTest {
    private final UserService userService = mock(UserService.class);
    private final AppleIdTokenVerifier appleVerifier = mock(AppleIdTokenVerifier.class);
    private final AppleAuthService appleAuth = mock(AppleAuthService.class);
    private final JwtUtils jwtUtils = mock(JwtUtils.class);
    private final RefreshTokenService refreshTokens = mock(RefreshTokenService.class);
    private final AppRoleService roles = mock(AppRoleService.class);
    private AuthController controller;

    @BeforeEach
    void setUp() {
        controller = new AuthController(mock(AuthenticationManager.class), userService, mock(MicrosoftService.class), jwtUtils,
                mock(BookingJwtUtils.class), mock(PasswordEncoder.class), mock(DukAppDetailsManager.class), refreshTokens,
                List.of("client"), roles, mock(AuditLogService.class), appleVerifier, appleAuth, mock(PasswordResetService.class));
        AppRole role = new AppRole();
        role.setName(AppRole.DEFAULT);
        when(roles.getDefaultRole()).thenReturn(role);
        when(jwtUtils.generateToken(anyString())).thenReturn("jwt");
        RefreshToken token = new RefreshToken();
        token.setToken("refresh");
        when(refreshTokens.createRefreshToken(anyString())).thenReturn(token);
        when(userService.findByUsername(anyString())).thenReturn(Optional.empty());
        when(userService.saveNewUser(any())).thenAnswer(i -> i.getArgument(0));
        when(userService.save(any(User.class))).thenAnswer(i -> i.getArgument(0));
        when(appleAuth.isConfigured()).thenReturn(false);
    }

    private AppleLoginDto apple(String firstname, String lastname) {
        AppleLoginDto dto = new AppleLoginDto();
        dto.setIdentityToken("token");
        dto.setGivenName(firstname);
        dto.setFamilyName(lastname);
        return dto;
    }

    private User existing(boolean changedPassword) {
        User user = new User();
        user.setId(5L);
        user.setUsername("existing");
        user.setChangedPassword(changedPassword);
        user.setRoles(new HashSet<>(Set.of(new AppRole())));
        return user;
    }

    private void appleIdentity(String subject, String email) throws Exception {
        when(appleVerifier.verify("token")).thenReturn(new AppleIdTokenVerifier.AppleIdentity(subject, email, true, false));
    }

    @Test
    void aNewAppleUserIsNeverAskedForAPassword() throws Exception {
        appleIdentity("sub-1", "new@example.org");
        when(userService.findByAppleSubject("sub-1")).thenReturn(Optional.empty());
        when(userService.findByEmail("new@example.org")).thenReturn(Optional.empty());

        ResponseEntity<?> response = controller.appleLogin(apple("Anna", "Kis"));

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        ArgumentCaptor<User> created = ArgumentCaptor.forClass(User.class);
        verify(userService).saveNewUser(created.capture());
        assertThat(created.getValue().isChangedPassword()).isTrue();
    }

    @Test
    void anAppleUserWhoWasMarkedAsNeedingAPasswordIsFixedOnTheNextSignIn() throws Exception {
        User user = existing(false);
        appleIdentity("sub-2", "kis@example.org");
        when(userService.findByAppleSubject("sub-2")).thenReturn(Optional.of(user));

        controller.appleLogin(apple(null, null));

        assertThat(user.isChangedPassword()).isTrue();
        verify(userService).save(user);
    }

    @Test
    void anExistingAccountLinkedByItsVerifiedEmailIsAlsoNotAskedForAPassword() throws Exception {
        User user = existing(false); // e.g. created by an admin with a temporary password
        appleIdentity("sub-3", "linked@example.org");
        when(userService.findByAppleSubject("sub-3")).thenReturn(Optional.empty());
        when(userService.findByEmail("linked@example.org")).thenReturn(Optional.of(user));

        controller.appleLogin(apple(null, null));

        assertThat(user.getAppleSubject()).isEqualTo("sub-3");
        assertThat(user.isChangedPassword()).isTrue();
    }

    @Test
    void aUserWhoAlreadyHasAPasswordIsNotSavedAgainForNothing() throws Exception {
        User user = existing(true);
        appleIdentity("sub-4", "kis@example.org");
        when(userService.findByAppleSubject("sub-4")).thenReturn(Optional.of(user));

        controller.appleLogin(apple(null, null));

        verify(userService, never()).save(any(User.class));
    }

    @Test
    void theHelperReportsWhetherItChangedAnything() {
        User user = new User();
        assertThat(AuthController.markSignedInWithoutPassword(user)).isTrue();
        assertThat(user.isChangedPassword()).isTrue();
        assertThat(AuthController.markSignedInWithoutPassword(user)).isFalse();
    }
}

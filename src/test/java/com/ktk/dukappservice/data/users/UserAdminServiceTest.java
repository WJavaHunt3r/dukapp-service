package com.ktk.dukappservice.data.users;

import com.ktk.dukappservice.data.roles.AppRole;
import com.ktk.dukappservice.data.roles.AppRoleService;
import com.ktk.dukappservice.dto.UserCreateDto;
import com.ktk.dukappservice.service.microsoft.MicrosoftService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import jakarta.persistence.TypedQuery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class UserAdminServiceTest {
    private final UserService userService = mock(UserService.class);
    private final AppRoleService roleService = mock(AppRoleService.class);
    private final PasswordEncoder encoder = mock(PasswordEncoder.class);
    private final MicrosoftService microsoft = mock(MicrosoftService.class);
    private final EntityManager em = mock(EntityManager.class);
    private UserAdminService service;
    private AppRole userRole;
    private User admin;

    private static User user(long id, String username) {
        User u = new User();
        u.setId(id);
        u.setUsername(username);
        u.setFirstname("A");
        u.setLastname("B");
        u.setRoles(new HashSet<>());
        return u;
    }

    @BeforeEach
    void setUp() {
        service = new UserAdminService(userService, roleService, encoder, microsoft);
        ReflectionTestUtils.setField(service, "entityManager", em);
        userRole = new AppRole();
        userRole.setId(2L);
        userRole.setName(AppRole.MEMBER);
        when(roleService.baseRoleFor(any())).thenReturn(userRole);
        when(encoder.encode(anyString())).thenReturn("hash");
        when(userService.saveNewUser(any())).thenAnswer(i -> {
            User u = i.getArgument(0);
            u.setId(50L);
            return u;
        });
        when(userService.findByUsername(anyString())).thenReturn(Optional.empty());
        when(userService.findByEmail(anyString())).thenReturn(Optional.empty());
        admin = user(1L, "admin");
    }

    private UserCreateDto dto() {
        UserCreateDto dto = new UserCreateDto();
        dto.setFirstname("Éva");
        dto.setLastname("Kovács");
        dto.setEmail("eva@example.org");
        return dto;
    }

    /** Every history count answers {@code count}; deletes answer 1. */
    @SuppressWarnings("unchecked")
    private void historyCounts(long count) {
        TypedQuery<Long> counting = mock(TypedQuery.class);
        when(counting.setParameter(anyString(), any())).thenReturn(counting);
        when(counting.getSingleResult()).thenReturn(count);
        when(em.createQuery(anyString(), eq(Long.class))).thenReturn(counting);
        Query update = mock(Query.class);
        when(update.setParameter(anyString(), any())).thenReturn(update);
        when(em.createQuery(anyString())).thenReturn(update);
    }

    @Test
    void createMakesAnAsciiUsernameWithTheDefaultRoleAndATemporaryPassword() throws Exception {
        UserAdminService.Created created = service.create(dto(), admin);

        assertThat(created.user().getUsername()).isEqualTo("kovacseva");
        assertThat(created.user().isChangedPassword()).isFalse();
        assertThat(created.user().getRoles()).containsExactly(userRole);
        assertThat(created.emailSent()).isTrue();
        verify(microsoft).sendNewPassword(eq(created.user()), anyString());
    }

    @Test
    void createPicksTheNextFreeUsername() {
        when(userService.findByUsername("kovacseva")).thenReturn(Optional.of(user(9L, "kovacseva")));

        assertThat(service.create(dto(), admin).user().getUsername()).isEqualTo("kovacseva1");
    }

    @Test
    void createRefusesAnEmailThatIsAlreadyUsed() {
        when(userService.findByEmail("eva@example.org")).thenReturn(Optional.of(user(9L, "x")));

        assertThatThrownBy(() -> service.create(dto(), admin)).isInstanceOfSatisfying(ResponseStatusException.class,
                e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
        verify(userService, never()).saveNewUser(any());
    }

    @Test
    void theUserStaysCreatedWhenTheMailFails() throws Exception {
        doThrow(new RuntimeException("graph down")).when(microsoft).sendNewPassword(any(), anyString());

        UserAdminService.Created created = service.create(dto(), admin);

        assertThat(created.emailSent()).isFalse();
        assertThat(created.user().getId()).isEqualTo(50L);
    }

    @Test
    void aRoleOfTheFormIsIgnoredWithoutRoleManagement() {
        UserCreateDto dto = dto();
        dto.setRoleId(7L);

        service.create(dto, admin);

        verify(roleService, never()).findById(7L);
    }

    @Test
    void deleteRemovesAUserWithoutHistoryAndTheirOwnedRows() {
        historyCounts(0);
        User target = user(5L, "gone");
        when(userService.findById(5L)).thenReturn(Optional.of(target));

        service.delete(5L, admin);

        verify(em).remove(target);
    }

    @Test
    void deleteIsBlockedByHistoryAndSaysWhat() {
        historyCounts(3);
        when(userService.findById(5L)).thenReturn(Optional.of(user(5L, "busy")));

        assertThatThrownBy(() -> service.delete(5L, admin)).isInstanceOfSatisfying(ResponseStatusException.class, e -> {
            assertThat(e.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
            assertThat(e.getReason()).contains("transactions: 3");
        });
        verify(em, never()).remove(any());
    }

    @Test
    void youCannotDeleteYourself() {
        when(userService.findById(1L)).thenReturn(Optional.of(admin));

        assertThatThrownBy(() -> service.delete(1L, admin)).isInstanceOfSatisfying(ResponseStatusException.class,
                e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    void theLastAdminCannotBeDeleted() {
        AppRole adminRole = new AppRole();
        adminRole.setName(AppRole.ADMIN);
        User target = user(5L, "boss");
        target.setRoles(new HashSet<>(Set.of(adminRole)));
        when(userService.findById(5L)).thenReturn(Optional.of(target));
        when(roleService.findByName(AppRole.ADMIN)).thenReturn(Optional.of(adminRole));
        when(roleService.countUsersWithRole(adminRole)).thenReturn(1L);

        assertThatThrownBy(() -> service.delete(5L, admin)).isInstanceOfSatisfying(ResponseStatusException.class,
                e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
        verify(em, never()).remove(any());
    }
}

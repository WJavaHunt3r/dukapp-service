package com.ktk.dukappservice.data.roles;

import com.ktk.dukappservice.data.church.Church;
import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.data.users.UserRepository;
import com.ktk.dukappservice.enums.Permission;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/** Access moves from "has a church" to MEMBER_AREA: the GUEST role, its one-time introduction and the church sync. */
class AppRoleServiceTest {
    private final AppRoleRepository roleRepository = mock(AppRoleRepository.class);
    private final UserRepository userRepository = mock(UserRepository.class);
    private final AppRoleService service = new AppRoleService(roleRepository, userRepository);
    private final Map<String, AppRole> stored = new HashMap<>();
    private final List<User> users = new ArrayList<>();

    @BeforeEach
    void setUp() {
        when(roleRepository.findByName(anyString())).thenAnswer(i -> Optional.ofNullable(stored.get(i.<String>getArgument(0))));
        when(roleRepository.save(any())).thenAnswer(i -> {
            AppRole role = i.getArgument(0);
            stored.put(role.getName(), role);
            return role;
        });
        when(userRepository.findAll()).thenReturn(users);
    }

    /** The roles as they were before GUEST: everybody who registered got USER, which had READING_PLAN. */
    private void rolesBeforeGuest() {
        stored.put("ADMIN", AppRole.of("ADMIN", null, EnumSet.allOf(Permission.class)));
        stored.put("TEAM_LEADER", AppRole.of("TEAM_LEADER", null, Set.of(Permission.TRANSACTION_MANAGE)));
        stored.put("HELPER", AppRole.of("HELPER", null, Set.of(Permission.TRANSACTION_MANAGE)));
        stored.put("USER", AppRole.of("USER", null, Set.of(Permission.READING_PLAN)));
    }

    private User user(boolean church, String... roles) {
        User user = new User();
        user.setChurch(church ? new Church() : null);
        Set<AppRole> set = new HashSet<>();
        for (String role : roles) {
            set.add(stored.get(role));
        }
        user.setRoles(set);
        users.add(user);
        return user;
    }

    private static List<String> names(User user) {
        return user.getRoles().stream().map(AppRole::getName).sorted().toList();
    }

    @Test
    void introducingGuestMovesUsersWithoutAChurchAndKeepsMembersAsTheyWere() {
        rolesBeforeGuest();
        User member = user(true, "USER");
        User helper = user(true, "HELPER");
        User registered = user(false, "USER");
        User leaderWithoutChurch = user(false, "TEAM_LEADER", "USER");
        User adminWithoutChurch = user(false, "ADMIN");

        service.initializeRoles();

        assertThat(stored.get("USER").getPermissions()).contains(Permission.MEMBER_AREA, Permission.READING_PLAN);
        assertThat(stored.get("GUEST").getPermissions()).containsExactly(Permission.READING_PLAN);
        assertThat(names(member)).containsExactly("USER");
        assertThat(names(helper)).containsExactly("HELPER", "USER");
        assertThat(names(registered)).containsExactly("GUEST");
        assertThat(names(leaderWithoutChurch)).containsExactly("TEAM_LEADER");
        assertThat(names(adminWithoutChurch)).containsExactly("ADMIN");
        // the legacy role column, which older apps read, stays USER for guests
        assertThat(registered.getRole()).hasToString("USER");
        assertThat(member.hasPermission(Permission.MEMBER_AREA)).isTrue();
        assertThat(registered.hasPermission(Permission.MEMBER_AREA)).isFalse();
        assertThat(registered.hasPermission(Permission.READING_PLAN)).isTrue();
    }

    @Test
    void guestOnlyGetsTheReadingPlanWhenUsersHadIt() {
        rolesBeforeGuest();
        stored.get("USER").getPermissions().clear();

        service.initializeRoles();

        assertThat(stored.get("GUEST").getPermissions()).isEmpty();
    }

    @Test
    void laterStartsChangeNoRolesOrUsers() {
        rolesBeforeGuest();
        service.initializeRoles();
        stored.get("USER").getPermissions().remove(Permission.MEMBER_AREA); // an admin's edit survives restarts
        User registered = user(false, "USER");
        clearInvocations(userRepository);

        service.initializeRoles();

        assertThat(stored.get("USER").getPermissions()).doesNotContain(Permission.MEMBER_AREA);
        assertThat(names(registered)).containsExactly("USER");
        verify(userRepository, never()).save(any());
    }

    @Test
    void aChurchMakesAGuestAMemberAndNoChurchTheOtherWay() {
        rolesBeforeGuest();
        service.initializeRoles();
        User user = user(false, "GUEST");

        user.setChurch(new Church());
        assertThat(service.matchRolesToChurch(user)).isTrue();
        assertThat(names(user)).containsExactly("USER");
        assertThat(service.matchRolesToChurch(user)).isFalse();

        user.setChurch(null);
        assertThat(service.matchRolesToChurch(user)).isTrue();
        assertThat(names(user)).containsExactly("GUEST");
        assertThat(service.matchRolesToChurch(user)).isFalse();
    }

    @Test
    void otherRolesStayWhenTheChurchChanges() {
        rolesBeforeGuest();
        service.initializeRoles();
        User leader = user(true, "TEAM_LEADER", "USER");

        leader.setChurch(null);
        service.matchRolesToChurch(leader);
        assertThat(names(leader)).containsExactly("TEAM_LEADER");

        leader.setChurch(new Church());
        service.matchRolesToChurch(leader);
        assertThat(names(leader)).containsExactly("TEAM_LEADER", "USER");
    }

    @Test
    void newUsersGetTheRoleOfTheirChurch() {
        rolesBeforeGuest();
        service.initializeRoles();

        assertThat(service.getDefaultRole().getName()).isEqualTo("GUEST");
        assertThat(service.baseRoleFor(user(false)).getName()).isEqualTo("GUEST");
        assertThat(service.baseRoleFor(user(true)).getName()).isEqualTo("USER");
    }
}

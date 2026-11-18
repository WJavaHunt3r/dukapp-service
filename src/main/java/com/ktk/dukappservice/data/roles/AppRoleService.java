package com.ktk.dukappservice.data.roles;

import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.data.users.UserRepository;
import com.ktk.dukappservice.enums.Permission;
import com.ktk.dukappservice.enums.Role;
import com.ktk.dukappservice.service.BaseService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Service
public class AppRoleService extends BaseService<AppRole, Long> {
    private static final Logger LOG = LoggerFactory.getLogger(AppRoleService.class);

    private final AppRoleRepository appRoleRepository;
    private final UserRepository userRepository;

    public AppRoleService(AppRoleRepository appRoleRepository, UserRepository userRepository) {
        this.appRoleRepository = appRoleRepository;
        this.userRepository = userRepository;
    }

    public Optional<AppRole> findByName(String name) {
        return appRoleRepository.findByName(name);
    }

    /** The role of users who register in the app themselves: they have no church yet, so {@link AppRole#GUEST}. */
    public AppRole getDefaultRole() {
        return getRole(AppRole.GUEST);
    }

    /** The basic role that goes with the user's church: {@link AppRole#MEMBER} with one, {@link AppRole#GUEST} without. */
    public AppRole baseRoleFor(User user) {
        return getRole(user.getChurch() == null ? AppRole.GUEST : AppRole.MEMBER);
    }

    private AppRole getRole(String name) {
        return appRoleRepository.findByName(name)
                .orElseThrow(() -> new IllegalStateException("Role " + name + " missing"));
    }

    /**
     * Swaps the user's basic role to match their church (the users' roles are not saved here): with a church and no
     * {@code MEMBER_AREA}, GUEST becomes USER; without a church, USER becomes GUEST. Other roles stay. Older apps decide
     * access by the church alone, so keeping the two in step keeps old and new apps showing the same pages.
     *
     * @return whether the roles changed
     */
    public boolean matchRolesToChurch(User user) {
        AppRole member = getRole(AppRole.MEMBER);
        AppRole guest = getRole(AppRole.GUEST);
        Set<AppRole> roles = new HashSet<>(user.getRoles());
        if (user.getChurch() != null) {
            if (user.hasPermission(Permission.MEMBER_AREA)) {
                return false;
            }
            roles.removeIf(r -> r.getName().equals(AppRole.GUEST));
            roles.add(member);
        } else {
            if (!roles.removeIf(r -> r.getName().equals(AppRole.MEMBER)) && !roles.isEmpty()) {
                return false;
            }
            if (roles.isEmpty()) {
                roles.add(guest);
            }
        }
        user.setRoles(roles);
        return true;
    }

    public long countUsersWithRole(AppRole role) {
        return appRoleRepository.countUsersWithRole(role);
    }

    /**
     * Creates the built-in roles if they don't exist yet (existing roles are never overwritten, so admin edits survive
     * restarts), makes sure ADMIN holds every permission, and gives users that only have the legacy single
     * {@link Role} column the matching new role.
     * <p>
     * When GUEST doesn't exist yet (first start with it), access moves from "has a church" to {@code MEMBER_AREA}
     * once: USER gets {@code MEMBER_AREA}, GUEST gets {@code READING_PLAN} (if USER has it, as everybody had it so far),
     * and every user's roles are matched to their church ({@link #matchRolesToChurch}).
     */
    @Transactional
    public void initializeRoles() {
        boolean introduceGuest = appRoleRepository.findByName(AppRole.GUEST).isEmpty();
        Map<String, AppRole> defaults = new LinkedHashMap<>();
        defaults.put(Role.ADMIN.name(), AppRole.of(Role.ADMIN.name(), "Full access", EnumSet.allOf(Permission.class)));
        defaults.put(Role.TEAM_LEADER.name(), AppRole.of(Role.TEAM_LEADER.name(), "Team leader",
                EnumSet.of(Permission.TRANSACTION_MANAGE, Permission.ACTIVITY_REGISTER, Permission.FRAKARE_MANAGE, Permission.BOOKING_ADMIN)));
        defaults.put(Role.HELPER.name(), AppRole.of(Role.HELPER.name(), "Helper",
                EnumSet.of(Permission.TRANSACTION_MANAGE, Permission.ACTIVITY_REGISTER, Permission.BOOKING_ADMIN)));
        defaults.put(Role.USER.name(), AppRole.of(Role.USER.name(), "Member", EnumSet.of(Permission.MEMBER_AREA)));
        defaults.put(AppRole.GUEST, AppRole.of(AppRole.GUEST, "Registered without a church", EnumSet.of(Permission.READING_PLAN)));

        Map<String, AppRole> roles = new HashMap<>();
        defaults.forEach((name, role) -> roles.put(name, appRoleRepository.findByName(name).orElseGet(() -> {
            LOG.info("Creating role {}", name);
            return appRoleRepository.save(role);
        })));

        AppRole admin = roles.get(AppRole.ADMIN);
        if (!admin.getPermissions().containsAll(EnumSet.allOf(Permission.class))) {
            admin.getPermissions().addAll(EnumSet.allOf(Permission.class));
            appRoleRepository.save(admin);
        }

        int migrated = 0;
        for (User user : userRepository.findAll()) {
            if (user.getRoles().isEmpty()) {
                Role legacy = user.getRole() == null ? Role.USER : user.getRole();
                user.setRoles(new HashSet<>(Set.of(roles.get(legacy.name()))));
                userRepository.save(user);
                migrated++;
            }
        }
        if (migrated > 0) {
            LOG.info("Assigned roles to {} users based on their legacy role", migrated);
        }

        if (introduceGuest) {
            introduceGuest(roles.get(AppRole.MEMBER), roles.get(AppRole.GUEST));
        }
    }

    private void introduceGuest(AppRole member, AppRole guest) {
        if (!member.getPermissions().contains(Permission.READING_PLAN)) {
            guest.getPermissions().remove(Permission.READING_PLAN);
            appRoleRepository.save(guest);
        }
        member.getPermissions().add(Permission.MEMBER_AREA);
        appRoleRepository.save(member);

        int guests = 0;
        int members = 0;
        for (User user : userRepository.findAll()) {
            if (matchRolesToChurch(user)) {
                userRepository.save(user);
                if (user.getChurch() == null) {
                    guests++;
                } else {
                    members++;
                }
            }
        }
        LOG.info("Introduced role {}: {} users without a church moved to it, {} church users got {}", AppRole.GUEST,
                guests, members, AppRole.MEMBER);
    }

    @Override
    protected JpaRepository<AppRole, Long> getRepository() {
        return appRoleRepository;
    }

    @Override
    public Class<AppRole> getEntityClass() {
        return AppRole.class;
    }

    @Override
    public AppRole createEntity() {
        return new AppRole();
    }
}

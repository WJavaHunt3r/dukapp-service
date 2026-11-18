package com.ktk.dukappservice.controllers;

import com.ktk.dukappservice.data.auditlog.AuditLogService;
import com.ktk.dukappservice.data.church.Church;
import com.ktk.dukappservice.data.church.ChurchService;
import com.ktk.dukappservice.data.paceteam.PaceTeamService;
import com.ktk.dukappservice.data.paceteamround.PaceTeamRoundService;
import com.ktk.dukappservice.data.roles.AppRole;
import com.ktk.dukappservice.data.roles.AppRoleService;
import com.ktk.dukappservice.data.seasons.SeasonService;
import com.ktk.dukappservice.service.microsoft.MicrosoftService;
import com.ktk.dukappservice.security.AppleAuthService;
import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.data.users.UserService;
import com.ktk.dukappservice.data.users.UserAdminService;
import com.ktk.dukappservice.data.users.UserPasswordService;
import com.ktk.dukappservice.dto.OwnPasswordChangeDto;
import com.ktk.dukappservice.dto.UserCreateDto;
import com.ktk.dukappservice.dto.UserChurchDto;
import com.ktk.dukappservice.dto.UserCreatedDto;
import com.ktk.dukappservice.dto.UserDto;
import com.ktk.dukappservice.enums.AuditAction;
import com.ktk.dukappservice.enums.Permission;
import com.ktk.dukappservice.mapper.UserMapper;
import com.ktk.dukappservice.service.UserFamilyImportService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Pageable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

@RestController
@RequestMapping("/api/user")
public class UserController {

    private final UserService userService;
    private final PaceTeamService paceTeamService;
    private final UserMapper userMapper;
    private final SeasonService seasonService;
    private final PaceTeamRoundService paceTeamRoundService;
    private final AppRoleService appRoleService;
    private final AuditLogService auditLogService;
    private final MicrosoftService microsoftService;
    private final AppleAuthService appleAuthService;
    private final UserAdminService userAdminService;
    private final ChurchService churchService;
    private final UserPasswordService userPasswordService;

    /** Who is told when a user asks for their account to be deleted. */
    @Value("${app.accountDeletion.adminEmail:support@bcc-ktk.org}")
    private String accountDeletionAdminEmail;

    public UserController(UserService userService, PaceTeamService paceTeamService, UserMapper modelMapper, SeasonService seasonService, PaceTeamRoundService paceTeamRoundService, UserFamilyImportService userFamilyImportService, AppRoleService appRoleService, AuditLogService auditLogService, MicrosoftService microsoftService, AppleAuthService appleAuthService, UserAdminService userAdminService, ChurchService churchService, UserPasswordService userPasswordService) {
        this.churchService = churchService;
        this.userPasswordService = userPasswordService;
        this.userAdminService = userAdminService;
        this.appleAuthService = appleAuthService;
        this.microsoftService = microsoftService;
        this.appRoleService = appRoleService;
        this.auditLogService = auditLogService;
        this.userService = userService;
        this.paceTeamService = paceTeamService;
        this.userMapper = modelMapper;
        this.seasonService = seasonService;
        this.paceTeamRoundService = paceTeamRoundService;
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> getUser(@PathVariable Long id) {
        Optional<User> userById = userService.findById(id);
        if (userById.isPresent()) {
            return ResponseEntity.status(200).body(userMapper.entityToDto(userById.get()));
        }

        return ResponseEntity.status(404).body("User not found");
    }

    @GetMapping("/me")
    public ResponseEntity<?> getUser(@AuthenticationPrincipal UserDetails userDetails) {
        Optional<User> userById = userService.findByUsername(userDetails.getUsername());
        if (userById.isPresent()) {
            return ResponseEntity.status(200).body(userMapper.entityToDto(userById.get()));
        }
        return ResponseEntity.status(404).body("User not found");

    }

    @GetMapping("/myShare/{myShareId}")
    public ResponseEntity<?> getUserByMYShare(@PathVariable Long myShareId) {
        Optional<User> userByMyShareId = userService.findByMyShareId(myShareId);
        if (userByMyShareId.isPresent()) {
            return ResponseEntity.status(200).body(userMapper.entityToDto(userByMyShareId.get()));
        }

        return ResponseEntity.status(404).body("User not found");
    }

    @GetMapping("/username/{username}")
    public ResponseEntity<?> getUserByUsername(@PathVariable String username) {
        Optional<User> userByMyShareId = userService.findByUsername(username);
        if (userByMyShareId.isPresent()) {
            return ResponseEntity.status(200).body(userMapper.entityToDto(userByMyShareId.get()));
        }

        return ResponseEntity.status(404).body("User not found");
    }

    /**
     * The signed-in user asks for their account and all data related to it to be deleted. An admin gets an e-mail and
     * does it by hand; nothing is deleted here.
     */
    @PostMapping("/me/deletion-request")
    public ResponseEntity<?> requestAccountDeletion(@AuthenticationPrincipal UserDetails userDetails) {
        User user = userService.getCurrentUser(userDetails);
        try {
            microsoftService.sendAccountDeletionRequest(user, accountDeletionAdminEmail);
        } catch (Exception e) {
            return ResponseEntity.status(500).body("The request could not be sent. Please e-mail " + accountDeletionAdminEmail + " instead.");
        }
        // Apple wants its sign-in token revoked when the user leaves; best effort, the request itself already went out
        boolean appleRevoked = appleAuthService.revokeFor(user);
        auditLogService.record(AuditAction.ACCOUNT_DELETION_REQUEST, "User", user.getId(), Map.of("appleRevoked", appleRevoked));
        return ResponseEntity.ok("Deletion request sent");
    }

    /**
     * For an admin who deletes an account by hand: revokes the user's Sign in with Apple token (Apple requires it when an
     * account is deleted). Does nothing for users who never signed in with Apple or when it was revoked already.
     */
    @PostMapping("/{id}/apple-revoke")
    @PreAuthorize("hasAuthority('USER_MANAGE')")
    public ResponseEntity<?> revokeApple(@PathVariable Long id) {
        Optional<User> user = userService.findById(id);
        if (user.isEmpty()) {
            return ResponseEntity.status(404).body("User not found");
        }
        boolean linked = user.get().getAppleRefreshToken() != null;
        boolean revoked = appleAuthService.revokeFor(user.get());
        auditLogService.record(AuditAction.UPDATE, "User", id, Map.of("appleRevoked", revoked));
        return ResponseEntity.ok(Map.of("linked", linked, "revoked", revoked));
    }

    /**
     * The signed-in user changes their own password; the current one is required (400 when wrong or too short). Every
     * other device is signed out; the caller's device keeps its refresh token and gets a new access token
     * ({@code {accessToken}}), since the old one stops working with the change.
     */
    @PostMapping("/me/password")
    public ResponseEntity<?> changeOwnPassword(@RequestBody OwnPasswordChangeDto dto, @AuthenticationPrincipal UserDetails userDetails) {
        try {
            String accessToken = userPasswordService.changeOwnPassword(userService.getCurrentUser(userDetails),
                    dto.getCurrentPassword(), dto.getNewPassword(), dto.getRefreshToken());
            return ResponseEntity.ok(Map.of("accessToken", accessToken));
        } catch (ResponseStatusException e) {
            return ResponseEntity.status(e.getStatusCode()).body(e.getReason());
        }
    }

    /** The secret of the user's calendar subscription link (created on first use); the client builds the link. */
    @GetMapping("/me/calendar-token")
    public ResponseEntity<?> getCalendarToken(@AuthenticationPrincipal UserDetails userDetails) {
        return ResponseEntity.ok(Map.of("token", userService.getOrCreateCalendarToken(userService.getCurrentUser(userDetails))));
    }

    /** Replaces the secret: the old link stops working. */
    @PostMapping("/me/calendar-token/reset")
    public ResponseEntity<?> resetCalendarToken(@AuthenticationPrincipal UserDetails userDetails) {
        return ResponseEntity.ok(Map.of("token", userService.resetCalendarToken(userService.getCurrentUser(userDetails))));
    }

    @GetMapping("/me/family")
    public ResponseEntity<?> getFamily(@AuthenticationPrincipal UserDetails userDetails) {
        Optional<User> user = userService.findByUsername(userDetails.getUsername());
        if (user.isPresent()) {
            return ResponseEntity.status(200).body(userService.findFamily(user.get().getFamilyId(), user.get().getId()).stream().map(userMapper::entityToDto));
        }

        return ResponseEntity.status(404).body("User not found");
    }

    @GetMapping
    public ResponseEntity<?> getUsers(@RequestParam(value = "teamId", required = false) Long teamId,
                                      @RequestParam(value = "familyId", required = false) Long familyId,
                                      @RequestParam(value = "churchId", required = false) Long churchId,
                                      @RequestParam(value = "spouseId", required = false) Long spouseId,
                                      @RequestParam(value = "noChurch", required = false) Boolean noChurch,
                                      @RequestParam(value = "member", required = false) Boolean member,
                                      @RequestParam(value = "keyword", required = false) String keyword, Pageable pageable) {
        return ResponseEntity.status(200).body(userService.fetchByQuery(familyId, spouseId, teamId, churchId, Boolean.TRUE.equals(noChurch), member, keyword, pageable).map(userMapper::entityToDto));
    }

    /** An admin creates a user; the temporary password is e-mailed to them. */
    @PostMapping
    @PreAuthorize("hasAuthority('USER_MANAGE')")
    public ResponseEntity<?> postUser(@Valid @RequestBody UserCreateDto dto, @AuthenticationPrincipal UserDetails userDetails) {
        try {
            UserAdminService.Created created = userAdminService.create(dto, userService.getCurrentUser(userDetails));
            return ResponseEntity.ok(new UserCreatedDto(userMapper.entityToDto(created.user()), created.emailSent()));
        } catch (ResponseStatusException e) {
            return ResponseEntity.status(e.getStatusCode()).body(e.getReason());
        }
    }

    /** Deletes a user without any history; otherwise answers 409 with what stands in the way. */
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('USER_MANAGE')")
    public ResponseEntity<?> deleteUser(@PathVariable Long id, @AuthenticationPrincipal UserDetails userDetails) {
        try {
            userAdminService.delete(id, userService.getCurrentUser(userDetails));
            return ResponseEntity.ok("Deleted");
        } catch (ResponseStatusException e) {
            return ResponseEntity.status(e.getStatusCode()).body(e.getReason());
        }
    }

    @PutMapping("/{id}")
    public ResponseEntity<?> putUser(@Valid @RequestBody UserDto userDto, @PathVariable Long id, @AuthenticationPrincipal UserDetails userDetails) {
        User currentUser = userService.getCurrentUser(userDetails);
        if (!id.equals(userDto.getId())) {
            return ResponseEntity.status(400).body("Invalid userId");
        }
        if (!currentUser.getId().equals(id) && !currentUser.hasPermission(Permission.USER_MANAGE)) {
            return ResponseEntity.status(403).body("Permission denied:");
        }
        Optional<User> user = userService.findById(id);
        if (user.isEmpty()) {
            return ResponseEntity.status(400).body("No user with id:" + id);
        }
        // Family links decide who may act for whom (e.g. registering children for jobs), so only user managers set them.
        User entity = userMapper.dtoToEntity(userDto, user.get(), currentUser.hasPermission(Permission.USER_MANAGE));
        // Legacy clients change the role through the single `role` field: replace all roles with the matching one.
        if (userDto.getRole() != null && userDto.getRole() != entity.getRole() && currentUser.hasPermission(Permission.ROLE_MANAGE)) {
            Optional<AppRole> role = appRoleService.findByName(userDto.getRole().name());
            if (role.isPresent()) {
                ResponseEntity<?> error = checkLastAdmin(entity, Set.of(role.get()));
                if (error != null) {
                    return error;
                }
                logRolesChange(entity, Set.of(role.get()));
                entity.setRoles(new HashSet<>(Set.of(role.get())));
            }
        }
        return ResponseEntity.status(200).body(userMapper.entityToDto(userService.save(entity)));
    }

    /**
     * Sets the user's church ({@code churchId} null = none) and swaps their basic role to match: a church makes a GUEST a
     * USER (the members' pages), no church makes a USER a GUEST (Home, the balance and the profile).
     */
    @PutMapping("/{id}/church")
    @PreAuthorize("hasAuthority('USER_MANAGE')")
    public ResponseEntity<?> putUserChurch(@PathVariable Long id, @RequestBody UserChurchDto body) {
        Optional<User> user = userService.findById(id);
        if (user.isEmpty()) {
            return ResponseEntity.status(404).body("User not found");
        }
        Church church = null;
        if (body.churchId() != null) {
            church = churchService.findById(body.churchId()).orElse(null);
            if (church == null) {
                return ResponseEntity.status(400).body("No church with id:" + body.churchId());
            }
        }
        Long before = user.get().getChurch() == null ? null : user.get().getChurch().getId();
        if (!Objects.equals(before, body.churchId())) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("user", user.get().getUsername());
            details.put("churchOld", before);
            details.put("churchNew", body.churchId());
            auditLogService.record(AuditAction.UPDATE, "User", id, details);
            user.get().setChurch(church);
            Set<AppRole> rolesBefore = Set.copyOf(user.get().getRoles());
            if (appRoleService.matchRolesToChurch(user.get())) {
                logRolesChange(user.get(), rolesBefore, user.get().getRoles());
            }
        }
        return ResponseEntity.ok(userMapper.entityToDto(userService.save(user.get())));
    }

    @PutMapping("/{id}/roles")
    @PreAuthorize("hasAuthority('ROLE_MANAGE')")
    public ResponseEntity<?> putUserRoles(@PathVariable Long id, @RequestBody Set<Long> roleIds) {
        Optional<User> user = userService.findById(id);
        if (user.isEmpty()) {
            return ResponseEntity.status(404).body("No user with id:" + id);
        }
        Set<AppRole> roles = new HashSet<>();
        for (Long roleId : roleIds) {
            Optional<AppRole> role = appRoleService.findById(roleId);
            if (role.isEmpty()) {
                return ResponseEntity.status(400).body("No role with id:" + roleId);
            }
            roles.add(role.get());
        }
        if (roles.isEmpty()) {
            roles.add(appRoleService.baseRoleFor(user.get()));
        }
        ResponseEntity<?> error = checkLastAdmin(user.get(), roles);
        if (error != null) {
            return error;
        }
        logRolesChange(user.get(), roles);
        user.get().setRoles(roles);
        return ResponseEntity.status(200).body(userMapper.entityToDto(userService.save(user.get())));
    }

    private void logRolesChange(User user, Set<AppRole> newRoles) {
        logRolesChange(user, user.getRoles(), newRoles);
    }

    private void logRolesChange(User user, Set<AppRole> oldRoles, Set<AppRole> newRoles) {
        List<String> before = oldRoles.stream().map(AppRole::getName).sorted().toList();
        List<String> after = newRoles.stream().map(AppRole::getName).sorted().toList();
        if (!before.equals(after)) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("user", user.getUsername());
            details.put("old", before);
            details.put("new", after);
            auditLogService.record(AuditAction.ROLES_CHANGE, "User", user.getId(), details);
        }
    }

    private ResponseEntity<?> checkLastAdmin(User user, Set<AppRole> newRoles) {
        boolean wasAdmin = user.getRoles().stream().anyMatch(AppRole::isAdminRole);
        boolean staysAdmin = newRoles.stream().anyMatch(AppRole::isAdminRole);
        if (wasAdmin && !staysAdmin) {
            AppRole admin = appRoleService.findByName(AppRole.ADMIN).orElseThrow();
            if (appRoleService.countUsersWithRole(admin) <= 1) {
                return ResponseEntity.status(409).body("Can't remove the last " + AppRole.ADMIN);
            }
        }
        return null;
    }

    @GetMapping("/setPaceTeams")
    @PreAuthorize("hasAuthority('PACE_TEAM_MANAGE')")
    public ResponseEntity<?> setPaceTeams() {
        paceTeamRoundService.createTeamRounds();
        return ResponseEntity.status(200).body("Pace Teams set");
    }

}

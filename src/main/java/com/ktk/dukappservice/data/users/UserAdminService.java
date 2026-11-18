package com.ktk.dukappservice.data.users;

import com.ktk.dukappservice.data.roles.AppRole;
import com.ktk.dukappservice.data.roles.AppRoleService;
import com.ktk.dukappservice.dto.UserCreateDto;
import com.ktk.dukappservice.enums.Permission;
import com.ktk.dukappservice.security.PasswordUtils;
import com.ktk.dukappservice.service.microsoft.MicrosoftService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.text.Normalizer;
import java.util.*;

/**
 * Creating and deleting users by an admin. A user can only be deleted while nothing they did or own is on record
 * (transactions, activities, jobs, registrations, messages, payments, ...); otherwise the totals and histories of
 * other people would change. Rows that only exist because the user exists (devices, notification settings, status
 * and round rows, goals, sign-in tokens) go with them.
 */
@Service
public class UserAdminService {
    private static final Logger LOG = LoggerFactory.getLogger(UserAdminService.class);

    /** Label to JPQL counting the rows that make a deletion impossible; :id is the user. */
    private static final Map<String, String> HISTORY = new LinkedHashMap<>();
    /** JPQL deletes for rows that only exist because of the user. */
    private static final List<String> OWNED = List.of(
            "DELETE FROM DeviceToken x WHERE x.user.id = :id",
            "DELETE FROM NotificationPreference x WHERE x.user.id = :id",
            "DELETE FROM JobChatMute x WHERE x.user.id = :id",
            "DELETE FROM JobChatMember x WHERE x.user.id = :id",
            "DELETE FROM JobChatReaction x WHERE x.user.id = :id",
            "DELETE FROM RefreshToken x WHERE x.user.id = :id",
            "DELETE FROM PasswordResetToken x WHERE x.user.id = :id",
            "DELETE FROM TvLoginRequest x WHERE x.approvedBy.id = :id",
            "DELETE FROM UserStatus x WHERE x.user.id = :id",
            "DELETE FROM UserRound x WHERE x.user.id = :id",
            "DELETE FROM PaceUserRound x WHERE x.user.id = :id",
            "DELETE FROM Goal x WHERE x.user.id = :id",
            "DELETE FROM ReadingPlanReading x WHERE x.user.id = :id",
            "DELETE FROM ReadingPlanArticleRead x WHERE x.user.id = :id",
            "DELETE FROM BibleAnnotation x WHERE x.user.id = :id",
            // reports first: the user's own, and those on the user's public notes
            "DELETE FROM ReadingPlanPublicNoteReport x WHERE x.user.id = :id OR x.note.id IN "
                    + "(SELECT n.id FROM ReadingPlanPublicNote n WHERE n.user.id = :id)",
            "DELETE FROM ReadingPlanPublicNote x WHERE x.user.id = :id");

    static {
        HISTORY.put("transactions", "SELECT COUNT(x) FROM Transaction x WHERE x.createUser.id = :id");
        HISTORY.put("transaction items", "SELECT COUNT(x) FROM TransactionItem x WHERE x.user.id = :id OR x.createUser.id = :id");
        HISTORY.put("activities", "SELECT COUNT(x) FROM Activity x WHERE x.createUser.id = :id OR x.employer.id = :id OR x.responsible.id = :id");
        HISTORY.put("activity items", "SELECT COUNT(x) FROM ActivityItem x WHERE x.user.id = :id OR x.createUser.id = :id");
        HISTORY.put("jobs", "SELECT COUNT(x) FROM Job x WHERE x.createUser.id = :id OR x.employer.id = :id OR x.responsible.id = :id");
        HISTORY.put("job registrations", "SELECT COUNT(x) FROM JobRegistration x WHERE x.user.id = :id OR x.registeredBy.id = :id");
        HISTORY.put("chat messages", "SELECT COUNT(x) FROM JobChatMessage x WHERE x.sender.id = :id");
        HISTORY.put("chat members added", "SELECT COUNT(x) FROM JobChatMember x WHERE x.addedBy.id = :id");
        HISTORY.put("payments", "SELECT COUNT(x) FROM Payment x WHERE x.user.id = :id OR x.recipient.id = :id");
        HISTORY.put("mailings", "SELECT COUNT(x) FROM Mailing x WHERE x.sentBy.id = :id");
        HISTORY.put("notifications sent", "SELECT COUNT(x) FROM GeneralNotification x WHERE x.sentBy.id = :id");
        HISTORY.put("mentor links", "SELECT COUNT(x) FROM MentorMentee x WHERE x.mentor.id = :id OR x.mentee.id = :id");
        HISTORY.put("camps", "SELECT COUNT(x) FROM UserCamp x WHERE x.user.id = :id");
        HISTORY.put("challenges", "SELECT COUNT(x) FROM UserChallenges x WHERE x.user.id = :id");
        HISTORY.put("Fra Kare weeks", "SELECT COUNT(x) FROM UserFraKareWeek x WHERE x.user.id = :id");
    }

    private final UserService userService;
    private final AppRoleService appRoleService;
    private final PasswordEncoder passwordEncoder;
    private final MicrosoftService microsoftService;

    @PersistenceContext
    private EntityManager entityManager;

    public UserAdminService(UserService userService, AppRoleService appRoleService, PasswordEncoder passwordEncoder,
                            MicrosoftService microsoftService) {
        this.userService = userService;
        this.appRoleService = appRoleService;
        this.passwordEncoder = passwordEncoder;
        this.microsoftService = microsoftService;
    }

    public record Created(User user, boolean emailSent) {
    }

    /**
     * Creates a user with a generated username, the next MyShare id, the base church and a temporary password that
     * is e-mailed to them (they must change it at the first login). The user stays created if the mail fails.
     */
    public Created create(UserCreateDto dto, User creator) {
        String email = dto.getEmail().trim();
        if (userService.findByEmail(email).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Email is already in use!");
        }
        User user = new User();
        user.setFirstname(dto.getFirstname().trim());
        user.setLastname(dto.getLastname().trim());
        user.setEmail(email);
        user.setBirthDate(dto.getBirthDate());
        user.setGender(dto.getGender());
        user.setPhoneNumber(dto.getPhoneNumber());
        user.setMember(Boolean.TRUE.equals(dto.getMember()));
        user.setUsername(freeUsername(user.getLastname(), user.getFirstname()));
        String temporaryPassword = PasswordUtils.generateRandomPassword(10);
        user.setPassword(passwordEncoder.encode(temporaryPassword));
        user.setChangedPassword(false);
        userService.assignBaseChurch(user);
        AppRole role = appRoleService.baseRoleFor(user);
        if (dto.getRoleId() != null && creator.hasPermission(Permission.ROLE_MANAGE)) {
            role = appRoleService.findById(dto.getRoleId())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "No role with id:" + dto.getRoleId()));
        }
        user.setRoles(new HashSet<>(Set.of(role)));
        User saved = userService.saveNewUser(user);

        boolean emailSent = true;
        try {
            microsoftService.sendNewPassword(saved, temporaryPassword);
        } catch (Exception e) {
            emailSent = false;
            LOG.error("Could not e-mail the temporary password to the new user {}", saved.getUsername(), e);
        }
        return new Created(saved, emailSent);
    }

    /** What stands in the way of deleting the user, as "label: count"; empty when nothing does. */
    public List<String> history(Long userId) {
        List<String> found = new ArrayList<>();
        HISTORY.forEach((label, jpql) -> {
            long count = entityManager.createQuery(jpql, Long.class).setParameter("id", userId).getSingleResult();
            if (count > 0) {
                found.add(label + ": " + count);
            }
        });
        return found;
    }

    @Transactional
    public void delete(Long userId, User actor) {
        User user = userService.findById(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No user with id:" + userId));
        if (user.getId().equals(actor.getId())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "You can't delete yourself.");
        }
        if (user.getRoles().stream().anyMatch(AppRole::isAdminRole)) {
            AppRole admin = appRoleService.findByName(AppRole.ADMIN).orElseThrow();
            if (appRoleService.countUsersWithRole(admin) <= 1) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Can't delete the last " + AppRole.ADMIN);
            }
        }
        List<String> history = history(userId);
        if (!history.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The user has history and can't be deleted (" + String.join(", ", history) + ").");
        }
        try {
            for (String jpql : OWNED) {
                entityManager.createQuery(jpql).setParameter("id", userId).executeUpdate();
            }
            // Spouse and family links are plain ids without a foreign key: don't leave them pointing at nobody
            entityManager.createQuery("UPDATE User u SET u.spouseId = NULL WHERE u.spouseId = :id").setParameter("id", userId).executeUpdate();
            entityManager.flush();
            entityManager.remove(user);
            entityManager.flush();
        } catch (DataIntegrityViolationException | jakarta.persistence.PersistenceException e) {
            LOG.warn("User {} is still referenced elsewhere", userId, e);
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The user is still referenced by other records and can't be deleted.");
        }
    }

    private String freeUsername(String lastname, String firstname) {
        String base = Normalizer.normalize((lastname + firstname).toLowerCase(), Normalizer.Form.NFD)
                .replaceAll("\\p{InCombiningDiacriticalMarks}+", "")
                .replaceAll("[^a-z0-9]", "");
        if (base.isBlank()) {
            base = "user";
        }
        base = base.substring(0, Math.min(base.length(), 25)); // USERNAME is max 30
        String candidate = base;
        int counter = 1;
        while (userService.findByUsername(candidate).isPresent()) {
            candidate = base + counter++;
        }
        return candidate;
    }
}

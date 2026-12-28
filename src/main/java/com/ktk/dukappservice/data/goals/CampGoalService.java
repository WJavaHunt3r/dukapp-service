package com.ktk.dukappservice.data.goals;

import com.ktk.dukappservice.data.paceuserround.PaceUserRoundService;
import com.ktk.dukappservice.data.rounds.Round;
import com.ktk.dukappservice.data.rounds.RoundService;
import com.ktk.dukappservice.data.seasons.Season;
import com.ktk.dukappservice.data.seasons.SeasonService;
import com.ktk.dukappservice.data.usercamps.UserCampRepository;
import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.data.users.UserRepository;
import com.ktk.dukappservice.data.userstatus.UserStatusService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

/**
 * A season's MyShare goals from its camp registrations: a user's goal is the sum of the prices of the camps of
 * that season they take part in ({@code UserCamp.participates}). {@link #plan} shows what {@link #apply} would do:
 * create missing goals, update goals that differ, leave equal ones; goals of users without such registrations
 * (or whose prices add up to 0) are listed and left alone. Running it again only changes what changed since.
 * After writing, the users' statuses of that season are created or recalculated, and so is their status in the
 * current round (without next season's goal a user counts as on track there, see {@code GoalService}).
 */
@Service
public class CampGoalService {

    public enum Action { CREATE, UPDATE, UNCHANGED, NO_CAMPS }

    public record GoalChange(Long userId, String name, Long myShareId, Integer currentGoal, Integer newGoal, int camps,
                             Action action) {
    }

    public record Plan(int seasonYear, boolean applied, Map<Action, Integer> counts, List<GoalChange> changes) {
        static Plan of(int seasonYear, boolean applied, List<GoalChange> changes) {
            Map<Action, Integer> counts = new EnumMap<>(Action.class);
            for (Action action : Action.values()) {
                counts.put(action, 0);
            }
            changes.forEach(c -> counts.merge(c.action(), 1, Integer::sum));
            return new Plan(seasonYear, applied, counts, changes);
        }
    }

    private final GoalRepository goalRepository;
    private final UserCampRepository userCampRepository;
    private final UserRepository userRepository;
    private final SeasonService seasonService;
    private final UserStatusService userStatusService;
    private final PaceUserRoundService paceUserRoundService;
    private final RoundService roundService;

    public CampGoalService(GoalRepository goalRepository, UserCampRepository userCampRepository, UserRepository userRepository,
                           SeasonService seasonService, UserStatusService userStatusService,
                           PaceUserRoundService paceUserRoundService, RoundService roundService) {
        this.goalRepository = goalRepository;
        this.userCampRepository = userCampRepository;
        this.userRepository = userRepository;
        this.seasonService = seasonService;
        this.userStatusService = userStatusService;
        this.paceUserRoundService = paceUserRoundService;
        this.roundService = roundService;
    }

    @Transactional(readOnly = true)
    public Plan plan(int seasonYear) {
        season(seasonYear);
        return Plan.of(seasonYear, false, changes(seasonYear));
    }

    @Transactional
    public Plan apply(int seasonYear) {
        Season season = season(seasonYear);
        List<GoalChange> changes = changes(seasonYear);
        Map<Long, Goal> goals = new HashMap<>();
        goalRepository.findAllBySeasonYear(seasonYear).forEach(g -> goals.put(g.getUser().getId(), g));
        Map<Long, Integer> newGoals = new LinkedHashMap<>();
        changes.stream()
                .filter(c -> c.action() == Action.CREATE || c.action() == Action.UPDATE)
                .forEach(c -> newGoals.put(c.userId(), c.newGoal()));
        Set<Long> touched = newGoals.keySet();
        Map<Long, User> users = new HashMap<>();
        userRepository.findAllById(touched).forEach(u -> users.put(u.getId(), u));

        for (GoalChange change : changes) {
            if (change.action() == Action.CREATE) {
                Goal goal = new Goal();
                goal.setUser(users.get(change.userId()));
                goal.setSeason(season);
                goal.setGoal(change.newGoal());
                goalRepository.save(goal);
            } else if (change.action() == Action.UPDATE) {
                Goal goal = goals.get(change.userId());
                goal.setGoal(change.newGoal());
                goalRepository.save(goal);
            }
        }
        goalRepository.flush();

        Round currentRound = roundService.getCurrentRound();
        for (Long userId : touched) {
            User user = users.get(userId);
            if (userStatusService.findByUserIdAndSeason(userId, seasonYear).isPresent()) {
                userStatusService.calculateUserStatus(user, season);
            } else {
                userStatusService.createUserStatus(user, newGoals.get(userId), season);
            }
            if (currentRound != null) {
                paceUserRoundService.calculateUserRoundStatus(currentRound, user);
            }
        }
        return Plan.of(seasonYear, true, changes);
    }

    List<GoalChange> changes(int seasonYear) {
        Map<Long, Goal> goals = new HashMap<>();
        goalRepository.findAllBySeasonYear(seasonYear).forEach(g -> goals.put(g.getUser().getId(), g));
        Map<Long, long[]> sums = new HashMap<>();
        for (Object[] row : userCampRepository.sumPricesPerUser(seasonYear)) {
            sums.put(((Number) row[0]).longValue(), new long[]{((Number) row[1]).longValue(), ((Number) row[2]).longValue()});
        }
        Set<Long> userIds = new HashSet<>(sums.keySet());
        userIds.addAll(goals.keySet());
        Map<Long, User> users = new HashMap<>();
        userRepository.findAllById(userIds).forEach(u -> users.put(u.getId(), u));

        List<GoalChange> changes = new ArrayList<>();
        for (Long userId : userIds) {
            User user = users.get(userId);
            Goal goal = goals.get(userId);
            Integer current = goal == null ? null : goal.getGoal();
            long[] sum = sums.get(userId);
            int camps = sum == null ? 0 : (int) sum[1];
            if (sum == null || sum[0] <= 0 || camps == 0) {
                if (goal != null) {
                    changes.add(new GoalChange(userId, name(user), myShareId(user), current, null, camps, Action.NO_CAMPS));
                }
                continue;
            }
            int target = Math.toIntExact(sum[0]);
            Action action = goal == null ? Action.CREATE : current != null && current == target ? Action.UNCHANGED : Action.UPDATE;
            changes.add(new GoalChange(userId, name(user), myShareId(user), current, target, camps, action));
        }
        changes.sort(Comparator.comparing((GoalChange c) -> c.action().ordinal())
                .thenComparing(c -> c.name() == null ? "" : c.name(), String.CASE_INSENSITIVE_ORDER));
        return changes;
    }

    private Season season(int seasonYear) {
        return seasonService.findBySeasonYear(seasonYear)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No season with year: " + seasonYear));
    }

    private static String name(User user) {
        return user == null ? null : user.getFullName();
    }

    private static Long myShareId(User user) {
        return user == null ? null : user.getMyShareID();
    }
}

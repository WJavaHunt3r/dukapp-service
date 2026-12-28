package com.ktk.dukappservice.data.userstatus;

import com.ktk.dukappservice.data.goals.Goal;
import com.ktk.dukappservice.data.goals.GoalService;
import com.ktk.dukappservice.data.seasons.Season;
import com.ktk.dukappservice.data.seasons.SeasonService;
import com.ktk.dukappservice.data.transactionitems.TransactionItemService;
import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.enums.Account;
import com.ktk.dukappservice.service.BaseService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Service;

import java.util.Optional;

@Service
public class UserStatusService extends BaseService<UserStatus, Long> {

    private final UserStatusRepository repository;
    private final GoalService goalService;
    private final TransactionItemService transactionItemService;
    private final SeasonService seasonService;
    private final CarryOverService carryOverService;
    private final ShortfallService shortfallService;

    /** The first season with statuses; the base credit from the import is what users brought into it. */
    private static final int FIRST_STATUS_SEASON = 2025;

    public UserStatusService(UserStatusRepository repository, GoalService goalService, TransactionItemService transactionItemService, SeasonService seasonService, CarryOverService carryOverService, ShortfallService shortfallService) {
        this.repository = repository;
        this.goalService = goalService;
        this.transactionItemService = transactionItemService;
        this.seasonService = seasonService;
        this.carryOverService = carryOverService;
        this.shortfallService = shortfallService;
    }

    public Optional<UserStatus> findByUserIdAndSeason(Long userId, Integer seasonYear) {
        return repository.findByUserIdAndSeasonYear(userId, seasonYear);
    }

    public Optional<UserStatus> findByUserIdAndSeason(Long userId) {
        return repository.findByUserIdAndSeasonYear(userId, seasonService.findCurrentSeason().getSeasonYear());
    }

    public Page<UserStatus> fetchByQuery(Integer seasonYear, Long teamId, String keyword, Pageable pageable) {
        return repository.fetchByQuery(seasonYear, teamId, keyword, pageable);
    }

    public Page<UserStatus> fetchByQuery(Integer seasonYear, Long teamId) {
        return fetchByQuery(seasonYear, teamId, "", null);
    }

    public void createUserStatusForAllUsers(Integer seasonYear) {
        Optional<Season> season = seasonService.findBySeasonYear(seasonYear);
        if (season.isEmpty()) {
            return;
        }
        for (Goal goal : goalService.fetchByQuery(season.get().getSeasonYear(), null, null)) {
            createUserStatus(goal.getUser(), goal.getGoal(), season.get());
        }
    }

    public void createUserStatus(User u, Integer goal, Season season) {
        if (findByUserIdAndSeason(u.getId(), season.getSeasonYear()).isEmpty()) {
            UserStatus status = createEntity();
            status.setUser(u);
            status.setGoal(goal);
            status.setSeason(season);
            calculateUserStatus(status, true);
        }
    }

    public void calculateUserStatus(User u, Integer goal) {
        findByUserIdAndSeason(u.getId()).ifPresentOrElse((e) -> calculateUserStatus(e, true), () -> createUserStatus(u, goal, seasonService.findCurrentSeason()));
    }

    public void calculateUserStatus(User u, Season season) {
        findByUserIdAndSeason(u.getId(), season.getSeasonYear()).ifPresentOrElse((e) -> calculateUserStatus(e, true), () -> {
            if (CarryOverService.appliesTo(season.getSeasonYear())) {
                carryOverService.book(u, season.getSeasonYear(), 0);
                shortfallService.book(u, season.getSeasonYear(), 0);
            }
            calculateNextSeason(u, season.getSeasonYear());
        });
    }

    public void calculateUserStatus(UserStatus us) {
        calculateUserStatus(us, false);
    }

    public void calculateUserStatus(UserStatus us, boolean isCreate) {
        User user = us.getUser();
        int seasonYear = us.getSeason().getSeasonYear();
        Optional<Goal> userGoal = goalService.findByUserAndSeasonYear(user, seasonYear);
        if (userGoal.isEmpty()) return;
        int transactions = ownCredit(user, seasonYear);
        if (CarryOverService.appliesTo(seasonYear)) {
            int balance = balanceInto(user, seasonYear);
            carryOverService.book(user, seasonYear, Math.max(balance, 0));
            shortfallService.book(user, seasonYear, Math.max(-balance, 0));
            userGoal = goalService.findByUserAndSeasonYear(user, seasonYear);
            transactions += Math.max(balance, 0);
        } else {
            transactions += transitionInto(user, seasonYear);
        }
        us.setGoal(userGoal.get().getGoal());
        us.setTransactions(transactions);
        us.setTransition(Math.max(us.getTransactions() - us.getGoal(), 0));

        // Spouses count as one: both get the status of their combined goal and transactions
        Optional<UserStatus> spouseStatus = findSpouseStatus(us);
        StatusTotals totals = getStatusTotals(us, spouseStatus);
        us.setStatus(totals.status());
        save(us);
        spouseStatus.ifPresent(spouse -> {
            spouse.setStatus(totals.status());
            save(spouse);
        });
        calculateNextSeason(user, seasonYear);
    }

    /** What is left of a season is part of the next one's credit, so a late booking changes both. */
    private void calculateNextSeason(User user, int seasonYear) {
        if (CarryOverService.appliesTo(seasonYear + 1)) {
            findByUserIdAndSeason(user.getId(), seasonYear + 1).ifPresent(this::calculateUserStatus);
        }
    }

    /** The MyShare credit booked in the season itself. */
    private int ownCredit(User user, int seasonYear) {
        Integer sum = transactionItemService.sumCreditByUserAndSeasonYear(user, seasonYear, Account.MYSHARE);
        return sum == null ? 0 : sum;
    }

    /**
     * What the user brings into a season: the previous season's credit less its goal, negative when the goal was not
     * reached. Worked out from transactions and goals back to {@link #FIRST_STATUS_SEASON}, never from a status row:
     * those are missing for a season without a goal and can be out of date. A season without a goal passes on
     * whatever it got. Only seasons from {@link CarryOverService#FIRST_SEASON} on inherit a shortfall.
     */
    private int balanceInto(User user, int seasonYear) {
        if (seasonYear <= FIRST_STATUS_SEASON) {
            return transitionInto(user, seasonYear);
        }
        int previous = seasonYear - 1;
        int brought = balanceInto(user, previous);
        int credit = ownCredit(user, previous) + Math.max(brought, 0);
        // A goal already contains the shortfall brought into its season (ShortfallService)
        int due = goalService.findByUserAndSeasonYear(user, previous).map(Goal::getGoal).orElse(Math.max(-brought, 0));
        int balance = credit - due;
        return CarryOverService.appliesTo(seasonYear) ? balance : Math.max(balance, 0);
    }

    /** The rule before {@link CarryOverService#FIRST_SEASON}: last year's status, else the imported base credit. */
    private int transitionInto(User user, int seasonYear) {
        Optional<UserStatus> lastYearStatus = findByUserIdAndSeason(user.getId(), seasonYear - 1);
        if (lastYearStatus.isPresent()) {
            return Math.max(lastYearStatus.get().getTransition(), 0);
        }
        // Users who signed up in the app have no base credit
        Integer base = user.getBaseMyShareCredit();
        return base == null ? 0 : base;
    }

    public Optional<UserStatus> findSpouseStatus(UserStatus us) {
        Long spouseId = us.getUser().getSpouseId();
        if (spouseId == null) {
            return Optional.empty();
        }
        return findByUserIdAndSeason(spouseId, us.getSeason().getSeasonYear())
                .filter(spouse -> spouse.getGoal() != null);
    }

    public StatusTotals getStatusTotals(UserStatus us) {
        return getStatusTotals(us, findSpouseStatus(us));
    }

    private StatusTotals getStatusTotals(UserStatus us, Optional<UserStatus> spouseStatus) {
        int goal = us.getGoal();
        int transactions = us.getTransactions();
        if (spouseStatus.isPresent()) {
            goal += spouseStatus.get().getGoal();
            transactions += spouseStatus.get().getTransactions();
        }
        return new StatusTotals(goal, transactions);
    }

    @Override
    protected JpaRepository<UserStatus, Long> getRepository() {
        return repository;
    }

    @Override
    public Class<UserStatus> getEntityClass() {
        return UserStatus.class;
    }

    @Override
    public UserStatus createEntity() {
        return new UserStatus();
    }

}

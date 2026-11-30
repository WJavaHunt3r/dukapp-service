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

    public UserStatusService(UserStatusRepository repository, GoalService goalService, TransactionItemService transactionItemService, SeasonService seasonService) {
        this.repository = repository;
        this.goalService = goalService;
        this.transactionItemService = transactionItemService;
        this.seasonService = seasonService;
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
        findByUserIdAndSeason(u.getId(), season.getSeasonYear()).ifPresent((e) -> calculateUserStatus(e, true));
    }

    public void calculateUserStatus(UserStatus us) {
        calculateUserStatus(us, false);
    }

    public void calculateUserStatus(UserStatus us, boolean isCreate) {
        Integer transactions = 0;
        Integer sumCredit = transactionItemService.sumCreditByUserAndSeasonYear(us.getUser(), us.getSeason().getSeasonYear(), Account.MYSHARE);
        if (sumCredit != null) {
            transactions += sumCredit;
        }
        Optional<UserStatus> lastYearStatus = findByUserIdAndSeason(us.getUser().getId(), us.getSeason().getSeasonYear() - 1);
        if (lastYearStatus.isPresent()) {
            int transition = Math.max(lastYearStatus.get().getTransition(), 0);
            transactions += transition;
        } else {
            // Users who signed up in the app have no base credit
            Integer base = us.getUser().getBaseMyShareCredit();
            transactions += base == null ? 0 : base;
        }
        Optional<Goal> userGoal = goalService.findByUserAndSeasonYear(us.getUser(), us.getSeason().getSeasonYear());
        if (userGoal.isEmpty()) return;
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

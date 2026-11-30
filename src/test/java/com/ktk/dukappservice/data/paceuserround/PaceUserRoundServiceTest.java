package com.ktk.dukappservice.data.paceuserround;

import com.ktk.dukappservice.data.goals.GoalService;
import com.ktk.dukappservice.data.rounds.Round;
import com.ktk.dukappservice.data.rounds.RoundService;
import com.ktk.dukappservice.data.seasons.Season;
import com.ktk.dukappservice.data.transactionitems.TransactionItemService;
import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.data.users.UserService;
import com.ktk.dukappservice.data.userstatus.StatusTotals;
import com.ktk.dukappservice.data.userstatus.UserStatus;
import com.ktk.dukappservice.data.userstatus.UserStatusService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** For users without next season's goal a round goal above 100 % counts as 100 %. */
class PaceUserRoundServiceTest {
    private final PaceUserRoundRepository repository = mock(PaceUserRoundRepository.class);
    private final UserStatusService statuses = mock(UserStatusService.class);
    private final GoalService goals = mock(GoalService.class);
    private final PaceUserRoundService service = new PaceUserRoundService(repository, mock(TransactionItemService.class),
            mock(RoundService.class), statuses, mock(UserService.class), goals);
    private final User user = new User();
    private final Round round = new Round();
    private final UserStatus status = new UserStatus();
    private final PaceUserRound pur = new PaceUserRound();

    @BeforeEach
    void setUp() {
        user.setId(1L);
        Season season = new Season();
        season.setSeasonYear(2026);
        round.setSeason(season);
        round.setMyShareGoal(80.0);
        round.setLocalMyShareGoal(90.0);
        status.setUser(user);
        status.setSeason(season);
        status.setGoal(100);
        pur.setUser(user);
        pur.setRound(round);
        when(repository.findByUserAndRound(user, round)).thenReturn(Optional.of(pur));
        when(statuses.findByUserIdAndSeason(1L, 2026)).thenReturn(Optional.of(status));
        when(repository.save(any(PaceUserRound.class))).thenAnswer(i -> i.getArgument(0));
    }

    private void withStatus(double value, int transactions) {
        status.setStatus(value);
        status.setTransactions(transactions);
        when(statuses.getStatusTotals(status)).thenReturn(new StatusTotals(100, transactions));
    }

    private void roundGoals(double myShareGoal, double localGoal) {
        round.setMyShareGoal(myShareGoal);
        round.setLocalMyShareGoal(localGoal);
    }

    @Test
    void withoutNextSeasonsGoalARoundGoalOverHundredCountsAsHundred() {
        roundGoals(110.0, 110.0);
        withStatus(1.0, 100);
        when(goals.withoutNextSeasonGoal(1L, 2026)).thenReturn(true);

        service.calculateUserRoundStatus(round, user);

        assertThat(pur.isOnTrack()).isTrue();
        assertThat(pur.isLocalOnTrack()).isTrue();
        assertThat(pur.getRoundMyShareGoal()).isZero();
    }

    @Test
    void withNextSeasonsGoalTheRoundGoalOverHundredStays() {
        roundGoals(110.0, 110.0);
        withStatus(1.0, 100);

        service.calculateUserRoundStatus(round, user);

        assertThat(pur.isOnTrack()).isFalse();
        assertThat(pur.isLocalOnTrack()).isFalse();
        assertThat(pur.getRoundMyShareGoal()).isEqualTo(10);
    }

    @Test
    void roundGoalsUpToHundredAreTheSameForEveryone() {
        withStatus(0.85, 85);
        when(goals.withoutNextSeasonGoal(1L, 2026)).thenReturn(true);

        service.calculateUserRoundStatus(round, user);

        assertThat(pur.isOnTrack()).isTrue();        // 80 %
        assertThat(pur.isLocalOnTrack()).isFalse();  // 90 %
        assertThat(pur.getRoundMyShareGoal()).isEqualTo(5);
    }

    @Test
    void theRule() {
        assertThat(RoundStatusCalculator.goalPercentage(110, true)).isEqualTo(100);
        assertThat(RoundStatusCalculator.goalPercentage(110, false)).isEqualTo(110);
        assertThat(RoundStatusCalculator.goalPercentage(90, true)).isEqualTo(90);
    }
}

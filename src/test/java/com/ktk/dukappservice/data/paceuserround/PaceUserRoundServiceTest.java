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

/** Users over 100% without next season's goal are not measured in the current round. */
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

    @Test
    void overHundredPercentWithoutNextYearsGoalIsNotMeasured() {
        withStatus(1.2, 120);

        service.calculateUserRoundStatus(round, user);

        assertThat(pur.isMeasured()).isFalse();
        assertThat(pur.isLocalOnTrack()).isTrue();
        verify(goals).hasGoal(1L, 2027);
    }

    @Test
    void overHundredPercentWithNextYearsGoalIsMeasured() {
        withStatus(1.2, 120);
        when(goals.hasGoal(1L, 2027)).thenReturn(true);

        service.calculateUserRoundStatus(round, user);

        assertThat(pur.isMeasured()).isTrue();
    }

    @Test
    void upToHundredPercentIsAlwaysMeasured() {
        withStatus(1.0, 100);
        pur.setMeasured(false);

        service.calculateUserRoundStatus(round, user);

        assertThat(pur.isMeasured()).isTrue();
        verify(goals, never()).hasGoal(any(), any());
    }

    @Test
    void theRule() {
        assertThat(RoundStatusCalculator.isMeasured(1.01, false)).isFalse();
        assertThat(RoundStatusCalculator.isMeasured(1.01, true)).isTrue();
        assertThat(RoundStatusCalculator.isMeasured(0.5, false)).isTrue();
    }
}

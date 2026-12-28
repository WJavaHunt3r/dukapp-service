package com.ktk.dukappservice.mapper;

import com.ktk.dukappservice.data.goals.GoalRepository;
import com.ktk.dukappservice.data.goals.GoalService;
import com.ktk.dukappservice.data.rounds.Round;
import com.ktk.dukappservice.data.seasons.Season;
import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.data.userstatus.StatusTotals;
import com.ktk.dukappservice.data.userstatus.UserStatus;
import com.ktk.dukappservice.data.userstatus.UserStatusService;
import com.ktk.dukappservice.dto.UserStatusDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/** On a status card a round goal above 100 % counts as 100 % for users without next season's goal. */
class UserStatusMapperTest {
    private final UserStatusService statuses = mock(UserStatusService.class);
    private final GoalRepository goalRepository = mock(GoalRepository.class);
    private final UserStatusMapper mapper = new UserStatusMapper(statuses, new GoalService(goalRepository));
    private final UserStatus status = new UserStatus();
    private final Round round = new Round();

    @BeforeEach
    void setUp() {
        Season season = new Season();
        season.setSeasonYear(2026);
        User user = new User();
        user.setId(1L);
        status.setUser(user);
        status.setSeason(season);
        status.setGoal(100);
        status.setTransactions(30);
        status.setStatus(0.3);
        round.setSeason(season);
        round.setMyShareGoal(80.0);
        round.setLocalMyShareGoal(90.0);
        when(statuses.getStatusTotals(status)).thenReturn(new StatusTotals(100, 30));
    }

    private void reachedTheSeasonsGoal(double roundGoal) {
        round.setMyShareGoal(roundGoal);
        round.setLocalMyShareGoal(roundGoal);
        status.setStatus(1.0);
        status.setTransactions(100);
        when(statuses.getStatusTotals(status)).thenReturn(new StatusTotals(100, 100));
    }

    @Test
    void withoutNextSeasonsGoalARoundGoalOverHundredCountsAsHundred() {
        reachedTheSeasonsGoal(110.0);

        UserStatusDto dto = mapper.entityToDto(status, round);

        assertThat(dto.isOnTrack()).isTrue();
        assertThat(dto.isLocalOnTrack()).isTrue();
        assertThat(dto.getToLocalOnTrack()).isZero();
    }

    @Test
    void withNextSeasonsGoalTheRoundGoalOverHundredStays() {
        reachedTheSeasonsGoal(110.0);
        when(goalRepository.existsByUserIdAndSeasonYear(1L, 2027)).thenReturn(true);

        UserStatusDto dto = mapper.entityToDto(status, round);

        assertThat(dto.isLocalOnTrack()).isFalse();
        assertThat(dto.getToLocalOnTrack()).isEqualTo(10);
    }

    @Test
    void roundGoalsUpToHundredAreAsBefore() {
        UserStatusDto dto = mapper.entityToDto(status, round);

        assertThat(dto.isLocalOnTrack()).isFalse();
        assertThat(dto.getToLocalOnTrack()).isEqualTo(60);
        verifyNoInteractions(goalRepository);
    }

    @Test
    void theCardGetsTheRoundsGoalInPercentAndCredit() {
        round.setRoundNumber(4);
        round.setEndDateTime(java.time.LocalDateTime.of(2026, 4, 30, 23, 59));
        when(statuses.getStatusTotals(status)).thenReturn(new StatusTotals(200, 50));

        UserStatusDto dto = mapper.entityToDto(status, round);

        assertThat(dto.getRoundNumber()).isEqualTo(4);
        assertThat(dto.getRoundEndDate()).isEqualTo(java.time.LocalDate.of(2026, 4, 30));
        assertThat(dto.getRoundGoalPercent()).isEqualTo(90.0);
        assertThat(dto.getRoundGoalCredit()).isEqualTo(180);
        assertThat(dto.getTotalGoal()).isEqualTo(200);
        assertThat(dto.getTotalTransactions()).isEqualTo(50);
        assertThat(dto.isSharedWithSpouse()).isTrue();
        assertThat(dto.getToLocalOnTrack()).isEqualTo(130);
    }

    @Test
    void withoutSpouseTheTotalsAreTheUsersOwn() {
        UserStatusDto dto = mapper.entityToDto(status, round);

        assertThat(dto.isSharedWithSpouse()).isFalse();
        assertThat(dto.getRoundGoalCredit()).isEqualTo(90);
    }
}

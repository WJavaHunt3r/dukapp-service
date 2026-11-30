package com.ktk.dukappservice.data.goals;

import com.ktk.dukappservice.data.goals.CampGoalService.Action;
import com.ktk.dukappservice.data.goals.CampGoalService.GoalChange;
import com.ktk.dukappservice.data.goals.CampGoalService.Plan;
import com.ktk.dukappservice.data.paceuserround.PaceUserRoundService;
import com.ktk.dukappservice.data.rounds.Round;
import com.ktk.dukappservice.data.rounds.RoundService;
import com.ktk.dukappservice.data.seasons.Season;
import com.ktk.dukappservice.data.seasons.SeasonService;
import com.ktk.dukappservice.data.usercamps.UserCampRepository;
import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.data.users.UserRepository;
import com.ktk.dukappservice.data.userstatus.UserStatus;
import com.ktk.dukappservice.data.userstatus.UserStatusService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CampGoalServiceTest {
    private final GoalRepository goals = mock(GoalRepository.class);
    private final UserCampRepository userCamps = mock(UserCampRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final SeasonService seasons = mock(SeasonService.class);
    private final UserStatusService statuses = mock(UserStatusService.class);
    private final PaceUserRoundService rounds = mock(PaceUserRoundService.class);
    private final RoundService roundService = mock(RoundService.class);
    private final CampGoalService service = new CampGoalService(goals, userCamps, users, seasons, statuses, rounds, roundService);
    private final Season season = new Season();
    private final Round currentRound = new Round();
    private final User anna = user(1L, "Anna");
    private final User bela = user(2L, "Béla");
    private final User cili = user(3L, "Cili");
    private final User dani = user(4L, "Dani");
    private Goal belaGoal;
    private Goal ciliGoal;

    @BeforeEach
    void setUp() {
        season.setSeasonYear(2027);
        when(seasons.findBySeasonYear(2027)).thenReturn(Optional.of(season));
        when(roundService.getCurrentRound()).thenReturn(currentRound);
        belaGoal = goal(bela, 100);
        ciliGoal = goal(cili, 50);
        Goal daniGoal = goal(dani, 70);
        when(goals.findAllBySeasonYear(2027)).thenReturn(List.of(belaGoal, ciliGoal, daniGoal));
        // anna: no goal yet, bela: differs, cili: equal, dani: no camps
        when(userCamps.sumPricesPerUser(2027)).thenReturn(List.of(
                new Object[]{1L, 160000L, 1L}, new Object[]{2L, 260000L, 2L}, new Object[]{3L, 50L, 1L}));
        when(users.findAllById(anyIterable())).thenReturn(List.of(anna, bela, cili, dani));
    }

    private static User user(Long id, String name) {
        User user = new User();
        user.setId(id);
        user.setFirstname(name);
        user.setLastname("");
        return user;
    }

    private Goal goal(User user, int value) {
        Goal goal = new Goal();
        goal.setUser(user);
        goal.setSeason(season);
        goal.setGoal(value);
        return goal;
    }

    @Test
    void thePlanCreatesUpdatesAndKeepsGoalsWithoutWriting() {
        Plan plan = service.plan(2027);

        assertThat(plan.changes()).extracting(GoalChange::userId, GoalChange::action, GoalChange::newGoal).containsExactly(
                tuple(1L, Action.CREATE, 160000), tuple(2L, Action.UPDATE, 260000),
                tuple(3L, Action.UNCHANGED, 50), tuple(4L, Action.NO_CAMPS, null));
        assertThat(plan.counts()).containsEntry(Action.CREATE, 1).containsEntry(Action.NO_CAMPS, 1);
        verify(goals, never()).save(any());
    }

    @Test
    void applyingWritesOnlyChangesAndRecalculatesTheStatuses() {
        when(statuses.findByUserIdAndSeason(2L, 2027)).thenReturn(Optional.of(new UserStatus()));

        Plan plan = service.apply(2027);

        assertThat(plan.applied()).isTrue();
        ArgumentCaptor<Goal> saved = ArgumentCaptor.forClass(Goal.class);
        verify(goals, times(2)).save(saved.capture());
        assertThat(saved.getAllValues()).extracting(Goal::getGoal).containsExactly(160000, 260000);
        assertThat(saved.getAllValues().get(0).getUser()).isSameAs(anna);
        assertThat(belaGoal.getGoal()).isEqualTo(260000);
        assertThat(ciliGoal.getGoal()).isEqualTo(50);
        verify(statuses).createUserStatus(anna, 160000, season);
        verify(statuses).calculateUserStatus(bela, season);
        verify(rounds).calculateUserRoundStatus(currentRound, anna);
        verify(rounds).calculateUserRoundStatus(currentRound, bela);
        verify(rounds, never()).calculateUserRoundStatus(currentRound, cili);
    }
}

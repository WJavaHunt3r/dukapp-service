package com.ktk.dukappservice.data.userstatus;

import com.ktk.dukappservice.data.goals.Goal;
import com.ktk.dukappservice.data.goals.GoalService;
import com.ktk.dukappservice.data.seasons.Season;
import com.ktk.dukappservice.data.seasons.SeasonService;
import com.ktk.dukappservice.data.transactionitems.TransactionItemService;
import com.ktk.dukappservice.data.users.User;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class UserStatusServiceTest {
    private final UserStatusRepository repository = mock(UserStatusRepository.class);
    private final GoalService goals = mock(GoalService.class);
    private final TransactionItemService items = mock(TransactionItemService.class);
    private final UserStatusService service = new UserStatusService(repository, goals, items, mock(SeasonService.class),
            mock(CarryOverService.class), mock(ShortfallService.class));

    /** Next season's goal for a user who signed up in the app: no status this season and no base credit. */
    @Test
    void aStatusIsCreatedForUsersWithoutBaseCreditOrLastYearsStatus() {
        User user = new User();
        user.setId(1L);
        Season season = new Season();
        season.setSeasonYear(2027);
        Goal goal = new Goal();
        goal.setGoal(160000);
        when(repository.findByUserIdAndSeasonYear(eq(1L), anyInt())).thenReturn(Optional.empty());
        when(goals.findByUserAndSeasonYear(user, 2027)).thenReturn(Optional.of(goal));

        service.createUserStatus(user, 160000, season);

        ArgumentCaptor<UserStatus> saved = ArgumentCaptor.forClass(UserStatus.class);
        verify(repository).save(saved.capture());
        assertThat(saved.getValue().getTransactions()).isZero();
        assertThat(saved.getValue().getGoal()).isEqualTo(160000);
        assertThat(saved.getValue().getStatus()).isZero();
    }
}

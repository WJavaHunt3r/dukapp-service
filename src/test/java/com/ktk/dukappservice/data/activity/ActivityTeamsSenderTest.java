package com.ktk.dukappservice.data.activity;

import com.ktk.dukappservice.service.microsoft.MicrosoftService;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ActivityTeamsSenderTest {

    private final ActivityService activityService = mock(ActivityService.class);
    private final MicrosoftService microsoftService = mock(MicrosoftService.class);
    /** Runs the background work only when the test says so. */
    private final List<Runnable> queued = new ArrayList<>();
    private final ActivityTeamsSender sender = new ActivityTeamsSender(activityService, microsoftService, queued::add);

    private Activity activity(boolean registeredInTeams) {
        Activity activity = new Activity();
        activity.setId(7L);
        activity.setRegisteredInApp(true);
        activity.setRegisteredInTeams(registeredInTeams);
        when(activityService.findById(7L)).thenReturn(Optional.of(activity));
        return activity;
    }

    private void runQueued() {
        List<Runnable> now = new ArrayList<>(queued);
        queued.clear();
        now.forEach(Runnable::run);
    }

    @Test
    void the_activity_is_sent_after_the_answer_and_then_marked_as_registered_in_teams() throws Exception {
        Activity activity = activity(false);

        assertThat(sender.sendLater(7L)).isTrue();
        verifyNoInteractions(microsoftService); // nothing yet: the registration has been answered first

        runQueued();
        verify(microsoftService).sendActivityToSharePointListItem(activity);
        assertThat(activity.isRegisteredInTeams()).isTrue();
        verify(activityService).save(activity);
    }

    @Test
    void while_it_is_being_sent_nobody_else_can_send_it_and_afterwards_they_can() {
        activity(false);

        assertThat(sender.sendLater(7L)).isTrue();
        assertThat(sender.sendLater(7L)).isFalse();
        assertThat(sender.claim(7L)).isFalse(); // the app's "register in Teams" button

        runQueued();
        assertThat(sender.claim(7L)).isTrue();
    }

    @Test
    void a_failed_send_leaves_it_unregistered_in_teams_so_it_can_be_sent_again() throws Exception {
        Activity activity = activity(false);
        doThrow(new IllegalStateException("Graph down")).when(microsoftService).sendActivityToSharePointListItem(any());

        sender.sendLater(7L);
        runQueued();

        assertThat(activity.isRegisteredInTeams()).isFalse();
        verify(activityService, never()).save(any());
        assertThat(sender.claim(7L)).isTrue();
    }

    @Test
    void an_activity_already_in_teams_is_not_sent_twice() throws Exception {
        activity(true);

        sender.sendLater(7L);
        runQueued();

        verify(microsoftService, never()).sendActivityToSharePointListItem(any());
    }
}

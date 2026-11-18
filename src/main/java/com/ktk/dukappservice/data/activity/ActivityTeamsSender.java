package com.ktk.dukappservice.data.activity;

import com.ktk.dukappservice.service.microsoft.MicrosoftService;
import com.microsoft.graph.models.odataerrors.ODataError;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/**
 * Sends a registered activity to SharePoint (list item, worksheet, for paid jobs the employer's e-mail) after the
 * registration has been answered: those are several Microsoft calls in a row, which made registering an activity
 * take much longer than a MyShare transaction. When the send fails, the activity stays "not registered in Teams" and
 * {@code POST /api/activity/{id}/registerInTeams} sends it again; the MyShare transaction stays booked.
 * <p>
 * An activity is sent by one call at a time ({@link #claim}), so the app's "register in Teams" button pressed while the
 * background send runs can't create a second list item.
 */
@Service
public class ActivityTeamsSender {

    private static final Logger LOG = LoggerFactory.getLogger(ActivityTeamsSender.class);

    private final ActivityService activityService;
    private final MicrosoftService microsoftService;
    private final Executor executor;
    private final Set<Long> sending = ConcurrentHashMap.newKeySet();

    @Autowired
    public ActivityTeamsSender(ActivityService activityService, MicrosoftService microsoftService) {
        this(activityService, microsoftService, Executors.newVirtualThreadPerTaskExecutor());
    }

    ActivityTeamsSender(ActivityService activityService, MicrosoftService microsoftService, Executor executor) {
        this.activityService = activityService;
        this.microsoftService = microsoftService;
        this.executor = executor;
    }

    /** Sends the activity in the background; false when it is already being sent. */
    public boolean sendLater(Long activityId) {
        if (!claim(activityId)) {
            return false;
        }
        executor.execute(() -> {
            try {
                send(activityId);
            } catch (Exception e) {
                LOG.error("Sending activity {} to SharePoint failed, it can be sent again from the app: {}",
                        activityId, reason(e), e);
            } finally {
                release(activityId);
            }
        });
        return true;
    }

    /** Takes the activity for sending; false when another call is sending it. Always {@link #release} afterwards. */
    public boolean claim(Long activityId) {
        return sending.add(activityId);
    }

    public void release(Long activityId) {
        sending.remove(activityId);
    }

    private void send(Long activityId) throws Exception {
        // read again: the request that registered it has saved it by now
        Activity activity = activityService.findById(activityId).orElse(null);
        if (activity == null || activity.isRegisteredInTeams()) {
            return;
        }
        microsoftService.sendActivityToSharePointListItem(activity);
        activity.setRegisteredInTeams(true);
        activityService.save(activity);
    }

    private static String reason(Exception e) {
        if (e instanceof ODataError odata) {
            return MicrosoftService.graphReason(odata);
        }
        return e.toString();
    }
}

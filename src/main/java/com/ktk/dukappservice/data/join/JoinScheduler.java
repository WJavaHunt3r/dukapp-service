package com.ktk.dukappservice.data.join;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Looks for the running month's winner (after every changing request, see {@link JoinDetectionFilter}, and every minute
 * for what changes without one, such as a new round's rows) and stores a month's counts right after it ended.
 */
@Component
public class JoinScheduler {
    private static final Logger LOG = LoggerFactory.getLogger(JoinScheduler.class);

    private final JoinService joinService;

    public JoinScheduler(JoinService joinService) {
        this.joinService = joinService;
    }

    @Scheduled(cron = "0 * * * * *")
    public void everyMinute() {
        try {
            joinService.storeFinishedMonths();
        } catch (Exception e) {
            LOG.error("Storing the JOIN months failed", e);
        }
        detectWinner();
    }

    /** One at a time. Never throws: the request that led here has succeeded, and the next minute tries again. */
    public synchronized void detectWinner() {
        try {
            joinService.detectWinner();
        } catch (Exception e) {
            LOG.error("Looking for the JOIN month's winner failed", e);
        }
    }
}

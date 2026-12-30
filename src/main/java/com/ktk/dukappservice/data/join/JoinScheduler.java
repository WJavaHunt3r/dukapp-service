package com.ktk.dukappservice.data.join;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Stores a month's result right after it ended; checked every minute, so a restart at midnight loses nothing. */
@Component
public class JoinScheduler {
    private static final Logger LOG = LoggerFactory.getLogger(JoinScheduler.class);

    private final JoinService joinService;

    public JoinScheduler(JoinService joinService) {
        this.joinService = joinService;
    }

    @Scheduled(cron = "0 * * * * *")
    public void storeFinishedMonths() {
        try {
            joinService.storeFinishedMonths();
        } catch (Exception e) {
            LOG.error("Storing the JOIN months failed", e);
        }
    }
}

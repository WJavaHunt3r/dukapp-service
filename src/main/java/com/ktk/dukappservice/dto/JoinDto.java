package com.ktk.dukappservice.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * The JOIN competition as everyone in it sees it: group totals only, no names.
 *
 * @param threshold      percent of a group that has to be on track
 * @param u18Competitors how many compete at the moment
 */
public record JoinDto(int seasonYear, LocalDate startDate, LocalDate endDate, int threshold,
                      int u18Competitors, int ungCompetitors, List<Month> months) {

    public enum State {UPCOMING, RUNNING, FINISHED}

    /**
     * @param localGoal the round's local goal in percent, null without a round
     * @param u18       null for an upcoming month, and for a finished one without a result
     * @param measured  false while there are no on-track figures (no round for the month)
     * @param storedAt  when the finished month's result was stored, null = not stored
     * @param corrected the stored counts were typed in by an admin
     */
    public record Month(int month, State state, boolean samvirkGreen, Double localGoal, boolean measured,
                        Group u18, Group ung, LocalDateTime storedAt, boolean corrected) {
    }

    /**
     * @param percentage whole percent, rounded down
     * @param needed     how many have to be on track to reach the threshold
     * @param reached    the threshold is reached
     * @param won        all conditions are met: the month is won, or in a running month would be as it stands
     */
    public record Group(int count, int onTrack, int percentage, int needed, boolean reached, boolean won) {
    }
}

package com.ktk.dukappservice.data.join;

import java.time.LocalDate;
import java.util.Optional;

/**
 * The rules of the JOIN competition, all in one place: who takes part, in which group, and what wins a month.
 * Only the end date is not fixed here ({@link JoinCompetition}, set by an admin); {@link #DEFAULT_END} is used until then.
 */
public final class JoinRules {
    public static final int SEASON_YEAR = 2027;
    public static final LocalDate START = LocalDate.of(SEASON_YEAR, 1, 1);
    public static final LocalDate DEFAULT_END = LocalDate.of(SEASON_YEAR, 6, 30);

    /** The competitors' church; it is also who sees the competition. */
    public static final long CHURCH_ID = 1L;

    /** The share of a group that has to be on track with the local goal, in percent. */
    public static final int THRESHOLD_PERCENT = 90;

    /** UNG: up to 29, also those who turn 30 during 2027 ... */
    public static final LocalDate UNG_FIRST_BIRTH_DATE = LocalDate.of(1997, 1, 1);
    /** ... and from 18, turned before 2027: those who turn 18 during 2027 stay in U18 all year. */
    public static final LocalDate UNG_LAST_BIRTH_DATE = LocalDate.of(2008, 12, 31);
    /** U18: everyone younger who is at least 13 by 30 June 2027. */
    public static final LocalDate U18_LAST_BIRTH_DATE = LocalDate.of(2014, 6, 30);

    private JoinRules() {
    }

    /** The group for the whole competition; empty for other ages and without a birth date. */
    public static Optional<JoinGroup> groupOf(LocalDate birthDate) {
        if (birthDate == null || birthDate.isBefore(UNG_FIRST_BIRTH_DATE) || birthDate.isAfter(U18_LAST_BIRTH_DATE)) {
            return Optional.empty();
        }
        return Optional.of(birthDate.isAfter(UNG_LAST_BIRTH_DATE) ? JoinGroup.U18 : JoinGroup.UNG);
    }

    /** Compared on the exact counts: 89.9 % is not enough, however it is rounded. An empty group reaches nothing. */
    public static boolean reached(int count, int onTrack) {
        return count > 0 && onTrack * 100L >= (long) THRESHOLD_PERCENT * count;
    }

    /** UNG also needs a green Samvirk. The group that gets here first wins the month ({@link JoinMonth#detect}). */
    public static boolean meetsGoal(JoinGroup group, int count, int onTrack, boolean samvirkGreen) {
        return reached(count, onTrack) && (group == JoinGroup.U18 || samvirkGreen);
    }

    /** How many have to be on track for the threshold. */
    public static int needed(int count) {
        return (int) Math.ceilDiv((long) THRESHOLD_PERCENT * count, 100);
    }

    /** Whole percent, rounded down, so 90 % is only shown when it is reached. */
    public static int percentage(int count, int onTrack) {
        return count == 0 ? 0 : (int) (onTrack * 100L / count);
    }
}

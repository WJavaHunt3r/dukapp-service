package com.ktk.dukappservice.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * The reading plan as the app shows it: the plan, its weeks, what the caller has read and the totals.
 * {@code open} is false before the start and after the end date, when nothing can be marked any more.
 * {@code participants} and {@code totalReadings} count only the caller's group (members or guests), like the ranking.
 */
public record ReadingPlanDto(Long id, String title, String bookKey, int itemCount, LocalDate startDate, LocalDate endDate,
                             String description, boolean open, List<Week> weeks, List<Integer> myItems,
                             long participants, long totalReadings) {

    public record Week(int weekNumber, int startItem, int endItem, LocalDate startsOn, LocalDate endsOn) {
    }
}

package com.ktk.dukappservice.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * A user's camps of this year and next year. {@code total}/{@code count}: the camps they take part in.
 * {@code price}: what they pay (their registration's price, else {@code defaultPrice}, the fee for their age band).
 */
public record CampOverviewDto(Long userId, String name, List<Season> seasons) {

    public record Season(int seasonYear, int total, int count, List<CampEntry> camps) {
    }

    public record CampEntry(Long campId, String campName, LocalDate campDate, LocalDate financeCheckDate,
                            int price, int defaultPrice, boolean under18, boolean registered, boolean participates,
                            Long userCampId) {
    }
}

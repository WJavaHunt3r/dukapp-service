package com.ktk.dukappservice.dto;

import java.util.List;

/**
 * One page of the ranking, and where the caller stands (null rank = nothing read yet). The ranking counts psalms
 * (items) read plus the points of the articles read. Fields only grow: {@code count} is the total points of a person,
 * {@code myCount} the number of items the caller has read (as before articles existed), the rest is new.
 */
public record ReadingPlanLeaderboardDto(List<Entry> entries, long total, int page, int size, Integer myRank, int myCount,
                                        int myPoints, int myArticlePoints) {

    /** {@code rank} is a competition rank: people with the same points share it. {@code count} = items + article points. */
    public record Entry(int rank, Long userId, String name, int count, int articlePoints) {
    }
}

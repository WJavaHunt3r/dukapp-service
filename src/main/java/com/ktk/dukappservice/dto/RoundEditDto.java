package com.ktk.dukappservice.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/** The fields of a round an admin edits; everything else (church status, winner, derived points) is left alone. */
@Getter
@Setter
@NoArgsConstructor
public class RoundEditDto {
    @NotNull
    private Long seasonId;

    @NotNull
    @Min(1)
    @Max(12)
    private Integer roundNumber;

    @NotNull
    private LocalDateTime startDateTime;

    @NotNull
    private LocalDateTime endDateTime;

    /** Points are frozen from here on. Defaults to a day before the end. */
    private LocalDateTime freezeDateTime;

    @NotNull
    @Min(0)
    private Double myShareGoal;

    @Min(0)
    private Double localMyShareGoal;

    @Min(0)
    private Integer samvirkGoal;

    @Min(0)
    private Integer samvirkChurchGoal;

    /** Null leaves it as it is (true for a new round). */
    private Boolean activeRound;

    /**
     * The Samvirk church status of the round, a percentage that counts towards the common goal
     * (churchGoal * 2 - status, see PaceUserRoundController). Null leaves it as it is (0 for a new round).
     */
    @Min(0)
    private Double samvirkChurchStatus;
}

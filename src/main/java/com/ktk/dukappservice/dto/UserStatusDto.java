package com.ktk.dukappservice.dto;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Setter
@Getter
@NoArgsConstructor
public class UserStatusDto {
    private Long id;

    private String name;

    private Long userId;

    private Integer goal;

    private double status;

    private Integer transactions;

    private Integer transition ;

    private Integer seasonYear;

    private boolean onTrack;

    private boolean localOnTrack;

    private Integer toOnTrack;

    private Integer toLocalOnTrack;

    /** The current round (its number and last day) and its local goal: the share of the season's goal ({@code
     * roundGoalPercent}, after the rule for users without next season's goal) and in credit ({@code roundGoalCredit}). */
    private Integer roundNumber;

    private java.time.LocalDate roundEndDate;

    private Double roundGoalPercent;

    private Integer roundGoalCredit;

    /** What the status is measured on: the couple's goal and credit for spouses ({@code sharedWithSpouse}), else the user's own. */
    private Integer totalGoal;

    private Integer totalTransactions;

    private boolean sharedWithSpouse;

}

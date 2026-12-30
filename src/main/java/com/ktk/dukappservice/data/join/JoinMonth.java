package com.ktk.dukappservice.data.join;

import com.ktk.dukappservice.data.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * A month of the competition: UNG's Samvirk (set by an admin, red without a row), when each group first reached its
 * goal, the winner, and once the month is over its final counts. The counts are kept because the round's rows are
 * recalculated with money that came in later.
 */
@Getter
@Setter
@Entity
@Table(name = "JOIN_MONTHS", uniqueConstraints =
        {@UniqueConstraint(name = "UniqueJoinMonth", columnNames = {"SEASON_YEAR", "MONTH_NUMBER"})})
public class JoinMonth extends BaseEntity<JoinMonth, Long> {

    @Column(name = "SEASON_YEAR")
    @NotNull
    private Integer seasonYear;

    /** 1 = January. */
    @Column(name = "MONTH_NUMBER")
    @NotNull
    private Integer monthNumber;

    @Column(name = "SAMVIRK_GREEN", columnDefinition = "boolean default false")
    private boolean samvirkGreen;

    /** When the server first saw that U18 had reached its goal; stays when the group drops below it again. */
    @Column(name = "U18_REACHED_AT")
    private LocalDateTime u18ReachedAt;

    @Column(name = "UNG_REACHED_AT")
    private LocalDateTime ungReachedAt;

    /** Null = not decided yet. */
    @Enumerated(EnumType.STRING)
    @Column(name = "WINNER")
    private JoinWinner winner;

    @Column(name = "WINNER_BY_ADMIN", columnDefinition = "boolean default false")
    private boolean winnerByAdmin;

    /** When the finished month's counts were stored; null = not yet, and the ones below are empty too. */
    @Column(name = "STORED_AT")
    private LocalDateTime storedAt;

    @Column(name = "U18_COUNT")
    private Integer u18Count;

    @Column(name = "U18_ON_TRACK")
    private Integer u18OnTrack;

    @Column(name = "UNG_COUNT")
    private Integer ungCount;

    @Column(name = "UNG_ON_TRACK")
    private Integer ungOnTrack;

    /** The counts were typed in by an admin. */
    @Column(name = "CORRECTED", columnDefinition = "boolean default false")
    private boolean corrected;

    /**
     * Notes who has reached the goal by now. The first group wins the month and stays the winner; both at once is a
     * tie. Answers whether anything changed.
     */
    boolean detect(JoinCounts counts, LocalDateTime now) {
        boolean u18 = u18ReachedAt == null && JoinRules.meetsGoal(JoinGroup.U18, counts.u18Count(), counts.u18OnTrack(), samvirkGreen);
        boolean ung = ungReachedAt == null && JoinRules.meetsGoal(JoinGroup.UNG, counts.ungCount(), counts.ungOnTrack(), samvirkGreen);
        if (u18) {
            u18ReachedAt = now;
        }
        if (ung) {
            ungReachedAt = now;
        }
        // NOBODY: the month was over, but the end date was moved and it goes on
        if ((u18 || ung) && (winner == null || winner == JoinWinner.NOBODY)) {
            winner = u18 && ung ? JoinWinner.TIE : JoinWinner.of(u18 ? JoinGroup.U18 : JoinGroup.UNG);
            winnerByAdmin = false;
        }
        return u18 || ung;
    }

    /** The final counts of a month that is over. They don't change the winner: that is decided while it runs. */
    void store(JoinCounts counts, boolean corrected, LocalDateTime now) {
        u18Count = counts.u18Count();
        u18OnTrack = counts.u18OnTrack();
        ungCount = counts.ungCount();
        ungOnTrack = counts.ungOnTrack();
        this.corrected = corrected;
        storedAt = now;
        if (winner == null) {
            winner = JoinWinner.NOBODY;
        }
    }
}

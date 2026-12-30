package com.ktk.dukappservice.data.join;

import com.ktk.dukappservice.data.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * A month of the competition: UNG's Samvirk (set by an admin, red without a row) and, once the month is over, its
 * result. The result is kept because the round's rows are recalculated with money that came in later.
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

    /** When the result was stored; null = no result yet, and the ones below are empty too. */
    @Column(name = "STORED_AT")
    private LocalDateTime storedAt;

    @Column(name = "U18_COUNT")
    private Integer u18Count;

    @Column(name = "U18_ON_TRACK")
    private Integer u18OnTrack;

    @Column(name = "U18_WON")
    private Boolean u18Won;

    @Column(name = "UNG_COUNT")
    private Integer ungCount;

    @Column(name = "UNG_ON_TRACK")
    private Integer ungOnTrack;

    @Column(name = "UNG_WON")
    private Boolean ungWon;

    /** The counts were typed in by an admin. */
    @Column(name = "CORRECTED", columnDefinition = "boolean default false")
    private boolean corrected;

    void store(JoinCounts counts, boolean corrected, LocalDateTime now) {
        u18Count = counts.u18Count();
        u18OnTrack = counts.u18OnTrack();
        ungCount = counts.ungCount();
        ungOnTrack = counts.ungOnTrack();
        this.corrected = corrected;
        storedAt = now;
        decide();
    }

    /** Works out the winners from the stored counts and the Samvirk. */
    void decide() {
        if (storedAt == null) {
            return;
        }
        u18Won = JoinRules.wins(JoinGroup.U18, u18Count, u18OnTrack, samvirkGreen);
        ungWon = JoinRules.wins(JoinGroup.UNG, ungCount, ungOnTrack, samvirkGreen);
    }
}

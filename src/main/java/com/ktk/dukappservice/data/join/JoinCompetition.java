package com.ktk.dukappservice.data.join;

import com.ktk.dukappservice.data.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;

/** What an admin can set for the whole competition. No row = the defaults of {@link JoinRules}. */
@Getter
@Setter
@Entity
@Table(name = "JOIN_COMPETITIONS", uniqueConstraints =
        {@UniqueConstraint(name = "UniqueJoinSeason", columnNames = {"SEASON_YEAR"})})
public class JoinCompetition extends BaseEntity<JoinCompetition, Long> {

    @Column(name = "SEASON_YEAR")
    @NotNull
    private Integer seasonYear;

    /** The last day of the competition. */
    @Column(name = "END_DATE")
    @NotNull
    private LocalDate endDate;
}

package com.ktk.dukappservice.data.join;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Repository
public interface JoinCompetitionRepository extends JpaRepository<JoinCompetition, Long> {

    /** A user's goal of the season with what decides whether and where they compete. */
    record GoalRow(Long userId, LocalDate birthDate, Long churchId, Long spouseId, Integer goal) {
    }

    record CreditRow(Long userId, Long credit) {
    }

    Optional<JoinCompetition> findBySeasonYear(Integer seasonYear);

    @Query("SELECT new com.ktk.dukappservice.data.join.JoinCompetitionRepository$GoalRow(u.id, u.birthDate, c.id, u.spouseId, g.goal) " +
            " FROM Goal g JOIN g.user u LEFT JOIN u.church c WHERE g.season.seasonYear = ?1")
    List<GoalRow> findGoals(Integer seasonYear);

    @Query("SELECT g.user.id FROM Goal g WHERE g.season.seasonYear = ?1")
    Set<Long> findUserIdsWithGoal(Integer seasonYear);

    @Query("SELECT p.user.id FROM PaceUserRound p WHERE p.round.id = ?1 AND p.localOnTrack = true")
    Set<Long> findLocalOnTrackUserIds(Long roundId);

    /**
     * Every user's MyShare credit of the season booked in rounds up to the one starting then, including what was
     * carried over from last season (a CARRY_OVER item in the first round).
     */
    @Query("SELECT new com.ktk.dukappservice.data.join.JoinCompetitionRepository$CreditRow(ti.user.id, SUM(ti.credit)) " +
            " FROM TransactionItem ti WHERE ti.round.season.seasonYear = ?1 AND ti.account = com.ktk.dukappservice.enums.Account.MYSHARE " +
            " AND ti.round.startDateTime <= ?2 GROUP BY ti.user.id")
    List<CreditRow> sumCreditUpTo(Integer seasonYear, LocalDateTime roundStart);
}

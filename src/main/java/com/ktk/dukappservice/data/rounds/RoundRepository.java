package com.ktk.dukappservice.data.rounds;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface RoundRepository extends JpaRepository<Round, Long> {

    @Query("SELECT s FROM Round s WHERE s.startDateTime <= ?1 AND s.endDateTime >= ?1 ")
    Optional<Round> findRoundByDate(LocalDateTime date);

    /** Other rounds that overlap the period (start and end inclusive); pass -1 as {@code exceptId} for a new round. */
    @Query("SELECT COUNT(r) FROM Round r WHERE r.id <> ?3 AND r.startDateTime <= ?2 AND r.endDateTime >= ?1")
    long countOverlapping(LocalDateTime start, LocalDateTime end, Long exceptId);

    @Query("SELECT COUNT(r) FROM Round r WHERE r.id <> ?3 AND r.season.id = ?1 AND r.roundNumber = ?2")
    long countWithNumber(Long seasonId, Integer roundNumber, Long exceptId);

    /** A season's rounds in order, without those set inactive. */
    @Query("SELECT r FROM Round r WHERE r.season.seasonYear = ?1 AND (r.activeRound IS NULL OR r.activeRound = true) ORDER BY r.roundNumber, r.id")
    List<Round> findActiveOfSeason(Integer seasonYear, Pageable pageable);

    @Query("SELECT r FROM Round r order by r.id desc limit 1")
    Round getLastRound();

    /** The count query must count ({@code COUNT}), it is only run when there are more rounds than fit on a page. */
    @Query(value = "SELECT r FROM Round r join fetch r.season where " +
            " (r.activeRound = ?2 OR ?2 IS NULL) " +
            " AND (r.season.seasonYear = ?1 OR ?1 IS NULL) ",
            countQuery = "SELECT COUNT(r) FROM Round r where " +
                    " (r.activeRound = ?2 OR ?2 IS NULL) " +
                    " AND (r.season.seasonYear = ?1 OR ?1 IS NULL) ")
    Page<Round> fetchByQuery(Integer year, Boolean isActive, Pageable pageable);

}

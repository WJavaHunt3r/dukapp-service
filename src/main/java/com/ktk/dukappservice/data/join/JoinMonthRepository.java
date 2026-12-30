package com.ktk.dukappservice.data.join;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface JoinMonthRepository extends JpaRepository<JoinMonth, Long> {

    List<JoinMonth> findBySeasonYear(Integer seasonYear);

    /** Locked, so an admin's change and the automatic storing can't overwrite each other. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT m FROM JoinMonth m WHERE m.seasonYear = ?1 AND m.monthNumber = ?2")
    Optional<JoinMonth> findForUpdate(Integer seasonYear, Integer monthNumber);
}

package com.ktk.dukappservice.data.transactionitems;

import com.ktk.dukappservice.data.paceteam.PaceTeam;
import com.ktk.dukappservice.data.rounds.Round;
import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.enums.Account;
import com.ktk.dukappservice.enums.TransactionType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;

@Repository
public interface TransactionItemRepository extends JpaRepository<TransactionItem, Long> {

    @Query("SELECT SUM(ti.points) FROM TransactionItem ti where ti.round = ?2 and ti.user = ?1 ")
    Double sumPointsByUserAndRound(User user, Round round);

    @Query("SELECT SUM(ti.points) FROM TransactionItem ti where ti.round.season.seasonYear = ?2 and ti.user = ?1 ")
    Double sumPointsByUserAndSeasonYear(User user,Integer seasonYear);

    /** Without the carry-over from last season, which is not credit of the round it is booked in. */
    @Query("SELECT SUM(ti.credit) FROM TransactionItem ti where ti.round = ?2 and ti.user = ?1 and ti.transactionType <> 'CARRY_OVER' ")
    Integer sumCreditsByUserAndRound(User user, Round r);

    /** Without the carry-over from last season, which {@code UserStatusService} works out itself. */
    @Query("SELECT SUM(ti.credit) FROM TransactionItem ti where ti.round.season.seasonYear = ?2 and ti.user = ?1 and ti.account = ?3 and ti.transactionType <> 'CARRY_OVER' ")
    Integer sumCreditByUserAndSeasonYear(User user, Integer seasonYear, Account account);

    @Query("SELECT ti FROM TransactionItem ti JOIN FETCH ti.round r WHERE ti.user = ?1 AND r.season.seasonYear = ?2 AND ti.transactionType = ?3 ORDER BY ti.id")
    List<TransactionItem> findByUserAndSeasonYearAndType(User user, Integer seasonYear, TransactionType type);

    Integer countByTransactionId(Long id);

    @Query("SELECT ti FROM TransactionItem ti join fetch ti.user join fetch ti.round where ( ti.transactionType = ?1 or ?1 is null) " +
            " and (ti.transactionDate > ?2 and ti.transactionDate < ?3 or ?2 is null or ?3 is null) " +
            " and (ti.transactionId = ?4 or ?4 is null) " +
            " and (ti.round.id = ?5 or ?5 is null) " +
            " and (ti.user.id = ?6 or ?6 is null) " +
            " and (ti.round.season.seasonYear = ?7 or ?7 is null) ")
    Page<TransactionItem> fetchByQuery(TransactionType transactionType, LocalDate startDate, LocalDate endDate, Long transactionId, Long roundId, Long userId, Integer seasonYear, Pageable pageable);

    @Query("SELECT SUM(ti.hours) FROM TransactionItem ti where ti.round = ?2 and ti.user.paceTeam = ?1")
    Double sumHoursByTeamAndRound(PaceTeam team, Round round);

    @Query("SELECT SUM(ti.credit) FROM TransactionItem ti where ti.round = ?2 and ti.user.paceTeam = ?1 and ti.transactionType = 'CREDIT' ")
    Integer sumCreditsByTeamAndRound(PaceTeam team, Round round);
}

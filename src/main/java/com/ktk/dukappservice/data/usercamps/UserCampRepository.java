package com.ktk.dukappservice.data.usercamps;

import com.ktk.dukappservice.data.camps.Camp;
import com.ktk.dukappservice.data.seasons.Season;
import com.ktk.dukappservice.data.users.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface UserCampRepository extends JpaRepository<UserCamp, Long> {

    List<UserCamp> findAllByUser(User user);

    @Query("SELECT uc From UserCamp uc JOIN FETCH uc.camp c JOIN FETCH uc.user u WHERE (  u = ?1 or ?1 is NULL )" +
            " AND ( c = ?2 or ?2 IS NULL )" +
            " AND ( c.season = ?3 or ?3 IS NULL ) " +
            " AND ( uc.participates = ?4 or ?4 IS NULL )")
    List<UserCamp> fetchByQuery(User user, Camp camp, Season season, Boolean participates);

    /** A user's registrations for the camps of these seasons. */
    @Query("SELECT uc FROM UserCamp uc JOIN FETCH uc.camp c JOIN FETCH c.season s WHERE uc.user.id = ?1 AND s.seasonYear IN ?2")
    List<UserCamp> findByUserIdAndSeasonYears(Long userId, Collection<Integer> seasonYears);

    /** What the user still owes from the season before ({@code ShortfallService}). */
    @Query("SELECT uc FROM UserCamp uc JOIN FETCH uc.camp c WHERE uc.user.id = ?1 AND c.season.seasonYear = ?2 AND c.leftover = true")
    Optional<UserCamp> findLeftover(Long userId, Integer seasonYear);

    boolean existsByCamp(Camp camp);

    boolean existsByUserAndCamp(User user, Camp camp);

    /** The registrations already made for these camps, as {@code [userId, campId]} pairs. */
    @Query("SELECT uc.user.id, uc.camp.id FROM UserCamp uc WHERE uc.camp.id IN ?1")
    List<Object[]> findUserAndCampIds(Collection<Long> campIds);

    /**
     * Per user, the sum of the prices of the camps they take part in, in a season: {@code [userId, sum, count]}. The
     * sum contains what they still owe from the season before, the count is of real camps only.
     */
    @Query("SELECT uc.user.id, SUM(uc.price), SUM(CASE WHEN uc.camp.leftover = true THEN 0 ELSE 1 END) FROM UserCamp uc WHERE uc.camp.season.seasonYear = ?1 " +
            " AND uc.participates = true GROUP BY uc.user.id")
    List<Object[]> sumPricesPerUser(Integer seasonYear);

}

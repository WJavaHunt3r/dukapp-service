package com.ktk.dukappservice.data.camps;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface CampRepository extends JpaRepository<Camp, Long> {

    /** Without the "Hátralék" camps. The count query must count ({@code COUNT}); it is only run when there are more camps than fit on a page. */
    @Query(value = "SELECT r FROM Camp r join fetch r.season where " +
            " (r.season.seasonYear = ?1 OR ?1 IS NULL) AND r.leftover = false ",
            countQuery = "SELECT COUNT(r) FROM Camp r where " +
                    " (r.season.seasonYear = ?1 OR ?1 IS NULL) AND r.leftover = false ")
    Page<Camp> fetchByQuery(Integer season, Pageable pageable);

    Optional<Camp> findByCampName(String name);

    Optional<Camp> findFirstByLeftoverTrueAndSeasonSeasonYearOrderById(Integer seasonYear);

    /** A season's camps in date order (with their season). */
    @Query("SELECT c FROM Camp c JOIN FETCH c.season s WHERE s.seasonYear = ?1 ORDER BY c.campDate, c.id")
    List<Camp> findBySeasonYear(Integer seasonYear);
}

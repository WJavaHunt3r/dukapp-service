package com.ktk.dukappservice.data.readingplan;

import com.ktk.dukappservice.enums.Permission;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ReadingPlanReadingRepository extends JpaRepository<ReadingPlanReading, Long> {

    boolean existsByPlanIdAndUserIdAndItemNumber(Long planId, Long userId, int itemNumber);

    long deleteByPlanIdAndUserIdAndItemNumber(Long planId, Long userId, int itemNumber);

    @Query("SELECT r.itemNumber FROM ReadingPlanReading r WHERE r.plan.id = ?1 AND r.user.id = ?2 ORDER BY r.itemNumber")
    List<Integer> findItemNumbers(Long planId, Long userId);

    /** Rows of {userId, firstname, lastname, count}: how many items each person has read in the plan. */
    @Query("SELECT u.id, u.firstname, u.lastname, COUNT(r) FROM ReadingPlanReading r JOIN r.user u WHERE r.plan.id = ?1 " +
            "GROUP BY u.id, u.firstname, u.lastname")
    List<Object[]> countPerUser(Long planId);

    long countByPlanId(Long planId);

    @Query("SELECT COUNT(DISTINCT r.user.id) FROM ReadingPlanReading r WHERE r.plan.id = ?1")
    long countParticipants(Long planId);

    /** Ids of the users who hold {@code permission} through one of their roles (members: {@code MEMBER_AREA}). */
    @Query("SELECT DISTINCT u.id FROM User u JOIN u.roles r JOIN r.permissions p WHERE p = ?1")
    List<Long> userIdsWithPermission(Permission permission);
}

package com.ktk.dukappservice.data.readingplan;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ReadingPlanArticleReadRepository extends JpaRepository<ReadingPlanArticleRead, Long> {

    boolean existsByArticleIdAndUserId(Long articleId, Long userId);

    @Modifying
    long deleteByArticleIdAndUserId(Long articleId, Long userId);

    @Modifying
    @Query("DELETE FROM ReadingPlanArticleRead r WHERE r.article.id = ?1")
    int deleteAllOfArticle(Long articleId);

    /** Ids of the articles of the plan the user has read. */
    @Query("SELECT r.article.id FROM ReadingPlanArticleRead r WHERE r.article.plan.id = ?1 AND r.user.id = ?2")
    List<Long> findReadArticleIds(Long planId, Long userId);

    /** Rows of {userId, firstname, lastname, points}: the points of the articles each person has read in the plan. */
    @Query("SELECT u.id, u.firstname, u.lastname, SUM(a.points) FROM ReadingPlanArticleRead r JOIN r.user u JOIN r.article a " +
            "WHERE a.plan.id = ?1 GROUP BY u.id, u.firstname, u.lastname")
    List<Object[]> pointsPerUser(Long planId);
}

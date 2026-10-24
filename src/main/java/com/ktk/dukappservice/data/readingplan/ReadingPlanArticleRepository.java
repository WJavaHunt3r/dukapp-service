package com.ktk.dukappservice.data.readingplan;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ReadingPlanArticleRepository extends JpaRepository<ReadingPlanArticle, Long> {

    /** Newest first. */
    List<ReadingPlanArticle> findByPlanIdOrderByIdDesc(Long planId);

    List<ReadingPlanArticle> findByPlanIdAndPublishedTrueOrderByIdDesc(Long planId);

    Optional<ReadingPlanArticle> findByIdAndPlanId(Long id, Long planId);
}

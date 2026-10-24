package com.ktk.dukappservice.data.readingplan;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ReadingPlanArticleTextRepository extends JpaRepository<ReadingPlanArticleText, Long> {

    Optional<ReadingPlanArticleText> findByArticleIdAndLanguageCode(Long articleId, String languageCode);

    List<ReadingPlanArticleText> findByArticleIdOrderByLanguageCode(Long articleId);

    /** The translations into one language of all articles of a plan (one query for a whole list). */
    List<ReadingPlanArticleText> findByArticlePlanIdAndLanguageCode(Long planId, String languageCode);

    @Modifying
    @Query("DELETE FROM ReadingPlanArticleText t WHERE t.article.id = ?1")
    int deleteAllOfArticle(Long articleId);
}

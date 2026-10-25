package com.ktk.dukappservice.data.readingplan;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ReadingPlanPublicNoteRepository extends JpaRepository<ReadingPlanPublicNote, Long> {

    /** The notes of an item a user sees: not hidden, plus their own; managers ({@code all}) see the hidden ones too. */
    @Query("SELECT n FROM ReadingPlanPublicNote n WHERE n.plan.id = ?1 AND n.itemNumber = ?2 " +
            "AND (?4 = true OR n.hidden = false OR n.user.id = ?3) ORDER BY n.verseStart, n.createdDateTime")
    List<ReadingPlanPublicNote> findForItem(Long planId, int item, Long userId, boolean all);

    /** Rows of {item, count}: the visible notes per item. */
    @Query("SELECT n.itemNumber, COUNT(n) FROM ReadingPlanPublicNote n WHERE n.plan.id = ?1 AND n.hidden = false GROUP BY n.itemNumber")
    List<Object[]> countPerItem(Long planId);

    long countByPlanIdAndUserId(Long planId, Long userId);
}

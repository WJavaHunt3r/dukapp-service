package com.ktk.dukappservice.data.readingplan;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

@Repository
public interface ReadingPlanPublicNoteReportRepository extends JpaRepository<ReadingPlanPublicNoteReport, Long> {

    boolean existsByNoteIdAndUserId(Long noteId, Long userId);

    /** The ids of the notes (among {@code noteIds}) the user has reported. */
    @Query("SELECT r.note.id FROM ReadingPlanPublicNoteReport r WHERE r.user.id = ?1 AND r.note.id IN ?2")
    List<Long> findReportedNoteIds(Long userId, Collection<Long> noteIds);

    /** All reports of a plan's notes, newest first: for the managers' list. */
    @Query("SELECT r FROM ReadingPlanPublicNoteReport r JOIN FETCH r.note n WHERE n.plan.id = ?1 ORDER BY r.createdDateTime DESC")
    List<ReadingPlanPublicNoteReport> findByPlan(Long planId);

    /** Rows of {noteId, count}. */
    @Query("SELECT r.note.id, COUNT(r) FROM ReadingPlanPublicNoteReport r WHERE r.note.id IN ?1 GROUP BY r.note.id")
    List<Object[]> countPerNote(Collection<Long> noteIds);

    @Modifying
    @Query("DELETE FROM ReadingPlanPublicNoteReport r WHERE r.note.id = ?1")
    int deleteByNote(Long noteId);
}

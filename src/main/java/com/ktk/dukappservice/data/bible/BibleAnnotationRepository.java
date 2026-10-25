package com.ktk.dukappservice.data.bible;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public interface BibleAnnotationRepository extends JpaRepository<BibleAnnotation, Long> {

    Optional<BibleAnnotation> findByUserIdAndUuid(Long userId, String uuid);

    List<BibleAnnotation> findByUserIdAndDeletedFalse(Long userId);

    /** Everything changed (or deleted) at or after {@code since}. */
    List<BibleAnnotation> findByUserIdAndUpdatedDateTimeGreaterThanEqual(Long userId, Instant since);

    long countByUserIdAndDeletedFalse(Long userId);

    @Modifying
    @Query("DELETE FROM BibleAnnotation a WHERE a.deleted = true AND a.updatedDateTime < ?1")
    int purgeDeleted(Instant before);
}

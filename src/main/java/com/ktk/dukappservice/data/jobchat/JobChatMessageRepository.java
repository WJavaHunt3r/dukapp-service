package com.ktk.dukappservice.data.jobchat;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface JobChatMessageRepository extends JpaRepository<JobChatMessage, Long> {

    /** The newest messages, newest first. */
    List<JobChatMessage> findTop50ByJobIdOrderByIdDesc(Long jobId);

    /** Older messages than {@code id}, newest first. */
    List<JobChatMessage> findTop50ByJobIdAndIdLessThanOrderByIdDesc(Long jobId, Long id);

    /** Messages newer than {@code id}, oldest first. */
    List<JobChatMessage> findTop200ByJobIdAndIdGreaterThanOrderByIdAsc(Long jobId, Long id);

    /** Whether the message belongs to the job, without loading it (and its job and users). */
    boolean existsByIdAndJobId(Long id, Long jobId);

    /** The image file of a message of the job, without loading the message; empty for a text message or another job. */
    @Query("SELECT new com.ktk.dukappservice.data.jobchat.JobChatMessageRepository$ImageRef(m.imageFile, m.imageContentType) " +
            "FROM JobChatMessage m WHERE m.id = ?1 AND m.job.id = ?2 AND m.imageFile IS NOT NULL")
    Optional<ImageRef> findImage(Long id, Long jobId);

    record ImageRef(String file, String contentType) {
    }

    @Query("SELECT COUNT(m) FROM JobChatMessage m WHERE m.job.id = ?1")
    long countByJob(Long jobId);

    /** Messages whose reactions changed at or after {@code since}, oldest first. */
    List<JobChatMessage> findTop200ByJobIdAndReactionsChangedDateTimeGreaterThanEqualOrderByIdAsc(Long jobId, LocalDateTime since);

    /** A bulk update, so a reaction doesn't put the message into the audit log. */
    @Modifying
    @Query("UPDATE JobChatMessage m SET m.reactionsChangedDateTime = :time WHERE m.id = :id")
    int markReactionsChanged(@Param("id") Long id, @Param("time") LocalDateTime time);
}

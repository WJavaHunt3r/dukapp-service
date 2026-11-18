package com.ktk.dukappservice.data.jobchat;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface JobChatReactionRepository extends JpaRepository<JobChatReaction, Long> {

    Optional<JobChatReaction> findByMessageIdAndUserId(Long messageId, Long userId);

    /** Everyone's reaction to a message, oldest first, with the user (for the "who reacted" list). */
    @Query("SELECT r FROM JobChatReaction r JOIN FETCH r.user WHERE r.message.id = ?1 ORDER BY r.createDateTime ASC, r.id ASC")
    List<JobChatReaction> findWithUsersByMessageId(Long messageId);

    List<JobChatReaction> findByUserIdAndMessageIdIn(Long userId, Collection<Long> messageIds);

    /** Rows of message id, {@link JobChatReaction.Type}, count. */
    @Query("SELECT r.message.id, r.type, COUNT(r) FROM JobChatReaction r WHERE r.message.id IN :messageIds GROUP BY r.message.id, r.type")
    List<Object[]> countByMessages(@Param("messageIds") Collection<Long> messageIds);
}

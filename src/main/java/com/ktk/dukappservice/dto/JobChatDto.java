package com.ktk.dukappservice.dto;

import java.time.LocalDateTime;
import java.util.List;

/**
 * The chat of a job: messages (oldest first), whether the current user muted it, and whether it is read only.
 * {@code reactionChanges}: the current reactions of the messages changed since the request's {@code reactionsSince}
 * (empty without it); {@code reactionsNext} is what to send as {@code reactionsSince} on the next poll.
 */
public record JobChatDto(List<JobChatMessageDto> messages, boolean muted, boolean archived, boolean canPost,
                         List<JobChatReactionsDto> reactionChanges, LocalDateTime reactionsNext) {
}

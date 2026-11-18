package com.ktk.dukappservice.dto;

import com.ktk.dukappservice.data.jobchat.JobChatReaction;

/** The reactions of one message: likes, dislikes and the current user's own reaction (null = none). */
public record JobChatReactionsDto(Long messageId, long likes, long dislikes, JobChatReaction.Type myReaction) {
}

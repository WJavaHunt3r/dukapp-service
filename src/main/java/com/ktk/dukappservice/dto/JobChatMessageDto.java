package com.ktk.dukappservice.dto;

import com.ktk.dukappservice.data.jobchat.JobChatReaction;

import java.time.LocalDateTime;

/**
 * A chat message with its likes and dislikes and the current user's own reaction (null = none). An image message has
 * {@code image} (load it from {@code .../chat/messages/{id}/image}) and its {@code caption} (possibly empty); its
 * {@code text} is then the caption or, without one, "📷 Kép", so app versions that know no images show something.
 */
public record JobChatMessageDto(Long id, Long userId, String userName, String text, LocalDateTime createDateTime,
                                long likes, long dislikes, JobChatReaction.Type myReaction, Image image, String caption) {

    public static final String IMAGE_PLACEHOLDER = "📷 Kép";

    public record Image(int width, int height) {
    }
}

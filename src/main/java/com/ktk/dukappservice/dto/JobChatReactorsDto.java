package com.ktk.dukappservice.dto;

import java.time.LocalDateTime;
import java.util.List;

/** Who reacted to a message: the likes and the dislikes, each oldest first. */
public record JobChatReactorsDto(Long messageId, List<Person> likes, List<Person> dislikes) {

    public record Person(Long userId, String name, LocalDateTime createDateTime) {
    }
}

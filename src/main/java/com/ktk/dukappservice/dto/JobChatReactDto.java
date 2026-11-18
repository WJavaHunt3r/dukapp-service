package com.ktk.dukappservice.dto;

import com.ktk.dukappservice.data.jobchat.JobChatReaction;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

/** Body of {@code PUT /api/job/{jobId}/chat/messages/{messageId}/reaction}. */
@Getter
@Setter
public class JobChatReactDto {
    @NotNull
    private JobChatReaction.Type type;
}

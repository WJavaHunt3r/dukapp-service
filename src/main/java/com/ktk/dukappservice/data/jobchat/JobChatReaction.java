package com.ktk.dukappservice.data.jobchat;

import com.ktk.dukappservice.data.BaseEntity;
import com.ktk.dukappservice.data.users.User;
import jakarta.persistence.*;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.time.LocalDateTime;

/**
 * A user's like or dislike of a chat message; at most one per user and message. Not audit logged. The foreign key to
 * the message deletes the reactions with the message in the database.
 */
@Getter
@Setter
@Entity
@Table(name = "JOB_CHAT_REACTIONS",
        uniqueConstraints = {@UniqueConstraint(name = "UniqueChatReaction", columnNames = {"MESSAGE", "USERS"})},
        indexes = {@Index(name = "idx_job_chat_reaction_message", columnList = "MESSAGE")})
public class JobChatReaction extends BaseEntity<JobChatReaction, Long> {

    public enum Type {LIKE, DISLIKE}

    @NotNull
    @JoinColumn(name = "MESSAGE")
    @ManyToOne
    @OnDelete(action = OnDeleteAction.CASCADE)
    private JobChatMessage message;

    @NotNull
    @JoinColumn(name = "USERS")
    @ManyToOne
    private User user;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "REACTION_TYPE", length = 10)
    private Type type;

    @Column(name = "CREATE_DATE_TIME")
    private LocalDateTime createDateTime;
}

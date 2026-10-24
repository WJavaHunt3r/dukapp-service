package com.ktk.dukappservice.data.readingplan;

import com.ktk.dukappservice.data.BaseEntity;
import com.ktk.dukappservice.data.users.User;
import jakarta.persistence.*;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/** A user has read an article and got its points. Deleted again when they take the mark back. Not audit logged. */
@Getter
@Setter
@Entity
@Table(name = "READING_PLAN_ARTICLE_READS", uniqueConstraints = {@UniqueConstraint(name = "UniqueArticleRead", columnNames = {"ARTICLE", "USERS"})})
public class ReadingPlanArticleRead extends BaseEntity<ReadingPlanArticleRead, Long> {

    @NotNull
    @JoinColumn(name = "ARTICLE")
    @ManyToOne
    private ReadingPlanArticle article;

    @NotNull
    @JoinColumn(name = "USERS")
    @ManyToOne
    private User user;

    @Column(name = "READ_DATE_TIME")
    private LocalDateTime readDateTime;
}

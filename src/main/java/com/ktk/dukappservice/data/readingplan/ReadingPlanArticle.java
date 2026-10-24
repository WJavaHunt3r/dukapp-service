package com.ktk.dukappservice.data.readingplan;

import com.ktk.dukappservice.data.BaseEntity;
import jakarta.persistence.*;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * An article to read for extra points in a reading plan. The text is a Quill delta (JSON), as written in the app's
 * rich text editor, and is shown read-only in the app. Readers tick "I have read it" and get {@code points}.
 */
@Getter
@Setter
@Entity
@Table(name = "READING_PLAN_ARTICLES")
public class ReadingPlanArticle extends BaseEntity<ReadingPlanArticle, Long> {

    @NotNull
    @JoinColumn(name = "PLAN")
    @ManyToOne
    private ReadingPlan plan;

    @NotBlank
    @Size(max = 200)
    @Column(name = "TITLE", length = 200)
    private String title;

    /** Quill delta JSON: a list of {"insert": ...} operations. */
    @Column(name = "BODY", columnDefinition = "text")
    private String body;

    @Min(1)
    @Max(100)
    @Column(name = "POINTS")
    private int points = 1;

    /** Drafts are only visible to the people who manage the plan. */
    @Column(name = "PUBLISHED", columnDefinition = "boolean default false")
    private boolean published;

    @Column(name = "CREATED_DATE_TIME")
    private LocalDateTime createdDateTime;
}

package com.ktk.dukappservice.data.readingplan;

import com.ktk.dukappservice.data.BaseEntity;
import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

/**
 * The title and description of a plan in one language. The plan itself holds the default language (Hungarian); the app
 * asks for its own language and falls back to the default when there is no row for it.
 */
@Getter
@Setter
@Entity
@Table(name = "READING_PLAN_TEXTS", uniqueConstraints = {@UniqueConstraint(name = "UniquePlanText", columnNames = {"PLAN", "LANGUAGE_CODE"})})
public class ReadingPlanText extends BaseEntity<ReadingPlanText, Long> {

    @NotNull
    @JoinColumn(name = "PLAN")
    @ManyToOne
    private ReadingPlan plan;

    /** Two-letter language code in lower case, e.g. "en". */
    @NotBlank
    @Size(max = 10)
    @Column(name = "LANGUAGE_CODE", length = 10)
    private String languageCode;

    @NotBlank
    @Size(max = 100)
    @Column(name = "TITLE", length = 100)
    private String title;

    @Size(max = 1000)
    @Column(name = "DESCRIPTION", length = 1000)
    private String description;
}

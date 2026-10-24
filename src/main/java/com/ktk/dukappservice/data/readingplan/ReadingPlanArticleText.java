package com.ktk.dukappservice.data.readingplan;

import com.ktk.dukappservice.data.BaseEntity;
import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

/**
 * The title and text of an article in one more language. The article itself holds the default language (Hungarian);
 * readers get the translation of their language when there is one, else the default text. Points and publishing are
 * the article's, shared by all languages.
 */
@Getter
@Setter
@Entity
@Table(name = "READING_PLAN_ARTICLE_TEXTS", uniqueConstraints = {@UniqueConstraint(name = "UniqueArticleText", columnNames = {"ARTICLE", "LANGUAGE_CODE"})})
public class ReadingPlanArticleText extends BaseEntity<ReadingPlanArticleText, Long> {

    @NotNull
    @JoinColumn(name = "ARTICLE")
    @ManyToOne
    private ReadingPlanArticle article;

    /** Two-letter language code in lower case, e.g. "en". */
    @NotBlank
    @Size(max = 10)
    @Column(name = "LANGUAGE_CODE", length = 10)
    private String languageCode;

    @NotBlank
    @Size(max = 200)
    @Column(name = "TITLE", length = 200)
    private String title;

    /** Quill delta JSON, like the article's own body. */
    @Column(name = "BODY", columnDefinition = "text")
    private String body;
}

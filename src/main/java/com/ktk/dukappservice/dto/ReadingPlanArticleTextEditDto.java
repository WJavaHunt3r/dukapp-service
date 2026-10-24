package com.ktk.dukappservice.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** The title and text of one translation of an article. */
@Getter
@Setter
@NoArgsConstructor
public class ReadingPlanArticleTextEditDto {
    @NotBlank
    @Size(max = 200)
    private String title;

    /** Quill delta JSON (a list of operations with "insert"). */
    private String body;
}

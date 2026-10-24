package com.ktk.dukappservice.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** What the admin page sends to create or change an article. */
@Getter
@Setter
@NoArgsConstructor
public class ReadingPlanArticleEditDto {
    @NotBlank
    @Size(max = 200)
    private String title;

    /** Quill delta JSON (a list of operations with "insert"). */
    private String body;

    @Min(1)
    @Max(100)
    private int points = 1;

    private boolean published;
}

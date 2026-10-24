package com.ktk.dukappservice.dto;

import java.time.LocalDateTime;
import java.util.List;

/**
 * An article of a reading plan. {@code body} (Quill delta JSON) is only set when one article is read, not in lists.
 * {@code language} is the language the title and body are in (the default one when there is no translation into the
 * language the reader asked for); {@code languages} (set for managers) lists the translations that exist.
 */
public record ReadingPlanArticleDto(Long id, String title, int points, boolean read, boolean published,
                                    LocalDateTime createdDateTime, String body, String language, List<String> languages) {
}

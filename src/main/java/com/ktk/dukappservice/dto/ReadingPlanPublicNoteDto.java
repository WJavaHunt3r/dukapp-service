package com.ktk.dukappservice.dto;

import java.time.Instant;

/**
 * A public note on verses of a plan's item, as readers see it. {@code author} is the author's full name. {@code mine}:
 * the reader wrote it (may edit and delete); {@code reportedByMe}: the reader has reported it. {@code hidden} and
 * {@code reportCount} are filled for managers (and {@code hidden} for the author of a hidden note), else false / null.
 */
public record ReadingPlanPublicNoteDto(Long id, int item, int verseStart, int verseEnd, String translation, String numbering,
                                       String text, String author, boolean mine, boolean reportedByMe, boolean hidden,
                                       Long reportCount, Instant createdAt, Instant updatedAt) {
}

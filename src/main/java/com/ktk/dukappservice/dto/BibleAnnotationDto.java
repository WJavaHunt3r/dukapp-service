package com.ktk.dukappservice.dto;

import java.time.Instant;

/**
 * A highlight, note or bookmark in the Bible reader, as the app sends and gets it. {@code id} is the app's UUID.
 * {@code type}: HIGHLIGHT (with {@code color}), NOTE (with {@code note}) or BOOKMARK. {@code numbering} is the
 * chapter's verse numbering label in {@code translation} where it was made. Server fields ({@code createdAt},
 * {@code updatedAt}, {@code deleted}) are ignored in requests; a deleted one comes without its note.
 */
public record BibleAnnotationDto(String id, String type, String translation, String numbering, String book,
                                 int chapter, int verseStart, int verseEnd, String color, String note,
                                 Instant createdAt, Instant updatedAt, boolean deleted) {
}

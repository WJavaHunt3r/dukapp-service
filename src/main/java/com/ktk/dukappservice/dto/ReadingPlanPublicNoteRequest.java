package com.ktk.dukappservice.dto;

/** A new public note ({@code item} = the psalm), or the new text of one ({@code text} only is used then). */
public record ReadingPlanPublicNoteRequest(Integer item, Integer verseStart, Integer verseEnd, String translation,
                                           String numbering, String text) {
}

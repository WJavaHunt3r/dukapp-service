package com.ktk.dukappservice.dto;

import java.time.Instant;
import java.util.List;

/** A reported public note for the managers, with its reports (reason and time, newest first; reporters stay anonymous). */
public record ReadingPlanReportedNoteDto(ReadingPlanPublicNoteDto note, List<Report> reports) {
    public record Report(String reason, Instant createdAt) {
    }
}

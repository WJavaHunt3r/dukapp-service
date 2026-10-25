package com.ktk.dukappservice.dto;

import java.time.Instant;
import java.util.List;

/**
 * The changes since the client's last sync. {@code next} is what to send as {@code since} next time (a little before
 * now, so a change saved while this answer was made is not missed; the client may get some changes twice).
 */
public record BibleAnnotationSyncDto(Instant next, List<BibleAnnotationDto> annotations) {
}

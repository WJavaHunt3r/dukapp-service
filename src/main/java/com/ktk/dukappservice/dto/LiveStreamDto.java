package com.ktk.dukappservice.dto;

/**
 * A stream that is on the air right now, as shown to viewers (no stream key). Both addresses are keyed by the live
 * input, not by one recording, so they keep working when the encoder drops and reconnects.
 */
public record LiveStreamDto(String uid, String title, String language, String hlsUrl, String iframeUrl) {
}

package com.ktk.dukappservice.dto;

/**
 * A Cloudflare live input: what is needed to broadcast to it (RTMPS address and secret stream key). {@code language}
 * is the language of the audio (e.g. "hu", "en"), empty when not set.
 */
public record StreamDto(String uid, String title, String rtmpsUrl, String streamKey, String created, String language) {
}

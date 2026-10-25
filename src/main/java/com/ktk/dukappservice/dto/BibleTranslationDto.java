package com.ktk.dukappservice.dto;

/**
 * A full-Bible translation the app can download. {@code version} changes whenever the text does (the app downloads
 * again when it differs from the copy it has); {@code size} is the download in bytes (gzipped). How the verses are
 * numbered is told per chapter in the text ({@code numbering}).
 */
public record BibleTranslationDto(String id, String shortName, String name, String language, Integer year,
                                  String license, String licenseNote, int verses,
                                  String version, long size) {
}

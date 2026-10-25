package com.ktk.dukappservice.service.bible;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ktk.dukappservice.dto.BibleTranslationDto;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.zip.GZIPInputStream;

/**
 * The full-Bible texts the app downloads: one gzipped JSON file per translation in {@code resources/bible/}, listed
 * in {@code translations.json}. Both are written by {@code scripts/bible/build_bible.py} (public-domain texts from
 * github.com/midvash/bible-data); to add a translation, add it there and rebuild. The files (about 1.4 MB each) are
 * read once at startup and kept in memory.
 */
@Service
public class BibleTextService {
    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    private static final String DIR = "bible/";

    /** One entry of translations.json. */
    record Entry(String id, String shortName, String name, String language, Integer year, String license,
                 String licenseNote, int verses, String version) {
    }

    record Manifest(String source, List<Entry> translations) {
    }

    /** A translation's list entry and its gzipped text. */
    public record Text(BibleTranslationDto translation, byte[] gzipped) {
        public byte[] uncompressed() {
            try (InputStream in = new GZIPInputStream(new ByteArrayInputStream(gzipped))) {
                return in.readAllBytes();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }

    private final Map<String, Text> texts = new LinkedHashMap<>();
    /** OSIS book code to its number of chapters (the same in every translation), from the KJV text. */
    private final Map<String, Integer> chapterCounts = new LinkedHashMap<>();

    public BibleTextService() {
        try (InputStream in = new ClassPathResource(DIR + "translations.json").getInputStream()) {
            for (Entry e : MAPPER.readValue(in, Manifest.class).translations()) {
                byte[] gzipped;
                try (InputStream file = new ClassPathResource(DIR + e.id() + ".json.gz").getInputStream()) {
                    gzipped = file.readAllBytes();
                }
                texts.put(e.id(), new Text(new BibleTranslationDto(e.id(), e.shortName(), e.name(), e.language(),
                        e.year(), e.license(), e.licenseNote(), e.verses(), e.version(),
                        gzipped.length), gzipped));
            }
            JsonNode kjv = MAPPER.readTree(text("kjv").orElseThrow().uncompressed());
            for (JsonNode book : kjv.get("books")) {
                chapterCounts.put(book.get("book").asText(), book.get("chapters").size());
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Bible texts missing from resources/bible (run scripts/bible/build_bible.py)", e);
        }
    }

    public List<BibleTranslationDto> translations() {
        return texts.values().stream().map(Text::translation).toList();
    }

    /** How many chapters the book (OSIS code) has; 0 for an unknown book. */
    public int chapterCount(String osis) {
        return chapterCounts.getOrDefault(osis, 0);
    }

    public Optional<Text> text(String id) {
        return Optional.ofNullable(texts.get(id));
    }
}

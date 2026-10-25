package com.ktk.dukappservice.service.bible;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ktk.dukappservice.dto.BibleTranslationDto;
import org.junit.jupiter.api.Test;

import java.security.MessageDigest;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;

/** Checks the files written by scripts/bible/build_bible.py, as the service reads them from the classpath. */
class BibleTextServiceTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private final BibleTextService service = new BibleTextService();

    @Test
    void listsTheSixTranslations() {
        assertThat(service.translations()).extracting(BibleTranslationDto::id)
                .containsExactly("kar", "web", "kjv", "luth1912", "elb1905", "nb1930");
        assertThat(service.translations()).allSatisfy(t -> assertThat(t.size()).isBetween(1_000_000L, 2_000_000L));
    }

    @Test
    void eachVersionMatchesItsText() throws Exception {
        for (BibleTranslationDto t : service.translations()) {
            byte[] raw = service.text(t.id()).orElseThrow().uncompressed();
            String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw));
            assertThat(hash).as(t.id()).startsWith(t.version());
        }
    }

    @Test
    void eachTextIsAWholeBibleThatAgreesWithTheList() throws Exception {
        for (BibleTranslationDto t : service.translations()) {
            JsonNode bible = MAPPER.readTree(service.text(t.id()).orElseThrow().uncompressed());
            assertThat(bible.get("id").asText()).isEqualTo(t.id());
            assertThat(bible.get("books")).hasSize(66);

            int verses = 0;
            for (JsonNode book : bible.get("books")) {
                for (JsonNode chapter : book.get("chapters")) {
                    verses += chapter.get("verses").size();
                }
            }
            assertThat(verses).as(t.id()).isEqualTo(t.verses());

            JsonNode john = bible.get("books").get(42);
            assertThat(john.get("book").asText()).isEqualTo("John");
            assertThat(john.get("name").asText()).isNotBlank();
            assertThat(john.get("abbreviation").asText()).isNotBlank();
            JsonNode john316 = john.get("chapters").get(2).get("verses").get(15);
            assertThat(john316.get("number").asInt()).isEqualTo(16);
            assertThat(john316.get("text").asText()).isNotBlank();
        }
    }

    @Test
    void numberingIsLabelledPerChapter() throws Exception {
        // Psalm 3 has a title: Károli and Norsk count it as verse 1, KJV puts it into verse 1
        assertThat(numbering("kar", 19, 3)).isEqualTo("heb");
        assertThat(numbering("nb1930", 19, 3)).isEqualTo("heb");
        assertThat(numbering("kjv", 19, 3)).isEqualTo("kjv");
        assertThat(numbering("luth1912", 19, 3)).isEqualTo("kjv");
        // Psalm 1 has none: numbered alike everywhere
        assertThat(numbering("kar", 19, 1)).isEqualTo("kjv");
        // Károli's own shifts, and a chapter with only a missing verse that is still numbered like KJV
        assertThat(numbering("kar", 18, 41)).isEqualTo("kar");
        assertThat(numbering("kar", 43, 21)).isEqualTo("kjv");
        assertThat(numbering("nb1930", 27, 10)).isEqualTo("nb1930");
        assertThat(numbering("web", 45, 14)).isEqualTo("web");
    }

    /** The numbering label of a chapter ("kjv" when the chapter has none). */
    private String numbering(String id, int bookId, int chapter) throws Exception {
        JsonNode bible = MAPPER.readTree(service.text(id).orElseThrow().uncompressed());
        JsonNode c = bible.get("books").get(bookId - 1).get("chapters").get(chapter - 1);
        return c.has("numbering") ? c.get("numbering").asText() : "kjv";
    }

    @Test
    void unknownTranslation() {
        assertThat(service.text("niv")).isEmpty();
    }
}

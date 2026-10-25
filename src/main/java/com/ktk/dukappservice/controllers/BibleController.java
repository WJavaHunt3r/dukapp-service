package com.ktk.dukappservice.controllers;

import com.ktk.dukappservice.dto.BibleTranslationDto;
import com.ktk.dukappservice.service.bible.BibleTextService;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Full-Bible texts for the app's Bible reader: the list of translations and one translation's whole text (the app
 * downloads it once and keeps it for offline reading). Any signed-in user.
 */
@RestController
@RequestMapping("/api/bible")
public class BibleController {
    private final BibleTextService bibleTextService;

    public BibleController(BibleTextService bibleTextService) {
        this.bibleTextService = bibleTextService;
    }

    @GetMapping("/translations")
    public ResponseEntity<List<BibleTranslationDto>> getTranslations() {
        return ResponseEntity.ok(bibleTextService.translations());
    }

    /**
     * The whole translation as JSON ({@code {id, name, language, books: [{book, bookId, name,
     * englishName, testament, chapters: [{chapter, numbering (only where it is not "kjv"), verses: [{number, text}]}]}]}}), sent
     * gzip-encoded (clients unpack it on their own) unless the client does not accept gzip. The ETag is the translation's version, so a
     * client asking with {@code If-None-Match} gets 304 while its copy is current.
     */
    @GetMapping("/translations/{id}")
    public ResponseEntity<?> getText(@PathVariable String id,
                                     @RequestHeader(value = HttpHeaders.ACCEPT_ENCODING, required = false) String acceptEncoding,
                                     @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch) {
        BibleTextService.Text text = bibleTextService.text(id).orElse(null);
        if (text == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).contentType(MediaType.TEXT_PLAIN).body("Unknown translation");
        }
        boolean gzip = acceptEncoding != null && acceptEncoding.toLowerCase().contains("gzip");
        // the two encodings are different bytes, so they get different ETags
        String etag = "\"" + text.translation().version() + (gzip ? "" : "-identity") + "\"";
        if (ifNoneMatch != null && (ifNoneMatch.contains(etag) || ifNoneMatch.trim().equals("*"))) {
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED).eTag(etag).build();
        }
        ResponseEntity.BodyBuilder response = ResponseEntity.ok()
                .eTag(etag)
                .cacheControl(CacheControl.noCache().cachePrivate())
                .header(HttpHeaders.VARY, HttpHeaders.ACCEPT_ENCODING);
        if (!gzip) {
            return response.contentType(MediaType.APPLICATION_JSON).body(text.uncompressed());
        }
        return response.contentType(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.CONTENT_ENCODING, "gzip")
                .body(text.gzipped());
    }
}

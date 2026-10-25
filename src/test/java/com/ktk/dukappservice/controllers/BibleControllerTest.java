package com.ktk.dukappservice.controllers;

import com.ktk.dukappservice.service.bible.BibleTextService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class BibleControllerTest {
    private static final BibleTextService SERVICE = new BibleTextService();
    private final BibleController controller = new BibleController(SERVICE);
    private final BibleTextService.Text kjv = SERVICE.text("kjv").orElseThrow();
    private final String etag = "\"" + kjv.translation().version() + "\"";

    @Test
    void sendsTheTextGzipEncoded() {
        ResponseEntity<?> response = controller.getText("kjv", "gzip, deflate", null);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getFirst(HttpHeaders.CONTENT_ENCODING)).isEqualTo("gzip");
        assertThat(response.getHeaders().getETag()).isEqualTo(etag);
        assertThat(response.getBody()).isEqualTo(kjv.gzipped());
    }

    @Test
    void unpacksForClientsWithoutGzip() {
        ResponseEntity<?> response = controller.getText("kjv", null, null);

        assertThat(response.getHeaders().getFirst(HttpHeaders.CONTENT_ENCODING)).isNull();
        assertThat(response.getHeaders().getETag()).isNotEqualTo(etag);
        assertThat(new String((byte[]) response.getBody(), StandardCharsets.UTF_8)).startsWith("{\"id\":\"kjv\"");
    }

    @Test
    void notModifiedWhileTheClientsCopyIsCurrent() {
        ResponseEntity<?> response = controller.getText("kjv", "gzip", etag);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_MODIFIED);
        assertThat(response.getBody()).isNull();
    }

    @Test
    void sendsAgainWhenTheTextChanged() {
        assertThat(controller.getText("kjv", "gzip", "\"0000000000000000\"").getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void unknownTranslationIs404() {
        assertThat(controller.getText("niv", "gzip", null).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }
}

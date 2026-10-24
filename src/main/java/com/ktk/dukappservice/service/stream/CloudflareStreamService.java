package com.ktk.dukappservice.service.stream;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ktk.dukappservice.dto.LiveStreamDto;
import com.ktk.dukappservice.dto.StreamDto;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Cloudflare Stream live inputs: the streams that are broadcast to and then shown on the WordPress site. Ports the
 * old Python tool (create with automatic recording, list with stream keys, delete). The API token stays on the
 * server; set {@code cloudflare.accountId} and {@code cloudflare.apiToken} (env {@code CLOUDFLARE_ACCOUNT_ID} and
 * {@code CLOUDFLARE_API_TOKEN}).
 */
@Service
public class CloudflareStreamService {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final RestClient client;
    private final String accountId;
    private final String apiToken;
    private final List<String> allowedOrigins;
    private final String playbackBase;
    private final RestClient playbackClient;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    /** Viewers poll the live list; Cloudflare is asked at most this often. */
    private static final long LIVE_CACHE_MILLIS = 5_000;
    private volatile List<LiveStreamDto> liveCache = List.of();
    private volatile long liveCachedAt;

    /** The constructor Spring uses. This Spring Boot version has no auto-configured RestClient.Builder bean, so it builds its own. */
    @Autowired
    public CloudflareStreamService(@Value("${cloudflare.accountId:}") String accountId,
                                   @Value("${cloudflare.apiToken:}") String apiToken,
                                   @Value("${cloudflare.allowedOrigins:ungarn.brunstad.org}") List<String> allowedOrigins,
                                   @Value("${cloudflare.baseUrl:https://api.cloudflare.com/client/v4}") String baseUrl,
                                   @Value("${cloudflare.customerCode:}") String customerCode) {
        this(RestClient.builder(), RestClient.builder(), accountId, apiToken, allowedOrigins, baseUrl, playbackBase(customerCode));
    }

    /** For tests, which bind a mock server to the builder. */
    CloudflareStreamService(RestClient.Builder builder, RestClient.Builder playbackBuilder, String accountId, String apiToken,
                            List<String> allowedOrigins, String baseUrl, String playbackBase) {
        // Whitespace, a newline or quotes around a value are easy to pick up from an env file and make Cloudflare answer 400
        this.accountId = clean(accountId);
        this.apiToken = clean(apiToken);
        this.allowedOrigins = allowedOrigins;
        this.playbackBase = playbackBase;
        this.playbackClient = playbackBuilder.build();
        this.client = builder.baseUrl(baseUrl)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + this.apiToken)
                .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .build();
    }

    /** "customer-abc123", "abc123" or the full host all name the same Cloudflare customer subdomain. */
    static String playbackBase(String customerCode) {
        String code = clean(customerCode).replaceFirst("^https?://", "").replaceFirst("\\.cloudflarestream\\.com.*$", "");
        if (code.isBlank()) {
            return "";
        }
        return "https://" + (code.startsWith("customer-") ? code : "customer-" + code) + ".cloudflarestream.com";
    }

    private String liveInputs() {
        return "/accounts/" + accountId + "/stream/live_inputs";
    }

    private void requireConfigured() {
        if (accountId.isBlank() || apiToken.isBlank()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Cloudflare credentials are not set on the server.");
        }
    }

    /** All live inputs with their stream keys. The list call has no keys, so every input is read once more (in parallel). */
    public List<StreamDto> list() {
        requireConfigured();
        JsonNode result = call(() -> client.get().uri(liveInputs()).retrieve().body(String.class)).path("result");
        // The list is an array; newer API versions wrap it in {"liveInputs": [...]}
        JsonNode inputs = result.isArray() ? result : result.path("liveInputs");
        List<CompletableFuture<StreamDto>> details = new ArrayList<>();
        for (JsonNode input : inputs) {
            String uid = input.path("uid").asText();
            details.add(CompletableFuture.supplyAsync(() -> details(uid), executor));
        }
        return details.stream().map(CompletableFuture::join).toList();
    }

    public StreamDto details(String uid) {
        requireConfigured();
        return toDto(call(() -> client.get().uri(liveInputs() + "/{uid}", uid).retrieve().body(String.class)).path("result"));
    }

    /** Creates a live input that records automatically and may only be shown on the allowed origins. */
    public StreamDto create(String title, String language) {
        requireConfigured();
        Map<String, Object> payload = Map.of(
                "meta", meta(title, language),
                "recording", Map.of(
                        "allowedOrigins", allowedOrigins,
                        "hideLiveViewerCount", false,
                        "mode", "automatic",
                        "requireSignedURLs", false));
        return toDto(call(() -> client.post().uri(liveInputs()).body(json(payload)).retrieve().body(String.class)).path("result"));
    }

    private static Map<String, String> meta(String title, String language) {
        Map<String, String> meta = new java.util.LinkedHashMap<>();
        meta.put("title", title);
        meta.put("name", title);
        if (language != null && !language.isBlank()) {
            meta.put("language", language.strip().toLowerCase());
        }
        return meta;
    }

    /** Changes the title and language, keeping the recording settings (Cloudflare's update replaces what is not sent). */
    public StreamDto update(String uid, String title, String language) {
        requireConfigured();
        JsonNode current = call(() -> client.get().uri(liveInputs() + "/{uid}", uid).retrieve().body(String.class)).path("result");
        Map<String, Object> payload = new java.util.LinkedHashMap<>();
        payload.put("meta", meta(title, language));
        if (current.has("recording")) {
            payload.put("recording", MAPPER.convertValue(current.get("recording"), Map.class));
        }
        liveCachedAt = 0;
        return toDto(call(() -> client.put().uri(liveInputs() + "/{uid}", uid).body(json(payload)).retrieve().body(String.class)).path("result"));
    }

    /**
     * The streams on the air right now, for viewers. Uses the live input's own address (not a recording's), which
     * stays the same when OBS loses its connection and starts a new one. Needs {@code cloudflare.customerCode}.
     */
    public List<LiveStreamDto> live() {
        requireConfigured();
        if (playbackBase.isBlank()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "cloudflare.customerCode is not set on the server.");
        }
        long now = System.currentTimeMillis();
        List<LiveStreamDto> cached = liveCache;
        if (now - liveCachedAt < LIVE_CACHE_MILLIS) {
            return cached;
        }
        JsonNode result = call(() -> client.get().uri(liveInputs()).retrieve().body(String.class)).path("result");
        JsonNode inputs = result.isArray() ? result : result.path("liveInputs");
        List<CompletableFuture<LiveStreamDto>> checks = new ArrayList<>();
        for (JsonNode input : inputs) {
            StreamDto stream = toDto(input);
            checks.add(CompletableFuture.supplyAsync(() -> isLive(stream.uid()) ? toLive(stream) : null, executor));
        }
        List<LiveStreamDto> fresh = checks.stream().map(CompletableFuture::join).filter(java.util.Objects::nonNull).toList();
        liveCache = fresh;
        liveCachedAt = now;
        return fresh;
    }

    private LiveStreamDto toLive(StreamDto stream) {
        return new LiveStreamDto(stream.uid(), stream.title(), stream.language(),
                playbackBase + "/" + stream.uid() + "/manifest/video.m3u8",
                playbackBase + "/" + stream.uid() + "/iframe");
    }

    /** Cloudflare's public status of a live input: {"live": true} while the encoder is sending. Any failure counts as off the air. */
    private boolean isLive(String uid) {
        try {
            String text = playbackClient.get().uri(playbackBase + "/{uid}/lifecycle", uid).retrieve().body(String.class);
            return text != null && MAPPER.readTree(text).path("live").asBoolean(false);
        } catch (Exception e) {
            return false;
        }
    }

    public void delete(String uid) {
        requireConfigured();
        call(() -> client.delete().uri(liveInputs() + "/{uid}", uid).retrieve().body(String.class));
    }

    static StreamDto toDto(JsonNode input) {
        JsonNode meta = input.path("meta");
        String title = meta.path("name").asText(meta.path("title").asText("Untitled"));
        return new StreamDto(input.path("uid").asText(), title.isBlank() ? "Untitled" : title,
                input.path("rtmps").path("url").asText(""), input.path("rtmps").path("streamKey").asText(""),
                input.path("created").asText(""), meta.path("language").asText(""));
    }

    /** Runs a Cloudflare call and turns its failures (HTTP errors or {"success": false}) into a 502 with Cloudflare's message. */
    private JsonNode call(java.util.function.Supplier<String> request) {
        try {
            String text = request.get();
            JsonNode body = text == null || text.isBlank() ? null : MAPPER.readTree(text);
            if (body != null && body.has("success") && !body.path("success").asBoolean(true)) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Cloudflare: " + errorMessage(body));
            }
            return body == null ? com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode() : body;
        } catch (JsonProcessingException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Cloudflare sent an answer that could not be read.");
        } catch (RestClientResponseException e) {
            // Cloudflare explains itself in the body ({"errors":[{"message": ...}]}); show that instead of just the status
            String reason = e.getStatusText();
            try {
                JsonNode body = MAPPER.readTree(e.getResponseBodyAsString());
                if (body.path("errors").isArray() && !body.path("errors").isEmpty()) {
                    reason = errorMessage(body);
                }
            } catch (Exception ignored) {
                // not JSON: keep the status text
            }
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Cloudflare: " + e.getStatusCode().value() + " " + reason);
        }
    }

    /** Trims whitespace and one pair of surrounding quotes. */
    static String clean(String value) {
        String v = value == null ? "" : value.strip();
        if (v.length() >= 2 && (v.startsWith("\"") && v.endsWith("\"") || v.startsWith("'") && v.endsWith("'"))) {
            v = v.substring(1, v.length() - 1).strip();
        }
        return v;
    }

    private static String json(Object payload) {
        try {
            return MAPPER.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String errorMessage(JsonNode body) {
        JsonNode errors = body.path("errors");
        if (errors.isArray() && !errors.isEmpty()) {
            return errors.get(0).path("message").asText("request failed");
        }
        return "request failed";
    }
}

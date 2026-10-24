package com.ktk.dukappservice.service.stream;

import com.ktk.dukappservice.dto.StreamDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class CloudflareStreamServiceTest {
    private static final String BASE = "https://cf.test/client/v4";
    private static final String UID = "0123456789abcdef0123456789abcdef";

    private static final String PLAY = "https://customer-abc.cloudflarestream.com";

    private MockRestServiceServer server;
    private MockRestServiceServer playback;
    private CloudflareStreamService service;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        RestClient.Builder playbackBuilder = RestClient.builder();
        playback = MockRestServiceServer.bindTo(playbackBuilder).ignoreExpectOrder(true).build();
        service = new CloudflareStreamService(builder, playbackBuilder, "acc1", "secret-token", List.of("ungarn.brunstad.org"), BASE, PLAY);
    }

    @Test
    void listReadsEveryInputAgainToGetItsStreamKey() {
        server.expect(requestTo(BASE + "/accounts/acc1/stream/live_inputs")).andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer secret-token"))
                .andRespond(withSuccess("{\"success\":true,\"result\":[{\"uid\":\"" + UID + "\"}]}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(BASE + "/accounts/acc1/stream/live_inputs/" + UID)).andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("{\"success\":true,\"result\":{\"uid\":\"" + UID + "\",\"meta\":{\"name\":\"Sunday\"},"
                        + "\"rtmps\":{\"url\":\"rtmps://live.cloudflare.com:443/live/\",\"streamKey\":\"abc123\"},\"created\":\"2026-10-10T08:00:00Z\"}}",
                        MediaType.APPLICATION_JSON));

        List<StreamDto> streams = service.list();

        assertThat(streams).singleElement().satisfies(s -> {
            assertThat(s.uid()).isEqualTo(UID);
            assertThat(s.title()).isEqualTo("Sunday");
            assertThat(s.streamKey()).isEqualTo("abc123");
            assertThat(s.rtmpsUrl()).isEqualTo("rtmps://live.cloudflare.com:443/live/");
        });
        server.verify();
    }

    @Test
    void listAlsoUnderstandsTheWrappedFormatAndUntitledInputs() {
        server.expect(requestTo(BASE + "/accounts/acc1/stream/live_inputs"))
                .andRespond(withSuccess("{\"success\":true,\"result\":{\"liveInputs\":[{\"uid\":\"" + UID + "\"}]}}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(BASE + "/accounts/acc1/stream/live_inputs/" + UID))
                .andRespond(withSuccess("{\"success\":true,\"result\":{\"uid\":\"" + UID + "\"}}", MediaType.APPLICATION_JSON));

        assertThat(service.list()).singleElement().satisfies(s -> {
            assertThat(s.title()).isEqualTo("Untitled");
            assertThat(s.streamKey()).isEmpty();
        });
    }

    @Test
    void createSendsTheSamePayloadAsThePythonTool() {
        server.expect(requestTo(BASE + "/accounts/acc1/stream/live_inputs")).andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.meta.title").value("Sunday"))
                .andExpect(jsonPath("$.meta.name").value("Sunday"))
                .andExpect(jsonPath("$.recording.allowedOrigins[0]").value("ungarn.brunstad.org"))
                .andExpect(jsonPath("$.recording.mode").value("automatic"))
                .andExpect(jsonPath("$.recording.hideLiveViewerCount").value(false))
                .andExpect(jsonPath("$.recording.requireSignedURLs").value(false))
                .andRespond(withSuccess("{\"success\":true,\"result\":{\"uid\":\"" + UID + "\",\"meta\":{\"name\":\"Sunday\"},"
                        + "\"rtmps\":{\"streamKey\":\"k\"}}}", MediaType.APPLICATION_JSON));

        assertThat(service.create("Sunday", "HU").uid()).isEqualTo(UID);
        server.verify();
    }

    @Test
    void deleteCallsTheLiveInput() {
        server.expect(requestTo(BASE + "/accounts/acc1/stream/live_inputs/" + UID)).andExpect(method(HttpMethod.DELETE))
                .andRespond(withSuccess("{\"success\":true,\"result\":null}", MediaType.APPLICATION_JSON));

        service.delete(UID);
        server.verify();
    }

    @Test
    void cloudflareErrorsBecomeABadGatewayWithItsMessage() {
        server.expect(requestTo(BASE + "/accounts/acc1/stream/live_inputs"))
                .andRespond(withSuccess("{\"success\":false,\"errors\":[{\"message\":\"Authentication error\"}]}", MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> service.list()).isInstanceOfSatisfying(ResponseStatusException.class, e -> {
            assertThat(e.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
            assertThat(e.getReason()).contains("Authentication error");
        });

        // an HTTP error carries Cloudflare's own explanation
        server.reset();
        server.expect(requestTo(BASE + "/accounts/acc1/stream/live_inputs")).andRespond(withStatus(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_JSON).body("{\"success\":false,\"errors\":[{\"code\":6111,\"message\":\"Invalid format for Authorization header\"}]}"));
        assertThatThrownBy(() -> service.list()).isInstanceOfSatisfying(ResponseStatusException.class,
                e -> assertThat(e.getReason()).isEqualTo("Cloudflare: 400 Invalid format for Authorization header"));

        server.reset();
        server.expect(requestTo(BASE + "/accounts/acc1/stream/live_inputs/" + UID)).andRespond(withStatus(HttpStatus.FORBIDDEN));
        assertThatThrownBy(() -> service.delete(UID)).isInstanceOfSatisfying(ResponseStatusException.class,
                e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY));
    }

    @Test
    void withoutCredentialsNothingIsCalled() {
        CloudflareStreamService unconfigured = new CloudflareStreamService(RestClient.builder(), RestClient.builder(), "", "", List.of(), BASE, "");

        assertThatThrownBy(unconfigured::list).isInstanceOfSatisfying(ResponseStatusException.class,
                e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
    }

    @Test
    void springCanCreateTheServiceWithoutAnyOtherBean() {
        // The app failed to start once because the service asked for a RestClient.Builder bean that doesn't exist here
        try (var context = new org.springframework.context.annotation.AnnotationConfigApplicationContext(CloudflareStreamService.class)) {
            assertThat(context.getBean(CloudflareStreamService.class)).isNotNull();
        }
    }

    @Test
    void credentialsAreTrimmedOfWhitespaceAndQuotes() {
        assertThat(CloudflareStreamService.clean("  abc\n")).isEqualTo("abc");
        assertThat(CloudflareStreamService.clean("\"abc\"")).isEqualTo("abc");
        assertThat(CloudflareStreamService.clean(" 'abc' ")).isEqualTo("abc");
        assertThat(CloudflareStreamService.clean(null)).isEmpty();
    }

    private static final String OTHER = "fedcba9876543210fedcba9876543210";

    @Test
    void liveListsOnlyStreamsOnTheAirWithAddressesKeyedByTheLiveInput() {
        server.expect(requestTo(BASE + "/accounts/acc1/stream/live_inputs"))
                .andRespond(withSuccess("{\"success\":true,\"result\":[{\"uid\":\"" + UID + "\",\"meta\":{\"name\":\"Sunday\",\"language\":\"hu\"}},"
                        + "{\"uid\":\"" + OTHER + "\",\"meta\":{\"name\":\"English\",\"language\":\"en\"}}]}", MediaType.APPLICATION_JSON));
        playback.expect(requestTo(PLAY + "/" + UID + "/lifecycle"))
                .andRespond(withSuccess("{\"isInput\":true,\"videoUID\":\"v1\",\"live\":true}", MediaType.APPLICATION_JSON));
        playback.expect(requestTo(PLAY + "/" + OTHER + "/lifecycle"))
                .andRespond(withSuccess("{\"isInput\":true,\"live\":false}", MediaType.APPLICATION_JSON));

        assertThat(service.live()).singleElement().satisfies(s -> {
            assertThat(s.uid()).isEqualTo(UID);
            assertThat(s.language()).isEqualTo("hu");
            assertThat(s.hlsUrl()).isEqualTo(PLAY + "/" + UID + "/manifest/video.m3u8");
            assertThat(s.iframeUrl()).isEqualTo(PLAY + "/" + UID + "/iframe");
        });
    }

    @Test
    void liveIsCachedAndAnUnreachableStatusCountsAsOffAir() {
        server.expect(requestTo(BASE + "/accounts/acc1/stream/live_inputs"))
                .andRespond(withSuccess("{\"success\":true,\"result\":[{\"uid\":\"" + UID + "\"}]}", MediaType.APPLICATION_JSON));
        playback.expect(requestTo(PLAY + "/" + UID + "/lifecycle")).andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThat(service.live()).isEmpty();
        assertThat(service.live()).isEmpty(); // second call must not hit Cloudflare again (the mock allows one call)
        server.verify();
    }

    @Test
    void updateKeepsTheRecordingSettings() {
        server.expect(requestTo(BASE + "/accounts/acc1/stream/live_inputs/" + UID)).andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("{\"success\":true,\"result\":{\"uid\":\"" + UID + "\",\"recording\":{\"mode\":\"automatic\"}}}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(BASE + "/accounts/acc1/stream/live_inputs/" + UID)).andExpect(method(HttpMethod.PUT))
                .andExpect(jsonPath("$.meta.language").value("en"))
                .andExpect(jsonPath("$.recording.mode").value("automatic"))
                .andRespond(withSuccess("{\"success\":true,\"result\":{\"uid\":\"" + UID + "\",\"meta\":{\"name\":\"X\",\"language\":\"en\"}}}", MediaType.APPLICATION_JSON));

        assertThat(service.update(UID, "X", "EN").language()).isEqualTo("en");
        server.verify();
    }

    @Test
    void customerCodeIsAcceptedInAnyForm() {
        assertThat(CloudflareStreamService.playbackBase("abc")).isEqualTo(PLAY);
        assertThat(CloudflareStreamService.playbackBase(" customer-abc ")).isEqualTo(PLAY);
        assertThat(CloudflareStreamService.playbackBase("https://customer-abc.cloudflarestream.com/")).isEqualTo(PLAY);
        assertThat(CloudflareStreamService.playbackBase("")).isEmpty();
    }
}

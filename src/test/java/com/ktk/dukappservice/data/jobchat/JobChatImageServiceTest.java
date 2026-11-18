package com.ktk.dukappservice.data.jobchat;

import com.ktk.dukappservice.data.jobs.Job;
import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.enums.JobStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.web.server.ResponseStatusException;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class JobChatImageServiceTest {

    @TempDir
    Path dir;

    private final JobChatService chatService = mock(JobChatService.class);
    private final JobChatMessageRepository messages = mock(JobChatMessageRepository.class);
    private final Map<Long, JobChatMessage> stored = new HashMap<>();
    private JobChatImageService service;
    private Job job;
    private User organiser, member, stranger;

    private static User user(long id) {
        User u = new User();
        u.setId(id);
        u.setFirstname("User");
        u.setLastname("" + id);
        return u;
    }

    private static byte[] image(String format, int width, int height) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), format, out);
        return out.toByteArray();
    }

    private static void assertStatus(Runnable call, int status) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(ResponseStatusException.class,
                e -> assertThat(e.getStatusCode().value()).isEqualTo(status));
    }

    @BeforeEach
    void setUp() {
        service = new JobChatImageService(chatService, messages, dir.toString());
        organiser = user(1);
        member = user(2);
        stranger = user(3);
        job = new Job();
        job.setId(7L);
        job.setStatus(JobStatus.OPEN);
        when(chatService.canManageMembers(organiser, job)).thenReturn(true);
        when(chatService.canAccess(any(), any())).thenAnswer(i -> i.getArgument(0) != stranger);
        when(messages.save(any())).thenAnswer(i -> {
            JobChatMessage m = i.getArgument(0);
            m.setId(100L + stored.size());
            stored.put(m.getId(), m);
            return m;
        });
        when(messages.findImage(anyLong(), anyLong())).thenAnswer(i -> Optional.ofNullable(stored.get(i.<Long>getArgument(0)))
                .filter(m -> m.getJob().getId().equals(i.getArgument(1)) && m.getImageFile() != null)
                .map(m -> new JobChatMessageRepository.ImageRef(m.getImageFile(), m.getImageContentType())));
    }

    @Test
    void anOrganiserSendsAnImageThatEveryoneInTheChatCanLoad() throws IOException {
        byte[] jpeg = image("jpg", 640, 480);

        JobChatMessage message = service.post(job, organiser, jpeg, "  Itt a térkép  ");

        assertThat(message.getText()).isEqualTo("Itt a térkép");
        assertThat(message.getImageContentType()).isEqualTo("image/jpeg");
        assertThat(message.getImageWidth()).isEqualTo(640);
        assertThat(message.getImageHeight()).isEqualTo(480);
        assertThat(Files.list(dir.resolve("7"))).hasSize(1); // one folder per job
        JobChatImageService.Image loaded = service.read(job, message.getId(), member);
        assertThat(loaded.bytes()).isEqualTo(jpeg);
        assertThat(loaded.contentType()).isEqualTo("image/jpeg");
        assertStatus(() -> service.read(job, message.getId(), stranger), 403);
    }

    @Test
    void aPngWithoutCaptionIsFine() throws IOException {
        JobChatMessage message = service.post(job, organiser, image("png", 20, 30), null);

        assertThat(message.getText()).isEmpty();
        assertThat(message.getImageContentType()).isEqualTo("image/png");
        assertThat(message.getImageFile()).endsWith(".png");
    }

    @Test
    void onlyOrganisersSendAndNotIntoAnArchivedChat() throws IOException {
        byte[] jpeg = image("jpg", 10, 10);
        assertStatus(() -> service.post(job, member, jpeg, null), 403);

        job.setStatus(JobStatus.COMPLETED);
        assertStatus(() -> service.post(job, organiser, jpeg, null), 409);
        assertThat(stored).isEmpty();
    }

    @Test
    void anythingButAJpegOrPngIsRefused() throws IOException {
        assertStatus(() -> service.post(job, organiser, "<script>alert(1)</script>".getBytes(), null), 400);
        assertStatus(() -> service.post(job, organiser, new byte[0], null), 400);
        byte[] gif = image("gif", 10, 10);
        byte[] png = image("png", 10, 10);
        assertStatus(() -> service.post(job, organiser, gif, null), 400);
        // looks like a JPEG at the start but isn't one
        assertStatus(() -> service.post(job, organiser, new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 1, 2, 3}, null), 400);
        assertStatus(() -> service.post(job, organiser, new byte[JobChatImageService.MAX_BYTES + 1], null), 413);
        assertStatus(() -> service.post(job, organiser, png, "x".repeat(JobChatService.MAX_LENGTH + 1)), 400);
        assertThat(stored).isEmpty();
    }

    @Test
    void aTextMessageOrAMissingFileHasNoImage() throws IOException {
        JobChatMessage text = new JobChatMessage();
        text.setId(5L);
        text.setJob(job);
        stored.put(5L, text);
        assertStatus(() -> service.read(job, 5L, member), 404);

        JobChatMessage message = service.post(job, organiser, image("jpg", 10, 10), null);
        try (var files = Files.list(dir.resolve("7"))) {
            for (Path f : files.toList()) {
                Files.delete(f);
            }
        }
        assertStatus(() -> service.read(job, message.getId(), member), 404);
    }

    @Test
    void anImageOfAnotherJobIsNotServedThroughThisOne() throws IOException {
        JobChatMessage message = service.post(job, organiser, image("jpg", 10, 10), null);
        Job other = new Job();
        other.setId(8L);
        other.setStatus(JobStatus.OPEN);
        assertStatus(() -> service.read(other, message.getId(), member), 404);
    }
}

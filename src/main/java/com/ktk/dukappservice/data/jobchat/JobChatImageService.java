package com.ktk.dukappservice.data.jobchat;

import com.ktk.dukappservice.data.jobs.Job;
import com.ktk.dukappservice.data.users.User;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.util.Iterator;
import java.util.UUID;

/**
 * Images in a job's chat. Only the people organising the job send them (the responsible user, the creator and
 * {@code JOB_MANAGE_ALL}, as {@link JobChatService#canManageMembers}); everyone taking part sees them. The files are kept
 * on the server's disk under {@code app.chatImages.dir} (default {@code uploads/job-chat}, one folder per job, a random
 * name per image) and are only served through the chat, to people who may read it: they never get a public address.
 * JPEG and PNG only, checked from the file's own bytes, at most {@link #MAX_BYTES} and {@link #MAX_SIDE} pixels a side.
 */
@Service
public class JobChatImageService {
    public static final int MAX_BYTES = 5 * 1024 * 1024;
    public static final int MAX_SIDE = 8000;

    private final JobChatService chatService;
    private final JobChatMessageRepository messages;
    private final Path root;

    public JobChatImageService(JobChatService chatService, JobChatMessageRepository messages,
                               @Value("${app.chatImages.dir:uploads/job-chat}") String dir) {
        this.chatService = chatService;
        this.messages = messages;
        this.root = Paths.get(dir).toAbsolutePath().normalize();
    }

    /** An image file as it is served. */
    public record Image(byte[] bytes, String contentType) {
    }

    record Checked(String contentType, String extension, int width, int height) {
    }

    /** Stores the image and posts it as a message with the optional caption. */
    @Transactional
    public JobChatMessage post(Job job, User sender, byte[] bytes, String caption) {
        if (!chatService.canManageMembers(sender, job)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the people organising the job can send images.");
        }
        if (JobChatService.isArchived(job)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The chat is archived, the job is closed.");
        }
        String text = caption == null ? "" : caption.trim();
        if (text.length() > JobChatService.MAX_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A caption has at most " + JobChatService.MAX_LENGTH + " characters.");
        }
        Checked image = check(bytes);
        String name = UUID.randomUUID() + "." + image.extension();
        Path file = fileOf(job.getId(), name);
        try {
            Files.createDirectories(file.getParent());
            Files.write(file, bytes, StandardOpenOption.CREATE_NEW);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not store the chat image", e);
        }
        JobChatMessage message = new JobChatMessage();
        message.setJob(job);
        message.setSender(sender);
        message.setText(text);
        message.setImageFile(name);
        message.setImageContentType(image.contentType());
        message.setImageWidth(image.width());
        message.setImageHeight(image.height());
        message.setCreateDateTime(LocalDateTime.now());
        try {
            return messages.save(message);
        } catch (RuntimeException e) {
            deleteQuietly(file);
            throw e;
        }
    }

    /** The image of a message, for someone taking part in the chat (also once it is archived). */
    public Image read(Job job, Long messageId, User user) {
        if (!chatService.canAccess(user, job)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only people taking part in the job can use its chat.");
        }
        JobChatMessageRepository.ImageRef ref = messages.findImage(messageId, job.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No image with message id: " + messageId));
        try {
            return new Image(Files.readAllBytes(fileOf(job.getId(), ref.file())), ref.contentType());
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "The image file is missing.");
        }
    }

    /** JPEG or PNG by its first bytes, its size from the header (the pixels are not decoded). 400 for anything else. */
    static Checked check(byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The image is empty.");
        }
        if (bytes.length > MAX_BYTES) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "An image may be at most 5 MB.");
        }
        String contentType;
        String extension;
        if (bytes.length > 3 && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8 && (bytes[2] & 0xFF) == 0xFF) {
            contentType = "image/jpeg";
            extension = "jpg";
        } else if (bytes.length > 8 && (bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P' && bytes[2] == 'N' && bytes[3] == 'G') {
            contentType = "image/png";
            extension = "png";
        } else {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only JPEG and PNG images can be sent.");
        }
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            Iterator<ImageReader> readers = in == null ? null : ImageIO.getImageReaders(in);
            if (readers == null || !readers.hasNext()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The image could not be read.");
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(in, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width < 1 || height < 1 || width > MAX_SIDE || height > MAX_SIDE) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "An image may be at most " + MAX_SIDE + " pixels a side.");
                }
                return new Checked(contentType, extension, width, height);
            } finally {
                reader.dispose();
            }
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The image could not be read.");
        }
    }

    private Path fileOf(Long jobId, String name) {
        Path file = root.resolve(String.valueOf(jobId)).resolve(name).normalize();
        if (!file.startsWith(root)) {
            throw new IllegalArgumentException("Bad image file name");
        }
        return file;
    }

    private static void deleteQuietly(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException ignored) {
            // the message wasn't saved; a stray file does no harm
        }
    }
}

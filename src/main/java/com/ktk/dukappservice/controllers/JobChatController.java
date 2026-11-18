package com.ktk.dukappservice.controllers;

import com.ktk.dukappservice.data.jobchat.JobChatImageService;
import com.ktk.dukappservice.data.jobchat.JobChatMessage;
import com.ktk.dukappservice.data.jobchat.JobChatReaction;
import com.ktk.dukappservice.data.jobchat.JobChatService;
import com.ktk.dukappservice.data.jobs.Job;
import com.ktk.dukappservice.data.jobs.JobService;
import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.data.users.UserService;
import com.ktk.dukappservice.dto.JobChatAddMemberDto;
import com.ktk.dukappservice.dto.JobChatDto;
import com.ktk.dukappservice.dto.JobChatMessageDto;
import com.ktk.dukappservice.dto.JobChatMuteDto;
import com.ktk.dukappservice.dto.JobChatPeopleDto;
import com.ktk.dukappservice.dto.JobChatReactDto;
import com.ktk.dukappservice.dto.JobChatReactionsDto;
import com.ktk.dukappservice.dto.JobChatReactorsDto;
import com.ktk.dukappservice.dto.JobChatSendDto;
import com.ktk.dukappservice.service.notifications.PushNotificationService;
import jakarta.validation.Valid;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * The chat room of a job; see {@link JobChatService} for who takes part. Clients poll with {@code after} and, to see
 * reactions changed on older messages, {@code reactionsSince} (the {@code reactionsNext} of the previous answer).
 */
@RestController
@RequestMapping("/api/job/{jobId}/chat")
public class JobChatController {

    private final JobChatService chatService;
    private final JobChatImageService imageService;
    private final JobService jobService;
    private final UserService userService;
    private final PushNotificationService pushNotificationService;

    public JobChatController(JobChatService chatService, JobChatImageService imageService, JobService jobService,
                             UserService userService, PushNotificationService pushNotificationService) {
        this.chatService = chatService;
        this.imageService = imageService;
        this.jobService = jobService;
        this.userService = userService;
        this.pushNotificationService = pushNotificationService;
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<String> handleStatus(ResponseStatusException e) {
        return ResponseEntity.status(e.getStatusCode()).body(e.getReason());
    }

    /**
     * No parameters: the newest 50 messages. {@code after}: only newer ones. {@code before}: the page of older ones.
     * {@code reactionsSince}: also the reactions of the messages changed since then ({@code reactionChanges}).
     */
    @GetMapping
    public ResponseEntity<?> getChat(@PathVariable Long jobId,
                                     @RequestParam(value = "after", required = false) Long after,
                                     @RequestParam(value = "before", required = false) Long before,
                                     @RequestParam(value = "reactionsSince", required = false)
                                     @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime reactionsSince,
                                     @AuthenticationPrincipal UserDetails userDetails) {
        User user = userService.getCurrentUser(userDetails);
        Job job = findJob(jobId);
        requireAccess(user, job);
        LocalDateTime reactionsNext = chatService.reactionsNext();
        List<JobChatMessage> found = chatService.getMessages(job, after, before);
        List<JobChatMessage> changed = reactionsSince == null ? List.of() : chatService.reactionChanges(job, reactionsSince);
        Map<Long, JobChatService.Reactions> reactions = chatService.reactions(
                Stream.concat(found.stream(), changed.stream()).map(JobChatMessage::getId).distinct().toList(), user.getId());
        List<JobChatMessageDto> messages = found.stream().map(m -> toDto(m, reactions.get(m.getId()))).toList();
        List<JobChatReactionsDto> reactionChanges = changed.stream()
                .map(m -> toReactionsDto(m.getId(), reactions.getOrDefault(m.getId(), JobChatService.Reactions.NONE))).toList();
        boolean archived = JobChatService.isArchived(job);
        return ResponseEntity.ok(new JobChatDto(messages, chatService.isMuted(jobId, user.getId()), archived, !archived,
                reactionChanges, reactionsNext));
    }

    @PostMapping
    public ResponseEntity<?> send(@PathVariable Long jobId, @Valid @RequestBody JobChatSendDto body,
                                  @AuthenticationPrincipal UserDetails userDetails) {
        User user = userService.getCurrentUser(userDetails);
        Job job = findJob(jobId);
        JobChatMessage message = chatService.post(job, user, body.getText());
        pushNotificationService.chatMessage(jobId, user, message.getText());
        return ResponseEntity.ok(toDto(message, null));
    }

    /**
     * An image with an optional caption (multipart: {@code file}, {@code caption}); only the people organising the job
     * may send one. JPEG or PNG, at most 5 MB (and within {@code spring.servlet.multipart.max-file-size}).
     */
    @PostMapping(value = "/images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> sendImage(@PathVariable Long jobId, @RequestParam("file") MultipartFile file,
                                       @RequestParam(value = "caption", required = false) String caption,
                                       @AuthenticationPrincipal UserDetails userDetails) throws IOException {
        User user = userService.getCurrentUser(userDetails);
        Job job = findJob(jobId);
        if (file.getSize() > JobChatImageService.MAX_BYTES) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "An image may be at most 5 MB.");
        }
        JobChatMessage message = imageService.post(job, user, file.getBytes(), caption);
        pushNotificationService.chatMessage(jobId, user,
                message.getText().isEmpty() ? JobChatMessageDto.IMAGE_PLACEHOLDER : JobChatMessageDto.IMAGE_PLACEHOLDER + " " + message.getText());
        return ResponseEntity.ok(toDto(message, null));
    }

    /** The image of a message, for the people taking part in the chat; it never changes, so clients may keep it. */
    @GetMapping("/messages/{messageId}/image")
    public ResponseEntity<byte[]> getImage(@PathVariable Long jobId, @PathVariable Long messageId,
                                           @AuthenticationPrincipal UserDetails userDetails) {
        JobChatImageService.Image image = imageService.read(findJob(jobId), messageId, userService.getCurrentUser(userDetails));
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(image.contentType()))
                .cacheControl(CacheControl.maxAge(Duration.ofDays(30)).cachePrivate())
                .body(image.bytes());
    }

    /** Who liked and who disliked a message, each oldest first. */
    @GetMapping("/messages/{messageId}/reactions")
    public ResponseEntity<?> getReactors(@PathVariable Long jobId, @PathVariable Long messageId,
                                         @AuthenticationPrincipal UserDetails userDetails) {
        List<JobChatReaction> all = chatService.reactors(findJob(jobId), messageId, userService.getCurrentUser(userDetails));
        List<JobChatReactorsDto.Person> likes = all.stream().filter(r -> r.getType() == JobChatReaction.Type.LIKE).map(JobChatController::person).toList();
        List<JobChatReactorsDto.Person> dislikes = all.stream().filter(r -> r.getType() == JobChatReaction.Type.DISLIKE).map(JobChatController::person).toList();
        return ResponseEntity.ok(new JobChatReactorsDto(messageId, likes, dislikes));
    }

    private static JobChatReactorsDto.Person person(JobChatReaction r) {
        return new JobChatReactorsDto.Person(r.getUser().getId(), r.getUser().getFullName(), r.getCreateDateTime());
    }

    /** Likes or dislikes a message; a different reaction replaces the user's earlier one. Answers the message's reactions. */
    @PutMapping("/messages/{messageId}/reaction")
    public ResponseEntity<?> react(@PathVariable Long jobId, @PathVariable Long messageId, @Valid @RequestBody JobChatReactDto body,
                                   @AuthenticationPrincipal UserDetails userDetails) {
        return reactWith(jobId, messageId, body.getType(), userDetails);
    }

    /** Takes the user's reaction back (no change when there is none). Answers the message's reactions. */
    @DeleteMapping("/messages/{messageId}/reaction")
    public ResponseEntity<?> unreact(@PathVariable Long jobId, @PathVariable Long messageId,
                                     @AuthenticationPrincipal UserDetails userDetails) {
        return reactWith(jobId, messageId, null, userDetails);
    }

    private ResponseEntity<?> reactWith(Long jobId, Long messageId, JobChatReaction.Type type, UserDetails userDetails) {
        User user = userService.getCurrentUser(userDetails);
        try {
            JobChatService.Reactions reactions = chatService.react(findJob(jobId), messageId, user, type);
            return ResponseEntity.ok(toReactionsDto(messageId, reactions));
        } catch (DataIntegrityViolationException e) {
            // the same user reacting twice at once: the unique constraint keeps one
            return ResponseEntity.status(HttpStatus.CONFLICT).body("The reaction was changed at the same time, try again.");
        }
    }

    @PutMapping("/mute")
    public ResponseEntity<?> mute(@PathVariable Long jobId, @RequestBody JobChatMuteDto body,
                                  @AuthenticationPrincipal UserDetails userDetails) {
        User user = userService.getCurrentUser(userDetails);
        Job job = findJob(jobId);
        requireAccess(user, job);
        chatService.setMuted(job, user, body.isMuted());
        return ResponseEntity.ok(body.isMuted());
    }

    /** Everyone in the chat, with whether the current user may add and remove chat-only members. */
    @GetMapping("/members")
    public ResponseEntity<?> getMembers(@PathVariable Long jobId, @AuthenticationPrincipal UserDetails userDetails) {
        User user = userService.getCurrentUser(userDetails);
        Job job = findJob(jobId);
        requireAccess(user, job);
        List<JobChatPeopleDto.Person> people = chatService.participants(job).stream()
                .map(p -> new JobChatPeopleDto.Person(p.user().getId(), p.user().getFullName(), p.role(), p.removable()))
                .toList();
        return ResponseEntity.ok(new JobChatPeopleDto(people, chatService.canManageMembers(user, job) && !JobChatService.isArchived(job)));
    }

    @PostMapping("/members")
    public ResponseEntity<?> addMember(@PathVariable Long jobId, @Valid @RequestBody JobChatAddMemberDto body,
                                       @AuthenticationPrincipal UserDetails userDetails) {
        User actor = userService.getCurrentUser(userDetails);
        Job job = findJob(jobId);
        User target = userService.findById(body.getUserId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "No user with id: " + body.getUserId()));
        chatService.addMember(job, target, actor);
        pushNotificationService.addedToChat(jobId, target.getId(), actor);
        return ResponseEntity.ok("Added");
    }

    @DeleteMapping("/members/{userId}")
    public ResponseEntity<?> removeMember(@PathVariable Long jobId, @PathVariable Long userId,
                                          @AuthenticationPrincipal UserDetails userDetails) {
        User actor = userService.getCurrentUser(userDetails);
        chatService.removeMember(findJob(jobId), userId, actor);
        return ResponseEntity.ok("Removed");
    }

    private void requireAccess(User user, Job job) {
        if (!chatService.canAccess(user, job)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only people taking part in the job can use its chat.");
        }
    }

    private Job findJob(Long id) {
        return jobService.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No job with id: " + id));
    }

    static JobChatMessageDto toDto(JobChatMessage m, JobChatService.Reactions reactions) {
        JobChatService.Reactions r = reactions == null ? JobChatService.Reactions.NONE : reactions;
        boolean image = m.getImageFile() != null;
        String text = image && m.getText().isEmpty() ? JobChatMessageDto.IMAGE_PLACEHOLDER : m.getText();
        return new JobChatMessageDto(m.getId(), m.getSender().getId(), m.getSender().getFullName(), text, m.getCreateDateTime(),
                r.likes(), r.dislikes(), r.mine(),
                image ? new JobChatMessageDto.Image(m.getImageWidth(), m.getImageHeight()) : null,
                image ? m.getText() : null);
    }

    private static JobChatReactionsDto toReactionsDto(Long messageId, JobChatService.Reactions r) {
        return new JobChatReactionsDto(messageId, r.likes(), r.dislikes(), r.mine());
    }
}

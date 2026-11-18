package com.ktk.dukappservice.data.jobchat;

import com.ktk.dukappservice.data.jobregistrations.JobRegistration;
import com.ktk.dukappservice.data.jobs.Job;
import com.ktk.dukappservice.data.jobs.JobService;
import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.enums.JobRegistrationStatus;
import com.ktk.dukappservice.enums.JobStatus;
import com.ktk.dukappservice.enums.Permission;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;

/**
 * The chat room of a job. Taking part: the registered users (not the waitlist), the responsible user and the creator.
 * People with {@link Permission#JOB_MANAGE_ALL} can read and write too. The chat is archived (read only) as soon as the
 * job is completed (hours submitted) or cancelled.
 */
@Service
public class JobChatService {
    public static final int MAX_LENGTH = 2000;
    /** {@code reactionsNext} is this much before now, so a reaction saved while a poll is answered is not missed. */
    static final Duration REACTION_POLL_OVERLAP = Duration.ofMinutes(1);

    private final JobChatMessageRepository messages;
    private final JobChatMuteRepository mutes;
    private final JobChatMemberRepository members;
    private final JobChatReactionRepository reactions;
    private final JobService jobService;

    public JobChatService(JobChatMessageRepository messages, JobChatMuteRepository mutes, JobChatMemberRepository members,
                          JobChatReactionRepository reactions, JobService jobService) {
        this.messages = messages;
        this.mutes = mutes;
        this.members = members;
        this.reactions = reactions;
        this.jobService = jobService;
    }

    public static boolean isArchived(Job job) {
        return job.getStatus() != JobStatus.OPEN;
    }

    /** Ids of everyone who takes part in the chat of the job. */
    public Set<Long> participantIds(Job job) {
        Set<Long> ids = new LinkedHashSet<>();
        for (JobRegistration registration : jobService.findActiveRegistrations(job.getId())) {
            if (registration.getStatus() == JobRegistrationStatus.REGISTERED) {
                ids.add(registration.getUser().getId());
            }
        }
        ids.add(job.getResponsible().getId());
        ids.add(job.getCreateUser().getId());
        members.findByJobId(job.getId()).forEach(m -> ids.add(m.getUser().getId()));
        return ids;
    }

    /** Who may add and remove chat-only members: the people who organise the job. */
    public boolean canManageMembers(User user, Job job) {
        return user.hasPermission(Permission.JOB_MANAGE_ALL)
                || job.getResponsible().getId().equals(user.getId())
                || job.getCreateUser().getId().equals(user.getId());
    }

    /** Everyone in the chat with the reason they are in it; organisers first, then registered users, then members. */
    public List<Person> participants(Job job) {
        Map<Long, Person> result = new LinkedHashMap<>();
        result.put(job.getResponsible().getId(), new Person(job.getResponsible(), "RESPONSIBLE", false));
        result.putIfAbsent(job.getCreateUser().getId(), new Person(job.getCreateUser(), "CREATOR", false));
        for (JobRegistration registration : jobService.findActiveRegistrations(job.getId())) {
            if (registration.getStatus() == JobRegistrationStatus.REGISTERED) {
                result.putIfAbsent(registration.getUser().getId(), new Person(registration.getUser(), "REGISTERED", false));
            }
        }
        for (JobChatMember member : members.findByJobId(job.getId())) {
            result.putIfAbsent(member.getUser().getId(), new Person(member.getUser(), "MEMBER", true));
        }
        return new ArrayList<>(result.values());
    }

    public record Person(User user, String role, boolean removable) {
    }

    /** Adds someone who isn't in the chat yet. Only organisers may, and only while the chat isn't archived. */
    @Transactional
    public JobChatMember addMember(Job job, User target, User actor) {
        if (!canManageMembers(actor, job)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the people organising the job can add people to its chat.");
        }
        if (isArchived(job)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The chat is archived, the job is closed.");
        }
        if (participantIds(job).contains(target.getId())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, target.getFullName() + " is already in the chat.");
        }
        JobChatMember member = new JobChatMember();
        member.setJob(job);
        member.setUser(target);
        member.setAddedBy(actor);
        member.setAddedDateTime(LocalDateTime.now());
        return members.save(member);
    }

    /** Removes someone who was added to the chat only; registered people leave by cancelling their registration. */
    @Transactional
    public void removeMember(Job job, Long userId, User actor) {
        if (!canManageMembers(actor, job)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the people organising the job can remove people from its chat.");
        }
        JobChatMember member = members.findByJobIdAndUserId(job.getId(), userId).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.CONFLICT, "Only people who were added to the chat can be removed from it."));
        members.delete(member);
    }

    public boolean canAccess(User user, Job job) {
        return user.hasPermission(Permission.JOB_MANAGE_ALL) || participantIds(job).contains(user.getId());
    }

    /** Newest messages in date order; {@code after} = only newer than that id, {@code before} = the page of older ones. */
    public List<JobChatMessage> getMessages(Job job, Long after, Long before) {
        List<JobChatMessage> result;
        if (after != null) {
            return messages.findTop200ByJobIdAndIdGreaterThanOrderByIdAsc(job.getId(), after);
        }
        result = before != null
                ? new ArrayList<>(messages.findTop50ByJobIdAndIdLessThanOrderByIdDesc(job.getId(), before))
                : new ArrayList<>(messages.findTop50ByJobIdOrderByIdDesc(job.getId()));
        Collections.reverse(result);
        return result;
    }

    @Transactional
    public JobChatMessage post(Job job, User sender, String text) {
        if (!canAccess(sender, job)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only people taking part in the job can use its chat.");
        }
        if (isArchived(job)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The chat is archived, the job is closed.");
        }
        String trimmed = text == null ? "" : text.trim();
        if (trimmed.isEmpty() || trimmed.length() > MAX_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A message needs 1 to " + MAX_LENGTH + " characters.");
        }
        JobChatMessage message = new JobChatMessage();
        message.setJob(job);
        message.setSender(sender);
        message.setText(trimmed);
        message.setCreateDateTime(LocalDateTime.now());
        return messages.save(message);
    }

    /** Likes and dislikes of a message, and the reaction of the user asking (null = none). */
    public record Reactions(long likes, long dislikes, JobChatReaction.Type mine) {
        public static final Reactions NONE = new Reactions(0, 0, null);
    }

    /** The reactions of the messages for {@code userId}, by message id; messages without any are left out. */
    public Map<Long, Reactions> reactions(Collection<Long> messageIds, Long userId) {
        if (messageIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, long[]> counts = new HashMap<>();
        for (Object[] row : reactions.countByMessages(messageIds)) {
            long[] c = counts.computeIfAbsent((Long) row[0], id -> new long[2]);
            c[row[1] == JobChatReaction.Type.LIKE ? 0 : 1] = ((Number) row[2]).longValue();
        }
        Map<Long, JobChatReaction.Type> mine = new HashMap<>();
        reactions.findByUserIdAndMessageIdIn(userId, messageIds).forEach(r -> mine.put(r.getMessage().getId(), r.getType()));
        Map<Long, Reactions> result = new HashMap<>();
        counts.forEach((id, c) -> result.put(id, new Reactions(c[0], c[1], mine.get(id))));
        return result;
    }

    /**
     * Sets the user's reaction to a message ({@code type} null takes it back); a different one replaces the old one.
     * Only people taking part in the chat may react, and not once it is archived. Answers the message's reactions.
     */
    @Transactional
    public Reactions react(Job job, Long messageId, User user, JobChatReaction.Type type) {
        if (!canAccess(user, job)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only people taking part in the job can use its chat.");
        }
        if (!messages.existsByIdAndJobId(messageId, job.getId())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No message with id: " + messageId);
        }
        JobChatMessage message = messages.getReferenceById(messageId);
        if (isArchived(job)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The chat is archived, the job is closed.");
        }
        Optional<JobChatReaction> existing = reactions.findByMessageIdAndUserId(messageId, user.getId());
        JobChatReaction.Type before = existing.map(JobChatReaction::getType).orElse(null);
        if (before != type) {
            if (type == null) {
                reactions.delete(existing.get());
            } else {
                JobChatReaction reaction = existing.orElseGet(JobChatReaction::new);
                reaction.setMessage(message);
                reaction.setUser(user);
                reaction.setType(type);
                reaction.setCreateDateTime(LocalDateTime.now());
                reactions.save(reaction);
            }
            reactions.flush();
            messages.markReactionsChanged(messageId, LocalDateTime.now());
        }
        return reactions(List.of(messageId), user.getId()).getOrDefault(messageId, Reactions.NONE);
    }

    /**
     * Who reacted to a message and how, oldest first. Everyone taking part in the chat may see it, also once it is
     * archived.
     */
    public List<JobChatReaction> reactors(Job job, Long messageId, User user) {
        if (!canAccess(user, job)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only people taking part in the job can use its chat.");
        }
        if (!messages.existsByIdAndJobId(messageId, job.getId())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No message with id: " + messageId);
        }
        return reactions.findWithUsersByMessageId(messageId);
    }

    /** The messages of the job whose reactions changed at or after {@code since} (at most 200). */
    public List<JobChatMessage> reactionChanges(Job job, LocalDateTime since) {
        return messages.findTop200ByJobIdAndReactionsChangedDateTimeGreaterThanEqualOrderByIdAsc(job.getId(), since);
    }

    /** What a client sends as {@code reactionsSince} on its next poll. */
    public LocalDateTime reactionsNext() {
        return LocalDateTime.now().minus(REACTION_POLL_OVERLAP);
    }

    public boolean isMuted(Long jobId, Long userId) {
        return mutes.findByJobIdAndUserId(jobId, userId).isPresent();
    }

    @Transactional
    public void setMuted(Job job, User user, boolean muted) {
        Optional<JobChatMute> existing = mutes.findByJobIdAndUserId(job.getId(), user.getId());
        if (muted && existing.isEmpty()) {
            JobChatMute mute = new JobChatMute();
            mute.setJob(job);
            mute.setUser(user);
            mutes.save(mute);
        } else if (!muted) {
            existing.ifPresent(mutes::delete);
        }
    }

    /** The users who should get a push for a new message: everyone taking part except the sender and who muted the chat. */
    public Set<Long> recipientIds(Job job, Long senderId) {
        Set<Long> ids = participantIds(job);
        ids.remove(senderId);
        if (ids.isEmpty()) {
            return ids;
        }
        mutes.findByJobIdAndUserIdIn(job.getId(), ids).forEach(m -> ids.remove(m.getUser().getId()));
        return ids;
    }
}

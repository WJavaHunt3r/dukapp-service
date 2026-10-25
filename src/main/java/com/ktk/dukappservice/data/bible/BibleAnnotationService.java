package com.ktk.dukappservice.data.bible;

import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.dto.BibleAnnotationDto;
import com.ktk.dukappservice.dto.BibleAnnotationSyncDto;
import com.ktk.dukappservice.service.bible.BibleTextService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Highlights, notes and bookmarks of the Bible reader, synced between a user's devices. The app saves by its own id
 * (create or update), deletes by it (a tombstone stays so other devices learn of it) and asks for the changes since
 * its last sync. Throws {@link ResponseStatusException} (400 invalid, 409 too many).
 */
@Service
public class BibleAnnotationService {
    private static final Logger LOG = LoggerFactory.getLogger(BibleAnnotationService.class);

    static final int MAX_PER_USER = 20_000;
    static final int MAX_NOTE_LENGTH = 5_000;
    /** No chapter has more verses (Psalm 119 has 176). */
    static final int MAX_VERSE = 200;
    static final Set<String> COLORS = Set.of("yellow", "green", "blue", "pink", "purple");
    /** {@code next} is this much before now, so a change saved while a sync answer is made is not missed. */
    static final Duration SYNC_OVERLAP = Duration.ofMinutes(1);
    /** Tombstones are kept this long; a device that has not synced for longer must sync everything (the app does after 60 days). */
    static final Duration KEEP_DELETED = Duration.ofDays(90);

    private static final Pattern UUID = Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
    private static final Pattern LABEL = Pattern.compile("[a-z0-9]{1,20}");

    private final BibleAnnotationRepository repository;
    private final BibleTextService bibleTextService;
    private final Clock clock;

    @Autowired
    public BibleAnnotationService(BibleAnnotationRepository repository, BibleTextService bibleTextService) {
        this(repository, bibleTextService, Clock.systemUTC());
    }

    BibleAnnotationService(BibleAnnotationRepository repository, BibleTextService bibleTextService, Clock clock) {
        this.repository = repository;
        this.bibleTextService = bibleTextService;
        this.clock = clock;
    }

    /** All of the user's annotations ({@code since} null), or everything changed since then, deletions included. */
    public BibleAnnotationSyncDto changes(User user, Instant since) {
        Instant next = clock.instant().minus(SYNC_OVERLAP);
        List<BibleAnnotation> rows = since == null
                ? repository.findByUserIdAndDeletedFalse(user.getId())
                : repository.findByUserIdAndUpdatedDateTimeGreaterThanEqual(user.getId(), since);
        return new BibleAnnotationSyncDto(next, rows.stream().map(BibleAnnotationService::toDto).toList());
    }

    /** Creates or updates the annotation with the app's id (a deleted one comes back). */
    @Transactional
    public BibleAnnotationDto save(User user, String id, BibleAnnotationDto request) {
        if (id == null || !UUID.matcher(id).matches()) {
            throw bad("Invalid id");
        }
        BibleAnnotation.Type type = parseType(request.type());
        validatePlace(request);
        String color = null;
        String note = null;
        switch (type) {
            case HIGHLIGHT -> {
                if (request.color() == null || !COLORS.contains(request.color())) {
                    throw bad("Invalid color");
                }
                color = request.color();
            }
            case NOTE -> {
                if (request.note() == null || request.note().isBlank()) {
                    throw bad("A note needs text");
                }
                if (request.note().length() > MAX_NOTE_LENGTH) {
                    throw bad("The note is too long (at most " + MAX_NOTE_LENGTH + " characters)");
                }
                note = request.note().strip();
            }
            case BOOKMARK -> {
            }
        }

        BibleAnnotation annotation = repository.findByUserIdAndUuid(user.getId(), id.toLowerCase()).orElse(null);
        Instant now = clock.instant();
        if (annotation == null || annotation.isDeleted()) {
            if (repository.countByUserIdAndDeletedFalse(user.getId()) >= MAX_PER_USER) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Too many highlights, notes and bookmarks");
            }
        }
        if (annotation == null) {
            annotation = new BibleAnnotation();
            annotation.setUuid(id.toLowerCase());
            annotation.setUser(user);
            annotation.setCreatedDateTime(now);
        }
        annotation.setType(type);
        annotation.setTranslation(request.translation());
        annotation.setNumbering(request.numbering());
        annotation.setBook(request.book());
        annotation.setChapter(request.chapter());
        annotation.setVerseStart(request.verseStart());
        annotation.setVerseEnd(request.verseEnd());
        annotation.setColor(color);
        annotation.setNote(note);
        annotation.setDeleted(false);
        annotation.setUpdatedDateTime(now);
        return toDto(repository.save(annotation));
    }

    /** Deletes the annotation (idempotent: an unknown or already deleted id is fine). Its note text goes at once. */
    @Transactional
    public void delete(User user, String id) {
        if (id == null || !UUID.matcher(id).matches()) {
            throw bad("Invalid id");
        }
        repository.findByUserIdAndUuid(user.getId(), id.toLowerCase())
                .filter(a -> !a.isDeleted())
                .ifPresent(a -> {
                    a.setDeleted(true);
                    a.setNote(null);
                    a.setUpdatedDateTime(clock.instant());
                    repository.save(a);
                });
    }

    /** Removes tombstones older than {@link #KEEP_DELETED}, daily at 03:30. */
    @Scheduled(cron = "0 30 3 * * *")
    @Transactional
    public void purgeDeleted() {
        int removed = repository.purgeDeleted(clock.instant().minus(KEEP_DELETED));
        if (removed > 0) {
            LOG.info("Purged {} deleted Bible annotations", removed);
        }
    }

    private void validatePlace(BibleAnnotationDto r) {
        if (r.book() == null || bibleTextService.chapterCount(r.book()) == 0) {
            throw bad("Unknown book");
        }
        if (r.chapter() < 1 || r.chapter() > bibleTextService.chapterCount(r.book())) {
            throw bad("Unknown chapter");
        }
        if (r.verseStart() < 1 || r.verseEnd() < r.verseStart() || r.verseEnd() > MAX_VERSE) {
            throw bad("Invalid verses");
        }
        if (r.translation() == null || !LABEL.matcher(r.translation()).matches()) {
            throw bad("Invalid translation");
        }
        if (r.numbering() == null || !LABEL.matcher(r.numbering()).matches()) {
            throw bad("Invalid numbering");
        }
    }

    private static BibleAnnotation.Type parseType(String type) {
        try {
            return BibleAnnotation.Type.valueOf(type);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw bad("Invalid type");
        }
    }

    private static ResponseStatusException bad(String reason) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason);
    }

    static BibleAnnotationDto toDto(BibleAnnotation a) {
        return new BibleAnnotationDto(a.getUuid(), a.getType().name(), a.getTranslation(), a.getNumbering(), a.getBook(),
                a.getChapter(), a.getVerseStart(), a.getVerseEnd(), a.getColor(), a.isDeleted() ? null : a.getNote(),
                a.getCreatedDateTime(), a.getUpdatedDateTime(), a.isDeleted());
    }
}

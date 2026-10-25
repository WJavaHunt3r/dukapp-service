package com.ktk.dukappservice.data.bible;

import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.dto.BibleAnnotationDto;
import com.ktk.dukappservice.dto.BibleAnnotationSyncDto;
import com.ktk.dukappservice.service.bible.BibleTextService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/** The rules of highlights, notes and bookmarks, with the repository kept in memory. */
class BibleAnnotationServiceTest {
    private static final BibleTextService TEXTS = new BibleTextService();
    private static final String ID = "3f2c8a1e-6b7d-4c2a-9e1f-0a1b2c3d4e5f";

    private final BibleAnnotationRepository repository = mock(BibleAnnotationRepository.class);
    private final List<BibleAnnotation> rows = new ArrayList<>();
    private Instant now = Instant.parse("2026-10-24T12:00:00Z");
    private BibleAnnotationService service;
    private final User user = user(1L);
    private final User other = user(2L);

    private static User user(long id) {
        User u = new User();
        u.setId(id);
        return u;
    }

    @BeforeEach
    void setUp() {
        Clock clock = new Clock() {
            @Override
            public ZoneOffset getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(java.time.ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return now;
            }
        };
        service = new BibleAnnotationService(repository, TEXTS, clock);
        when(repository.save(any())).thenAnswer(i -> {
            BibleAnnotation a = i.getArgument(0);
            if (!rows.contains(a)) {
                rows.add(a);
            }
            return a;
        });
        when(repository.findByUserIdAndUuid(anyLong(), anyString())).thenAnswer(i -> rows.stream()
                .filter(a -> a.getUser().getId().equals(i.getArgument(0)) && a.getUuid().equals(i.getArgument(1))).findFirst());
        when(repository.findByUserIdAndDeletedFalse(anyLong())).thenAnswer(i -> rows.stream()
                .filter(a -> a.getUser().getId().equals(i.getArgument(0)) && !a.isDeleted()).toList());
        when(repository.findByUserIdAndUpdatedDateTimeGreaterThanEqual(anyLong(), any())).thenAnswer(i -> rows.stream()
                .filter(a -> a.getUser().getId().equals(i.getArgument(0)) && !a.getUpdatedDateTime().isBefore(i.getArgument(1))).toList());
        when(repository.countByUserIdAndDeletedFalse(anyLong())).thenAnswer(i -> rows.stream()
                .filter(a -> a.getUser().getId().equals(i.getArgument(0)) && !a.isDeleted()).count());
    }

    private static BibleAnnotationDto request(String type, String color, String note) {
        return new BibleAnnotationDto(null, type, "kar", "kjv", "John", 3, 16, 16, color, note, null, null, false);
    }

    private static BibleAnnotationDto place(String book, int chapter, int start, int end) {
        return new BibleAnnotationDto(null, "BOOKMARK", "kar", "kjv", book, chapter, start, end, null, null, null, null, false);
    }

    private static void assertStatus(Runnable call, HttpStatus status) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(ResponseStatusException.class,
                e -> assertThat(e.getStatusCode()).isEqualTo(status));
    }

    @Test
    void savesAHighlightAndUpdatesItByTheSameId() {
        BibleAnnotationDto saved = service.save(user, ID, request("HIGHLIGHT", "yellow", null));
        assertThat(saved.id()).isEqualTo(ID);
        assertThat(saved.color()).isEqualTo("yellow");
        assertThat(saved.createdAt()).isEqualTo(now);

        now = now.plusSeconds(60);
        BibleAnnotationDto changed = service.save(user, ID, request("HIGHLIGHT", "green", null));
        assertThat(rows).hasSize(1);
        assertThat(changed.color()).isEqualTo("green");
        assertThat(changed.createdAt()).isBefore(changed.updatedAt());
    }

    @Test
    void ownFieldsOnlyPerType() {
        assertThat(service.save(user, ID, new BibleAnnotationDto(null, "NOTE", "kar", "kjv", "John", 3, 16, 18,
                "yellow", "  Isten szeretete  ", null, null, false)).color()).isNull();
        assertThat(rows.get(0).getNote()).isEqualTo("Isten szeretete");
        assertThat(rows.get(0).getVerseEnd()).isEqualTo(18);
    }

    @Test
    void refusesWhatCannotBe() {
        assertStatus(() -> service.save(user, "not-a-uuid", request("BOOKMARK", null, null)), HttpStatus.BAD_REQUEST);
        assertStatus(() -> service.save(user, ID, request("UNDERLINE", null, null)), HttpStatus.BAD_REQUEST);
        assertStatus(() -> service.save(user, ID, request("HIGHLIGHT", "black", null)), HttpStatus.BAD_REQUEST);
        assertStatus(() -> service.save(user, ID, request("NOTE", null, "   ")), HttpStatus.BAD_REQUEST);
        assertStatus(() -> service.save(user, ID, request("NOTE", null, "x".repeat(5_001))), HttpStatus.BAD_REQUEST);
        assertStatus(() -> service.save(user, ID, place("Tob", 1, 1, 1)), HttpStatus.BAD_REQUEST);
        assertStatus(() -> service.save(user, ID, place("John", 22, 1, 1)), HttpStatus.BAD_REQUEST);
        assertStatus(() -> service.save(user, ID, place("John", 3, 0, 1)), HttpStatus.BAD_REQUEST);
        assertStatus(() -> service.save(user, ID, place("John", 3, 5, 4)), HttpStatus.BAD_REQUEST);
        assertStatus(() -> service.save(user, ID, place("Ps", 119, 1, 201)), HttpStatus.BAD_REQUEST);
        assertStatus(() -> service.save(user, ID, new BibleAnnotationDto(null, "BOOKMARK", "kar", "Kjv!", "John", 3, 1, 1,
                null, null, null, null, false)), HttpStatus.BAD_REQUEST);
        assertThat(rows).isEmpty();
        // the last chapter of a book and the longest psalm are fine
        service.save(user, ID, place("Ps", 150, 1, 6));
        service.save(user, "aaaaaaaa-6b7d-4c2a-9e1f-0a1b2c3d4e5f", place("Ps", 119, 176, 176));
    }

    @Test
    void deletingLeavesATombstoneWithoutTheNoteAndSavingAgainBringsItBack() {
        service.save(user, ID, request("NOTE", null, "titkos"));
        now = now.plusSeconds(10);
        service.delete(user, ID);
        service.delete(user, ID); // again: fine
        service.delete(user, "aaaaaaaa-6b7d-4c2a-9e1f-0a1b2c3d4e5f"); // unknown: fine

        BibleAnnotation row = rows.get(0);
        assertThat(row.isDeleted()).isTrue();
        assertThat(row.getNote()).isNull();
        assertThat(row.getUpdatedDateTime()).isEqualTo(now);

        service.save(user, ID, request("NOTE", null, "újra"));
        assertThat(rows).hasSize(1);
        assertThat(row.isDeleted()).isFalse();
        assertThat(row.getNote()).isEqualTo("újra");
    }

    @Test
    void syncGivesAllOrTheChangesSinceIncludingDeletions() {
        service.save(user, ID, request("BOOKMARK", null, null));
        service.save(other, ID, request("BOOKMARK", null, null)); // the same id of another user is another row
        BibleAnnotationSyncDto all = service.changes(user, null);
        assertThat(all.annotations()).hasSize(1);
        assertThat(all.next()).isEqualTo(now.minus(BibleAnnotationService.SYNC_OVERLAP));

        now = now.plusSeconds(3600);
        service.delete(user, ID);
        BibleAnnotationSyncDto changes = service.changes(user, all.next());
        assertThat(changes.annotations()).singleElement().satisfies(a -> assertThat(a.deleted()).isTrue());
        // a full sync leaves deleted ones out
        assertThat(service.changes(user, null).annotations()).isEmpty();
        assertThat(service.changes(other, null).annotations()).hasSize(1);
    }

    @Test
    void aUserHasAtMostTwentyThousand() {
        when(repository.countByUserIdAndDeletedFalse(1L)).thenReturn((long) BibleAnnotationService.MAX_PER_USER);
        assertStatus(() -> service.save(user, ID, request("BOOKMARK", null, null)), HttpStatus.CONFLICT);
    }

    @Test
    void purgeRemovesTombstonesOlderThanNinetyDays() {
        service.purgeDeleted();
        verify(repository).purgeDeleted(now.minus(BibleAnnotationService.KEEP_DELETED));
    }
}

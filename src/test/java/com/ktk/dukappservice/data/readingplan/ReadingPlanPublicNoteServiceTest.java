package com.ktk.dukappservice.data.readingplan;

import com.ktk.dukappservice.data.roles.AppRole;
import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.enums.Permission;
import com.ktk.dukappservice.dto.ReadingPlanPublicNoteDto;
import com.ktk.dukappservice.dto.ReadingPlanPublicNoteRequest;
import com.ktk.dukappservice.dto.ReadingPlanReportedNoteDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** The rules of public notes, with the notes and reports kept in memory. */
class ReadingPlanPublicNoteServiceTest {
    private static final ZoneId ZONE = ZoneId.of("Europe/Budapest");

    private final ReadingPlanRepository plans = mock(ReadingPlanRepository.class);
    private final ReadingPlanPublicNoteRepository notes = mock(ReadingPlanPublicNoteRepository.class);
    private final ReadingPlanPublicNoteReportRepository reports = mock(ReadingPlanPublicNoteReportRepository.class);
    private final List<ReadingPlanPublicNote> noteRows = new ArrayList<>();
    private final List<ReadingPlanPublicNoteReport> reportRows = new ArrayList<>();
    private final AtomicLong ids = new AtomicLong();
    private ReadingPlan plan;
    private final User anna = member(1L, "Kovács", "Anna");
    private final User bela = member(2L, "Nagy", "Béla");
    private final User guest = user(3L);

    private static User user(long id) {
        User u = new User();
        u.setId(id);
        u.setFirstname("Vendég");
        u.setLastname("Egy");
        return u;
    }

    private static User member(long id, String lastname, String firstname) {
        User u = user(id);
        u.setLastname(lastname);
        u.setFirstname(firstname);
        u.setRoles(Set.of(AppRole.of(AppRole.MEMBER, null, Set.of(Permission.MEMBER_AREA, Permission.READING_PLAN))));
        return u;
    }

    private ReadingPlanPublicNoteService serviceOn(LocalDate today) {
        Clock clock = Clock.fixed(today.atTime(10, 0).atZone(ZONE).toInstant(), ZONE);
        ReadingPlanService planService = new ReadingPlanService(plans, mock(ReadingPlanWeekRepository.class),
                mock(ReadingPlanReadingRepository.class), mock(ReadingPlanTextRepository.class),
                mock(ReadingPlanArticleReadRepository.class), clock);
        return new ReadingPlanPublicNoteService(notes, reports, planService, clock);
    }

    private ReadingPlanPublicNoteService open() {
        return serviceOn(LocalDate.of(2026, 10, 25));
    }

    @BeforeEach
    void setUp() {
        plan = new ReadingPlan();
        plan.setId(1L);
        plan.setItemCount(150);
        plan.setStartDate(LocalDate.of(2026, 10, 21));
        plan.setEndDate(LocalDate.of(2026, 11, 13));
        when(plans.findById(1L)).thenReturn(Optional.of(plan));

        when(notes.save(any())).thenAnswer(i -> {
            ReadingPlanPublicNote n = i.getArgument(0);
            if (n.getId() == null) {
                n.setId(ids.incrementAndGet());
                noteRows.add(n);
            }
            return n;
        });
        when(notes.findById(anyLong())).thenAnswer(i -> noteRows.stream().filter(n -> n.getId().equals(i.getArgument(0))).findFirst());
        doAnswer(i -> noteRows.remove((ReadingPlanPublicNote) i.getArgument(0))).when(notes).delete(any());
        when(notes.findForItem(anyLong(), anyInt(), anyLong(), anyBoolean())).thenAnswer(i -> noteRows.stream()
                .filter(n -> n.getItemNumber() == (int) i.getArgument(1))
                .filter(n -> (boolean) i.getArgument(3) || !n.isHidden() || n.getUser().getId().equals(i.getArgument(2)))
                .toList());
        when(notes.countByPlanIdAndUserId(anyLong(), anyLong())).thenAnswer(i -> noteRows.stream()
                .filter(n -> n.getUser().getId().equals(i.getArgument(1))).count());

        when(reports.save(any())).thenAnswer(i -> {
            reportRows.add(i.getArgument(0));
            return i.getArgument(0);
        });
        when(reports.existsByNoteIdAndUserId(anyLong(), anyLong())).thenAnswer(i -> reportRows.stream()
                .anyMatch(r -> r.getNote().getId().equals(i.getArgument(0)) && r.getUser().getId().equals(i.getArgument(1))));
        when(reports.findReportedNoteIds(anyLong(), anyCollection())).thenAnswer(i -> reportRows.stream()
                .filter(r -> r.getUser().getId().equals(i.getArgument(0))).map(r -> r.getNote().getId()).toList());
        when(reports.countPerNote(anyCollection())).thenAnswer(i -> {
            Map<Long, Long> counts = new HashMap<>();
            reportRows.forEach(r -> counts.merge(r.getNote().getId(), 1L, Long::sum));
            return counts.entrySet().stream().map(e -> new Object[]{e.getKey(), e.getValue()}).toList();
        });
        when(reports.findByPlan(anyLong())).thenAnswer(i -> List.copyOf(reportRows));
        when(reports.deleteByNote(anyLong())).thenAnswer(i -> {
            reportRows.removeIf(r -> r.getNote().getId().equals(i.getArgument(0)));
            return 0;
        });
    }

    private static ReadingPlanPublicNoteRequest note(int item, String text) {
        return new ReadingPlanPublicNoteRequest(item, 1, 2, "kar", "heb", text);
    }

    private static void assertStatus(Runnable call, HttpStatus status) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(ResponseStatusException.class,
                e -> assertThat(e.getStatusCode()).isEqualTo(status));
    }

    @Test
    void membersWriteAndEveryMemberReadsWithTheAuthorsName() {
        ReadingPlanPublicNoteDto created = open().create(1L, anna, false, note(23, "  Az Úr az én pásztorom  "));
        assertThat(created.text()).isEqualTo("Az Úr az én pásztorom");
        assertThat(created.mine()).isTrue();

        List<ReadingPlanPublicNoteDto> seenByBela = open().forItem(1L, 23, bela, false);
        assertThat(seenByBela).singleElement().satisfies(n -> {
            assertThat(n.author()).isEqualTo("Kovács Anna");
            assertThat(n.mine()).isFalse();
            assertThat(n.reportCount()).isNull(); // only for managers
        });
    }

    @Test
    void usersWithoutMemberAccessCannotReadOrWriteButManagersModerate() {
        assertStatus(() -> open().forItem(1L, 23, guest, false), HttpStatus.FORBIDDEN);
        assertStatus(() -> open().create(1L, guest, false, note(23, "x")), HttpStatus.FORBIDDEN);
        assertThat(open().forItem(1L, 23, guest, true)).isEmpty();
    }

    @Test
    void refusesWhatCannotBe() {
        assertStatus(() -> open().create(1L, anna, false, note(0, "x")), HttpStatus.BAD_REQUEST);
        assertStatus(() -> open().create(1L, anna, false, note(151, "x")), HttpStatus.BAD_REQUEST);
        assertStatus(() -> open().create(1L, anna, false, note(23, "   ")), HttpStatus.BAD_REQUEST);
        assertStatus(() -> open().create(1L, anna, false, note(23, "x".repeat(2001))), HttpStatus.BAD_REQUEST);
        assertStatus(() -> open().create(1L, anna, false, new ReadingPlanPublicNoteRequest(23, 3, 2, "kar", "heb", "x")),
                HttpStatus.BAD_REQUEST);
        assertStatus(() -> open().create(1L, anna, false, new ReadingPlanPublicNoteRequest(23, 1, 1, "KAR!", "heb", "x")),
                HttpStatus.BAD_REQUEST);
        assertStatus(() -> open().create(2L, anna, false, note(23, "x")), HttpStatus.NOT_FOUND);
        // only while the plan runs
        assertStatus(() -> serviceOn(LocalDate.of(2026, 11, 14)).create(1L, anna, false, note(23, "x")), HttpStatus.CONFLICT);
        assertThat(noteRows).isEmpty();
    }

    @Test
    void aUserWritesAtMostAHundredPerPlan() {
        when(notes.countByPlanIdAndUserId(1L, 1L)).thenReturn(100L);
        assertStatus(() -> open().create(1L, anna, false, note(23, "x")), HttpStatus.CONFLICT);
    }

    @Test
    void onlyTheAuthorEditsAndTheAuthorOrAManagerDeletes() {
        Long id = open().create(1L, anna, false, note(23, "első")).id();
        assertStatus(() -> open().update(1L, id, bela, false, note(23, "más")), HttpStatus.FORBIDDEN);
        assertThat(open().update(1L, id, anna, false, note(23, "javítva")).text()).isEqualTo("javítva");

        assertStatus(() -> open().delete(1L, id, bela, false), HttpStatus.FORBIDDEN);
        open().report(1L, id, bela, false, "nem ide való");
        open().delete(1L, id, bela, true); // as a manager
        assertThat(noteRows).isEmpty();
        assertThat(reportRows).isEmpty();
    }

    @Test
    void reportingOnceAndNotYourOwn() {
        Long id = open().create(1L, anna, false, note(23, "x")).id();
        assertStatus(() -> open().report(1L, id, anna, false, null), HttpStatus.BAD_REQUEST);
        assertStatus(() -> open().report(1L, id, bela, false, "x".repeat(501)), HttpStatus.BAD_REQUEST);
        open().report(1L, id, bela, false, "  sértő  ");
        open().report(1L, id, bela, false, "megint");
        assertThat(reportRows).singleElement().satisfies(r -> assertThat(r.getReason()).isEqualTo("sértő"));
        assertThat(open().forItem(1L, 23, bela, false).get(0).reportedByMe()).isTrue();
        assertThat(open().forItem(1L, 23, anna, true).get(0).reportCount()).isEqualTo(1L);
    }

    @Test
    void aHiddenNoteIsSeenOnlyByItsAuthorAndManagers() {
        Long id = open().create(1L, anna, false, note(23, "x")).id();
        open().report(1L, id, bela, false, "sértő");
        assertThat(open().reported(1L, guest)).singleElement().satisfies(r -> {
            assertThat(r.note().id()).isEqualTo(id);
            assertThat(r.reports()).extracting(ReadingPlanReportedNoteDto.Report::reason).containsExactly("sértő");
        });

        assertThat(open().setHidden(1L, id, guest, true).hidden()).isTrue();
        assertThat(open().forItem(1L, 23, bela, false)).isEmpty();
        assertThat(open().forItem(1L, 23, anna, false)).singleElement().satisfies(n -> assertThat(n.hidden()).isTrue());
        assertThat(open().forItem(1L, 23, guest, true)).hasSize(1);

        open().setHidden(1L, id, guest, false);
        assertThat(open().forItem(1L, 23, bela, false)).hasSize(1);
    }
}

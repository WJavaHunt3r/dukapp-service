package com.ktk.dukappservice.data.readingplan;

import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.dto.ReadingPlanPublicNoteDto;
import com.ktk.dukappservice.dto.ReadingPlanPublicNoteRequest;
import com.ktk.dukappservice.dto.ReadingPlanReportedNoteDto;
import com.ktk.dukappservice.enums.Permission;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Instant;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Public notes on a reading plan's items: written and read by church members taking part, with the author's name.
 * Anyone may report a note once; managers (READING_PLAN_MANAGE, {@code manager}) see hidden and reported notes, hide
 * them and delete any. Authors edit and delete their own. Writing (new notes and edits) only while the plan is open.
 * Throws {@link ResponseStatusException} (400 invalid, 403 not allowed, 404, 409 plan closed / too many).
 */
@Service
public class ReadingPlanPublicNoteService {
    static final int MAX_TEXT = 2000;
    static final int MAX_REASON = 500;
    static final int MAX_PER_USER_AND_PLAN = 100;
    static final int MAX_VERSE = 200;
    private static final Pattern LABEL = Pattern.compile("[a-z0-9]{1,20}");

    private final ReadingPlanPublicNoteRepository notes;
    private final ReadingPlanPublicNoteReportRepository reports;
    private final ReadingPlanService planService;
    private final Clock clock;

    @Autowired
    public ReadingPlanPublicNoteService(ReadingPlanPublicNoteRepository notes, ReadingPlanPublicNoteReportRepository reports,
                                        ReadingPlanService planService) {
        this(notes, reports, planService, Clock.systemUTC());
    }

    ReadingPlanPublicNoteService(ReadingPlanPublicNoteRepository notes, ReadingPlanPublicNoteReportRepository reports,
                                 ReadingPlanService planService, Clock clock) {
        this.notes = notes;
        this.reports = reports;
        this.planService = planService;
        this.clock = clock;
    }

    /** Public notes are for members (MEMBER_AREA); managers moderate without it. */
    private static void requireMember(User user, boolean manager) {
        if (!user.hasPermission(Permission.MEMBER_AREA) && !manager) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Public notes are for church members");
        }
    }

    public List<ReadingPlanPublicNoteDto> forItem(Long planId, int item, User user, boolean manager) {
        requireMember(user, manager);
        planService.get(planId);
        List<ReadingPlanPublicNote> found = notes.findForItem(planId, item, user.getId(), manager);
        return describe(found, user, manager);
    }

    /** How many visible notes each item has (items without notes are left out). */
    public Map<Integer, Long> counts(Long planId, User user, boolean manager) {
        requireMember(user, manager);
        planService.get(planId);
        Map<Integer, Long> counts = new TreeMap<>();
        for (Object[] row : notes.countPerItem(planId)) {
            counts.put(((Number) row[0]).intValue(), ((Number) row[1]).longValue());
        }
        return counts;
    }

    @Transactional
    public ReadingPlanPublicNoteDto create(Long planId, User user, boolean manager, ReadingPlanPublicNoteRequest r) {
        requireMember(user, manager);
        ReadingPlan plan = planService.get(planId);
        requireOpen(plan);
        if (r.item() == null || r.item() < 1 || r.item() > plan.getItemCount()) {
            throw bad("The number must be from 1 to " + plan.getItemCount() + ".");
        }
        if (r.verseStart() == null || r.verseEnd() == null || r.verseStart() < 1 || r.verseEnd() < r.verseStart()
                || r.verseEnd() > MAX_VERSE) {
            throw bad("Invalid verses");
        }
        if (r.translation() == null || !LABEL.matcher(r.translation()).matches()
                || r.numbering() == null || !LABEL.matcher(r.numbering()).matches()) {
            throw bad("Invalid translation");
        }
        String text = cleanText(r.text());
        if (notes.countByPlanIdAndUserId(planId, user.getId()) >= MAX_PER_USER_AND_PLAN) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Too many public notes");
        }
        Instant now = clock.instant();
        ReadingPlanPublicNote note = new ReadingPlanPublicNote();
        note.setPlan(plan);
        note.setUser(user);
        note.setItemNumber(r.item());
        note.setVerseStart(r.verseStart());
        note.setVerseEnd(r.verseEnd());
        note.setTranslation(r.translation());
        note.setNumbering(r.numbering());
        note.setText(text);
        note.setCreatedDateTime(now);
        note.setUpdatedDateTime(now);
        return describe(List.of(notes.save(note)), user, manager).get(0);
    }

    /** Changes the text: the author only. */
    @Transactional
    public ReadingPlanPublicNoteDto update(Long planId, Long id, User user, boolean manager, ReadingPlanPublicNoteRequest r) {
        requireMember(user, manager);
        ReadingPlanPublicNote note = find(planId, id);
        if (!note.getUser().getId().equals(user.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the author can change a note");
        }
        requireOpen(note.getPlan());
        note.setText(cleanText(r.text()));
        note.setUpdatedDateTime(clock.instant());
        return describe(List.of(notes.save(note)), user, manager).get(0);
    }

    /** The author or a manager deletes a note, with its reports. */
    @Transactional
    public void delete(Long planId, Long id, User user, boolean manager) {
        requireMember(user, manager);
        ReadingPlanPublicNote note = find(planId, id);
        if (!manager && !note.getUser().getId().equals(user.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the author or a manager can delete a note");
        }
        reports.deleteByNote(note.getId());
        notes.delete(note);
    }

    /** Reports a note (not your own; once: reporting again changes nothing). */
    @Transactional
    public void report(Long planId, Long id, User user, boolean manager, String reason) {
        requireMember(user, manager);
        ReadingPlanPublicNote note = find(planId, id);
        if (note.getUser().getId().equals(user.getId())) {
            throw bad("You cannot report your own note");
        }
        if (reason != null && reason.length() > MAX_REASON) {
            throw bad("The reason is too long (at most " + MAX_REASON + " characters)");
        }
        if (reports.existsByNoteIdAndUserId(note.getId(), user.getId())) {
            return;
        }
        ReadingPlanPublicNoteReport report = new ReadingPlanPublicNoteReport();
        report.setNote(note);
        report.setUser(user);
        report.setReason(reason == null || reason.isBlank() ? null : reason.strip());
        report.setCreatedDateTime(clock.instant());
        reports.save(report);
    }

    /** Managers: hides a note from readers, or shows it again. */
    @Transactional
    public ReadingPlanPublicNoteDto setHidden(Long planId, Long id, User user, boolean hidden) {
        ReadingPlanPublicNote note = find(planId, id);
        note.setHidden(hidden);
        return describe(List.of(notes.save(note)), user, true).get(0);
    }

    /** Managers: the reported notes of a plan, the most recently reported first. */
    public List<ReadingPlanReportedNoteDto> reported(Long planId, User user) {
        planService.get(planId);
        Map<ReadingPlanPublicNote, List<ReadingPlanPublicNoteReport>> byNote = reports.findByPlan(planId).stream()
                .collect(Collectors.groupingBy(ReadingPlanPublicNoteReport::getNote, LinkedHashMap::new, Collectors.toList()));
        List<ReadingPlanPublicNoteDto> described = describe(new ArrayList<>(byNote.keySet()), user, true);
        List<ReadingPlanReportedNoteDto> result = new ArrayList<>();
        int i = 0;
        for (List<ReadingPlanPublicNoteReport> list : byNote.values()) {
            result.add(new ReadingPlanReportedNoteDto(described.get(i++),
                    list.stream().map(r -> new ReadingPlanReportedNoteDto.Report(r.getReason(), r.getCreatedDateTime())).toList()));
        }
        return result;
    }

    private ReadingPlanPublicNote find(Long planId, Long id) {
        return notes.findById(id)
                .filter(n -> n.getPlan().getId().equals(planId))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No such note"));
    }

    private void requireOpen(ReadingPlan plan) {
        if (!planService.isOpen(plan)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The reading plan is not open: it runs from "
                    + plan.getStartDate() + " to " + plan.getEndDate() + ".");
        }
    }

    private static String cleanText(String text) {
        if (text == null || text.isBlank()) {
            throw bad("A note needs text");
        }
        String clean = text.strip();
        if (clean.length() > MAX_TEXT) {
            throw bad("The note is too long (at most " + MAX_TEXT + " characters)");
        }
        return clean;
    }

    private static ResponseStatusException bad(String reason) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason);
    }

    private List<ReadingPlanPublicNoteDto> describe(List<ReadingPlanPublicNote> list, User user, boolean manager) {
        if (list.isEmpty()) {
            return List.of();
        }
        List<Long> ids = list.stream().map(ReadingPlanPublicNote::getId).toList();
        Set<Long> reportedByMe = new HashSet<>(reports.findReportedNoteIds(user.getId(), ids));
        Map<Long, Long> reportCounts = new HashMap<>();
        if (manager) {
            for (Object[] row : reports.countPerNote(ids)) {
                reportCounts.put(((Number) row[0]).longValue(), ((Number) row[1]).longValue());
            }
        }
        return list.stream().map(n -> {
            boolean mine = n.getUser().getId().equals(user.getId());
            return new ReadingPlanPublicNoteDto(n.getId(), n.getItemNumber(), n.getVerseStart(), n.getVerseEnd(),
                    n.getTranslation(), n.getNumbering(), n.getText(), n.getUser().getFullName(), mine,
                    reportedByMe.contains(n.getId()), (manager || mine) && n.isHidden(),
                    manager ? reportCounts.getOrDefault(n.getId(), 0L) : null, n.getCreatedDateTime(), n.getUpdatedDateTime());
        }).toList();
    }
}

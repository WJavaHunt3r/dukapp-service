package com.ktk.dukappservice.data.readingplan;

import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.dto.ReadingPlanDto;
import com.ktk.dukappservice.dto.ReadingPlanLeaderboardDto;
import com.ktk.dukappservice.enums.Permission;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The community reading challenge: everyone marks the items they have read, and a ranking counts one point per item.
 * Items can only be marked or taken back between the plan's start and end date (inclusive, in {@code app.timezone}).
 * Members ({@code MEMBER_AREA}) and guests are ranked and counted apart: each sees only their own group.
 */
@Service
public class ReadingPlanService {
    private static final int MAX_PAGE_SIZE = 100;

    private final ReadingPlanRepository plans;
    private final ReadingPlanWeekRepository weeks;
    private final ReadingPlanReadingRepository readings;
    private final ReadingPlanTextRepository texts;
    private final ReadingPlanArticleReadRepository articleReads;
    private final Clock clock;

    @Autowired
    public ReadingPlanService(ReadingPlanRepository plans, ReadingPlanWeekRepository weeks, ReadingPlanReadingRepository readings,
                              ReadingPlanTextRepository texts, ReadingPlanArticleReadRepository articleReads,
                              @Value("${app.timezone:Europe/Budapest}") String timezone) {
        this(plans, weeks, readings, texts, articleReads, Clock.system(ZoneId.of(timezone)));
    }

    /** For tests, which fix the date. */
    ReadingPlanService(ReadingPlanRepository plans, ReadingPlanWeekRepository weeks, ReadingPlanReadingRepository readings,
                       ReadingPlanTextRepository texts, ReadingPlanArticleReadRepository articleReads, Clock clock) {
        this.plans = plans;
        this.weeks = weeks;
        this.readings = readings;
        this.texts = texts;
        this.articleReads = articleReads;
        this.clock = clock;
    }

    /** The book of the first plan, the only one app builds without {@code books=all} can show. */
    public static final String PSALMS = "Ps";

    /**
     * The plan to show: of the active plans the newest one open today, else the newest one (not started yet or over).
     * Without {@code anyBook} only Psalms plans count: app builds before plans of other books show every plan as psalms.
     */
    public Optional<ReadingPlan> current(boolean anyBook) {
        List<ReadingPlan> active = plans.findByActiveTrueOrderByStartDateDesc().stream()
                .filter(plan -> anyBook || isPsalms(plan))
                .toList();
        return active.stream().filter(this::isOpen).findFirst().or(() -> active.stream().findFirst());
    }

    public static boolean isPsalms(ReadingPlan plan) {
        return plan.getBookKey() == null || plan.getBookKey().isBlank() || PSALMS.equals(plan.getBookKey());
    }

    public ReadingPlan get(Long planId) {
        return plans.findById(planId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No reading plan with id: " + planId));
    }

    public boolean isOpen(ReadingPlan plan) {
        LocalDate today = LocalDate.now(clock);
        return !today.isBefore(plan.getStartDate()) && !today.isAfter(plan.getEndDate());
    }

    /**
     * The plan for {@code user} with its title and description in {@code language} (a language code such as "en";
     * null, blank or without a translation gives the plan's own, default texts).
     */
    public ReadingPlanDto describe(ReadingPlan plan, User user, String language) {
        String title = plan.getTitle();
        String description = plan.getDescription();
        String code = language == null ? "" : language.strip().toLowerCase();
        if (code.length() > 2 && (code.charAt(2) == '-' || code.charAt(2) == '_')) {
            code = code.substring(0, 2); // "en_US" and "en-GB" are English
        }
        if (!code.isEmpty()) {
            Optional<ReadingPlanText> text = texts.findByPlanIdAndLanguageCode(plan.getId(), code);
            if (text.isPresent()) {
                title = text.get().getTitle();
                description = text.get().getDescription() != null ? text.get().getDescription() : description;
            }
        }
        List<ReadingPlanDto.Week> weekDtos = weeks.findByPlanIdOrderByWeekNumber(plan.getId()).stream()
                .map(w -> new ReadingPlanDto.Week(w.getWeekNumber(), w.getStartItem(), w.getEndItem(), w.getStartsOn(), w.getEndsOn()))
                .toList();
        // Participants and readings of the caller's own group (members or guests), like the ranking
        Set<Long> members = memberIds();
        boolean member = members.contains(user.getId());
        long participants = 0;
        long totalReadings = 0;
        for (Object[] row : readings.countPerUser(plan.getId())) {
            if (members.contains(((Number) row[0]).longValue()) == member) {
                participants++;
                totalReadings += ((Number) row[3]).longValue();
            }
        }
        return new ReadingPlanDto(plan.getId(), title, plan.getBookKey(), plan.getItemCount(), plan.getStartDate(),
                plan.getEndDate(), description, isOpen(plan), weekDtos, myItems(plan.getId(), user.getId()),
                participants, totalReadings);
    }

    /** The two groups ranked and counted apart. */
    public enum Group {
        MEMBERS, GUESTS;

        /** "members" or "guests" (any case); null for null or blank, 400 for anything else. */
        public static Group parse(String value) {
            if (value == null || value.isBlank()) {
                return null;
            }
            for (Group group : values()) {
                if (group.name().equalsIgnoreCase(value.strip())) {
                    return group;
                }
            }
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown group: " + value + " (members or guests).");
        }
    }

    private Set<Long> memberIds() {
        return new HashSet<>(readings.userIdsWithPermission(Permission.MEMBER_AREA));
    }

    public List<Integer> myItems(Long planId, Long userId) {
        return readings.findItemNumbers(planId, userId);
    }

    /** Marks an item as read. Doing it twice changes nothing. */
    @Transactional
    public List<Integer> mark(Long planId, User user, int item) {
        ReadingPlan plan = requireMarkable(planId, item);
        if (!readings.existsByPlanIdAndUserIdAndItemNumber(planId, user.getId(), item)) {
            ReadingPlanReading reading = new ReadingPlanReading();
            reading.setPlan(plan);
            reading.setUser(user);
            reading.setItemNumber(item);
            reading.setReadDateTime(LocalDateTime.now(clock));
            readings.save(reading);
        }
        return myItems(planId, user.getId());
    }

    /** Takes the mark back. Taking back something that was not marked changes nothing. */
    @Transactional
    public List<Integer> unmark(Long planId, User user, int item) {
        requireMarkable(planId, item);
        readings.deleteByPlanIdAndUserIdAndItemNumber(planId, user.getId(), item);
        return myItems(planId, user.getId());
    }

    private ReadingPlan requireMarkable(Long planId, int item) {
        ReadingPlan plan = get(planId);
        if (item < 1 || item > plan.getItemCount()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The number must be from 1 to " + plan.getItemCount() + ".");
        }
        if (!isOpen(plan)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The reading plan is not open: it runs from " + plan.getStartDate() + " to " + plan.getEndDate() + ".");
        }
        return plan;
    }

    /** One person in the ranking: the items they have read and the points of the articles they have read. */
    private static final class Person {
        final long id;
        final String firstname;
        final String lastname;
        int items;
        int articlePoints;

        Person(long id, String firstname, String lastname) {
            this.id = id;
            this.firstname = firstname;
            this.lastname = lastname;
        }

        int points() {
            return items + articlePoints;
        }
    }

    private static Person person(Map<Long, Person> people, Object[] row) {
        return people.computeIfAbsent(((Number) row[0]).longValue(), id -> new Person(id, String.valueOf(row[1]), String.valueOf(row[2])));
    }

    /**
     * One page of the ranking: most points first (one point per item read plus the points of the articles read), then by
     * name, with competition ranks, and where {@code user} stands. Done over everyone who has any points; fine for the
     * few hundred people of a community challenge.
     */
    public ReadingPlanLeaderboardDto leaderboard(Long planId, User user, int page, int size) {
        return leaderboard(planId, user, null, false, page, size);
    }

    /**
     * The ranking of one group: members ({@code MEMBER_AREA}) or guests. Without {@code requested} it is the caller's own
     * group; only a manager may ask for the other one (403 otherwise). Ranks and {@code myRank} count within the group.
     */
    public ReadingPlanLeaderboardDto leaderboard(Long planId, User user, Group requested, boolean manager, int page, int size) {
        get(planId);
        Set<Long> members = memberIds();
        Group own = members.contains(user.getId()) ? Group.MEMBERS : Group.GUESTS;
        Group group = requested == null ? own : requested;
        if (group != own && !manager) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the ranking of your own group can be seen.");
        }
        boolean wantMembers = group == Group.MEMBERS;
        int pageSize = Math.max(1, Math.min(size, MAX_PAGE_SIZE));
        int pageNumber = Math.max(0, page);
        Map<Long, Person> people = new HashMap<>();
        for (Object[] row : readings.countPerUser(planId)) {
            person(people, row).items = ((Number) row[3]).intValue();
        }
        for (Object[] row : articleReads.pointsPerUser(planId)) {
            person(people, row).articlePoints = ((Number) row[3]).intValue();
        }
        List<Person> sorted = new ArrayList<>(people.values().stream().filter(p -> members.contains(p.id) == wantMembers).toList());
        sorted.sort(Comparator.comparingInt(Person::points).reversed()
                .thenComparing(p -> p.lastname).thenComparing(p -> p.firstname).thenComparingLong(p -> p.id));

        Map<Long, Integer> ranks = new HashMap<>();
        int previousPoints = -1;
        int previousRank = 0;
        for (int i = 0; i < sorted.size(); i++) {
            int rank = sorted.get(i).points() == previousPoints ? previousRank : i + 1;
            ranks.put(sorted.get(i).id, rank);
            previousPoints = sorted.get(i).points();
            previousRank = rank;
        }

        int from = (int) Math.min((long) pageNumber * pageSize, sorted.size());
        int to = Math.min(from + pageSize, sorted.size());
        List<ReadingPlanLeaderboardDto.Entry> entries = new ArrayList<>();
        for (Person p : sorted.subList(from, to)) {
            entries.add(new ReadingPlanLeaderboardDto.Entry(ranks.get(p.id), p.id, p.lastname + " " + p.firstname, p.points(), p.articlePoints));
        }
        Person me = group == own ? people.get(user.getId()) : null;
        return new ReadingPlanLeaderboardDto(entries, sorted.size(), pageNumber, pageSize, me == null ? null : ranks.get(me.id),
                me == null ? 0 : me.items, me == null ? 0 : me.points(), me == null ? 0 : me.articlePoints,
                group.name().toLowerCase());
    }
}

package com.ktk.dukappservice.data.join;

import com.ktk.dukappservice.data.paceuserround.RoundStatusCalculator;
import com.ktk.dukappservice.data.rounds.Round;
import com.ktk.dukappservice.data.rounds.RoundRepository;
import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.data.userstatus.StatusTotals;
import com.ktk.dukappservice.dto.JoinAdminDto;
import com.ktk.dukappservice.dto.JoinDto;
import com.ktk.dukappservice.dto.JoinResultDto;
import com.ktk.dukappservice.enums.Permission;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * The JOIN competition between U18 and UNG, month by month ({@link JoinRules} has the rules). The running month is
 * counted live from the round's {@code localOnTrack}. The group that is the first to reach its goal wins it
 * ({@link #detectWinner}); when it is over its counts are stored once ({@link #storeFinishedMonths}), and only an
 * admin changes winner and counts afterwards.
 */
@Service
public class JoinService {
    private static final int YEAR = JoinRules.SEASON_YEAR;

    private final JoinCompetitionRepository competitions;
    private final JoinMonthRepository months;
    private final RoundRepository rounds;
    private final ZoneId zone;

    public JoinService(JoinCompetitionRepository competitions, JoinMonthRepository months, RoundRepository rounds,
                       @Value("${app.timezone:Europe/Budapest}") String timezone) {
        this.competitions = competitions;
        this.months = months;
        this.rounds = rounds;
        this.zone = ZoneId.of(timezone);
    }

    LocalDateTime now() {
        return LocalDateTime.now(zone);
    }

    public static boolean canSee(User user) {
        return (user.getChurch() != null && user.getChurch().getId() == JoinRules.CHURCH_ID)
                || user.hasPermission(Permission.SEASON_MANAGE);
    }

    @Transactional(readOnly = true)
    public JoinDto get() {
        return dto(competitors());
    }

    @Transactional(readOnly = true)
    public JoinAdminDto getForAdmin() {
        Competitors competitors = competitors();
        return new JoinAdminDto(dto(competitors), competitors.withoutBirthDate(), competitors.otherAges());
    }

    @Transactional
    public void setEndDate(LocalDate endDate) {
        if (endDate == null || endDate.isBefore(JoinRules.START) || endDate.getYear() != YEAR) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The end date must be in " + YEAR + ".");
        }
        JoinCompetition competition = competitions.findBySeasonYear(YEAR).orElseGet(() -> {
            JoinCompetition created = new JoinCompetition();
            created.setSeasonYear(YEAR);
            return created;
        });
        competition.setEndDate(endDate);
        competitions.save(competition);
    }

    /**
     * One way: a green month stays green. In the running month it can make UNG the winner at once; for a month that is
     * over it only completes the picture.
     */
    @Transactional
    public void setSamvirk(int month, boolean green) {
        checkMonth(month);
        JoinDto.State state = state(month, endOf(month, roundsByMonth().get(month), endDate()), now());
        if (state == JoinDto.State.UPCOMING) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This month has not started yet.");
        }
        // U18 may have got there just before
        detectWinner();
        JoinMonth row = rowForUpdate(month);
        if (row.isSamvirkGreen() == green) {
            return;
        }
        if (!green) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Samvirk is green and can't go back to red.");
        }
        row.setSamvirkGreen(true);
        months.saveAndFlush(row);
        detectWinner();
    }

    /** Notes which group has reached its goal in the running month; the first one is its winner. */
    @Transactional
    public void detectWinner() {
        LocalDateTime now = now();
        LocalDate endDate = endDate();
        if (now.toLocalDate().isBefore(JoinRules.START) || now.toLocalDate().isAfter(endDate)) {
            return;
        }
        for (Map.Entry<Integer, Round> entry : roundsByMonth().entrySet()) {
            int month = entry.getKey();
            Round round = entry.getValue();
            if (month > endDate.getMonthValue() || state(month, endOf(month, round, endDate), now) != JoinDto.State.RUNNING) {
                continue;
            }
            JoinMonth row = rowForUpdate(month);
            if (row.detect(count(competitors(), onTrackLive(round)), now)) {
                months.saveAndFlush(row);
            }
        }
    }

    /** By hand: a tie, or a correction. A running month can't be given to nobody, nor decided before a group got there. */
    @Transactional
    public void setWinner(int month, JoinWinner winner) {
        checkMonth(month);
        if (winner == JoinWinner.TIE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The winner must be U18, UNG or NOBODY.");
        }
        JoinMonth row = rowForUpdate(month);
        boolean finished = !now().isBefore(endOf(month, roundsByMonth().get(month), endDate()));
        if (!finished && (winner == JoinWinner.NOBODY || row.getWinner() == null || row.getWinner() == JoinWinner.NOBODY)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This month is not over yet.");
        }
        row.setWinner(winner);
        row.setWinnerByAdmin(true);
        months.save(row);
    }

    /**
     * Counts a finished month again, on purpose: with everything booked in its round (and the rounds before it) up to
     * now, so late payments count, but not the money of the months after it. The winner stays.
     */
    @Transactional
    public void recalculate(int month) {
        checkFinished(month);
        Round round = roundsByMonth().get(month);
        if (round == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "There is no round for this month.");
        }
        JoinMonth row = rowForUpdate(month);
        row.store(count(competitors(), onTrackAsOf(round)), false, now());
        months.save(row);
    }

    @Transactional
    public void correct(int month, JoinResultDto result) {
        checkFinished(month);
        if (result.u18OnTrack() > result.u18Count() || result.ungOnTrack() > result.ungCount()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "More people on track than competitors.");
        }
        JoinMonth row = rowForUpdate(month);
        row.store(new JoinCounts(result.u18Count(), result.u18OnTrack(), result.ungCount(), result.ungOnTrack()), true, now());
        months.save(row);
    }

    /** Stores the counts of every month that is over and has none yet; nobody won if no group had got there. Months without a round can't be measured. */
    @Transactional
    public void storeFinishedMonths() {
        LocalDateTime now = now();
        if (now.toLocalDate().isBefore(JoinRules.START)) {
            return;
        }
        LocalDate endDate = endDate();
        Map<Integer, Round> byMonth = roundsByMonth();
        Map<Integer, JoinMonth> stored = storedMonths();
        for (int month = 1; month <= endDate.getMonthValue(); month++) {
            Round round = byMonth.get(month);
            LocalDateTime end = endOf(month, round, endDate);
            if (round == null || now.isBefore(end) || hasResult(stored.get(month), end)) {
                continue;
            }
            // Stored late (the server was down), the round's rows may already contain the next month's money
            boolean late = now.isAfter(end.plusDays(1));
            Predicate<JoinCompetitionRepository.GoalRow> onTrack = late ? onTrackAsOf(round) : onTrackLive(round);
            JoinMonth row = rowForUpdate(month);
            row.store(count(competitors(), onTrack), false, now);
            months.save(row);
        }
    }

    private JoinDto dto(Competitors competitors) {
        LocalDateTime now = now();
        LocalDate endDate = endDate();
        Map<Integer, Round> byMonth = roundsByMonth();
        Map<Integer, JoinMonth> stored = storedMonths();
        List<JoinDto.Month> result = new ArrayList<>();
        for (int month = 1; month <= endDate.getMonthValue(); month++) {
            result.add(monthDto(month, byMonth.get(month), stored.get(month), endDate, now, competitors));
        }
        return new JoinDto(YEAR, JoinRules.START, endDate, JoinRules.THRESHOLD_PERCENT,
                competitors.u18().size(), competitors.ung().size(), result);
    }

    private JoinDto.Month monthDto(int month, Round round, JoinMonth row, LocalDate endDate, LocalDateTime now, Competitors competitors) {
        LocalDateTime end = endOf(month, round, endDate);
        JoinDto.State state = state(month, end, now);
        boolean samvirk = row != null && row.isSamvirkGreen();
        boolean finished = state == JoinDto.State.FINISHED;
        boolean stored = finished && hasResult(row, end);
        JoinWinner winner = row == null || (!finished && row.getWinner() == JoinWinner.NOBODY) ? null : row.getWinner();
        LocalDateTime u18Reached = row == null ? null : row.getU18ReachedAt();
        LocalDateTime ungReached = row == null ? null : row.getUngReachedAt();
        JoinDto.Group u18 = null;
        JoinDto.Group ung = null;
        if (stored) {
            u18 = group(row.getU18Count(), row.getU18OnTrack(), winner == JoinWinner.U18, u18Reached);
            ung = group(row.getUngCount(), row.getUngOnTrack(), winner == JoinWinner.UNG, ungReached);
        } else if (state == JoinDto.State.RUNNING || (finished && round != null)) {
            JoinCounts counts = count(competitors, round == null ? c -> false : onTrackLive(round));
            u18 = group(counts.u18Count(), counts.u18OnTrack(), winner == JoinWinner.U18, u18Reached);
            ung = group(counts.ungCount(), counts.ungOnTrack(), winner == JoinWinner.UNG, ungReached);
        }
        return new JoinDto.Month(month, state, samvirk, round == null ? null : localGoal(round),
                stored || (round != null && state != JoinDto.State.UPCOMING), u18, ung,
                winner, winner != null && row.isWinnerByAdmin(),
                stored ? row.getStoredAt() : null, stored && row.isCorrected());
    }

    private static JoinDto.Group group(int count, int onTrack, boolean won, LocalDateTime reachedAt) {
        return new JoinDto.Group(count, onTrack, JoinRules.percentage(count, onTrack), JoinRules.needed(count),
                JoinRules.reached(count, onTrack), won, reachedAt);
    }

    private static JoinDto.State state(int month, LocalDateTime end, LocalDateTime now) {
        if (now.toLocalDate().isBefore(LocalDate.of(YEAR, month, 1))) {
            return JoinDto.State.UPCOMING;
        }
        return now.isBefore(end) ? JoinDto.State.RUNNING : JoinDto.State.FINISHED;
    }

    /** A month ends with its round (without one, with the calendar month), the last one at the latest with the competition. */
    private static LocalDateTime endOf(int month, Round round, LocalDate endDate) {
        LocalDateTime end = round != null && round.getEndDateTime() != null
                ? round.getEndDateTime() : LocalDate.of(YEAR, month, 1).plusMonths(1).atStartOfDay();
        LocalDateTime competitionEnd = endDate.plusDays(1).atStartOfDay();
        return end.isBefore(competitionEnd) ? end : competitionEnd;
    }

    /** A result stored before the month's end is from before the end date was moved: the month goes on and is stored again. */
    private static boolean hasResult(JoinMonth row, LocalDateTime end) {
        return row != null && row.getStoredAt() != null && !row.getStoredAt().isBefore(end);
    }

    private LocalDate endDate() {
        return competitions.findBySeasonYear(YEAR).map(JoinCompetition::getEndDate).orElse(JoinRules.DEFAULT_END);
    }

    /** The season's active rounds by the month they start in; the later one should a month have two. */
    private Map<Integer, Round> roundsByMonth() {
        return rounds.findActiveOfSeason(YEAR, Pageable.unpaged()).stream()
                .filter(r -> r.getStartDateTime() != null && r.getStartDateTime().getYear() == YEAR)
                .sorted(Comparator.comparing(Round::getStartDateTime))
                .collect(Collectors.toMap(r -> r.getStartDateTime().getMonthValue(), Function.identity(), (a, b) -> b));
    }

    private Map<Integer, JoinMonth> storedMonths() {
        return months.findBySeasonYear(YEAR).stream().collect(Collectors.toMap(JoinMonth::getMonthNumber, Function.identity()));
    }

    private JoinMonth rowForUpdate(int month) {
        return months.findForUpdate(YEAR, month).orElseGet(() -> {
            JoinMonth created = new JoinMonth();
            created.setSeasonYear(YEAR);
            created.setMonthNumber(month);
            return created;
        });
    }

    private void checkMonth(int month) {
        if (month < 1 || month > endDate().getMonthValue()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "The competition has no such month.");
        }
    }

    private void checkFinished(int month) {
        checkMonth(month);
        if (now().isBefore(endOf(month, roundsByMonth().get(month), endDate()))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This month is not over yet.");
        }
    }

    private record Competitors(List<JoinCompetitionRepository.GoalRow> u18, List<JoinCompetitionRepository.GoalRow> ung,
                               int withoutBirthDate, int otherAges) {
    }

    /** The church's people with a goal (above 0) this season; each person counts once, also in a couple. */
    private Competitors competitors() {
        List<JoinCompetitionRepository.GoalRow> people = competitions.findGoals(YEAR).stream()
                .filter(g -> g.churchId() != null && g.churchId() == JoinRules.CHURCH_ID && g.goal() != null && g.goal() > 0).toList();
        Map<Optional<JoinGroup>, List<JoinCompetitionRepository.GoalRow>> groups =
                people.stream().collect(Collectors.groupingBy(g -> JoinRules.groupOf(g.birthDate())));
        List<JoinCompetitionRepository.GoalRow> none = groups.getOrDefault(Optional.<JoinGroup>empty(), List.of());
        int withoutBirthDate = (int) none.stream().filter(g -> g.birthDate() == null).count();
        return new Competitors(groups.getOrDefault(Optional.of(JoinGroup.U18), List.of()),
                groups.getOrDefault(Optional.of(JoinGroup.UNG), List.of()), withoutBirthDate, none.size() - withoutBirthDate);
    }

    private static JoinCounts count(Competitors competitors, Predicate<JoinCompetitionRepository.GoalRow> onTrack) {
        return new JoinCounts(competitors.u18().size(), (int) competitors.u18().stream().filter(onTrack).count(),
                competitors.ung().size(), (int) competitors.ung().stream().filter(onTrack).count());
    }

    private Predicate<JoinCompetitionRepository.GoalRow> onTrackLive(Round round) {
        Set<Long> onTrack = competitions.findLocalOnTrackUserIds(round.getId());
        return c -> onTrack.contains(c.userId());
    }

    /** The rule behind {@code PaceUserRound.localOnTrack} (couples together), but only with the money booked up to that round. */
    private Predicate<JoinCompetitionRepository.GoalRow> onTrackAsOf(Round round) {
        Map<Long, Integer> goals = competitions.findGoals(YEAR).stream().filter(g -> g.goal() != null)
                .collect(Collectors.toMap(JoinCompetitionRepository.GoalRow::userId, JoinCompetitionRepository.GoalRow::goal));
        Map<Long, Integer> credits = competitions.sumCreditUpTo(YEAR, round.getStartDateTime()).stream().filter(c -> c.credit() != null)
                .collect(Collectors.toMap(JoinCompetitionRepository.CreditRow::userId, c -> c.credit().intValue()));
        Set<Long> withNextGoal = competitions.findUserIdsWithGoal(YEAR + 1);
        return c -> {
            int goal = c.goal();
            int credit = credits.getOrDefault(c.userId(), 0);
            if (c.spouseId() != null && goals.containsKey(c.spouseId())) {
                goal += goals.get(c.spouseId());
                credit += credits.getOrDefault(c.spouseId(), 0);
            }
            double percentage = RoundStatusCalculator.goalPercentage(localGoal(round), !withNextGoal.contains(c.userId()));
            return new RoundStatusCalculator(goal, credit, percentage, percentage, new StatusTotals(goal, credit).status(), 0).isLocalOnTrack();
        };
    }

    private static double localGoal(Round round) {
        return round.getLocalMyShareGoal() != null ? round.getLocalMyShareGoal() : round.getMyShareGoal();
    }
}

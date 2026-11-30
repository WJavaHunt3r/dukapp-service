package com.ktk.dukappservice.data.readingplan;

import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.dto.ReadingPlanLeaderboardDto;
import com.ktk.dukappservice.enums.Permission;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class ReadingPlanServiceTest {
    private static final ZoneId ZONE = ZoneId.of("Europe/Budapest");

    private final ReadingPlanRepository plans = mock(ReadingPlanRepository.class);
    private final ReadingPlanWeekRepository weeks = mock(ReadingPlanWeekRepository.class);
    private final ReadingPlanReadingRepository readings = mock(ReadingPlanReadingRepository.class);
    private final ReadingPlanTextRepository texts = mock(ReadingPlanTextRepository.class);
    private final ReadingPlanArticleReadRepository articleReads = mock(ReadingPlanArticleReadRepository.class);
    private ReadingPlan plan;
    private User user;

    private ReadingPlanService serviceOn(LocalDate today) {
        Clock clock = Clock.fixed(today.atTime(10, 0).atZone(ZONE).toInstant(), ZONE);
        return new ReadingPlanService(plans, weeks, readings, texts, articleReads, clock);
    }

    @BeforeEach
    void setUp() {
        plan = new ReadingPlan();
        plan.setId(1L);
        plan.setItemCount(150);
        plan.setStartDate(LocalDate.of(2026, 10, 21));
        plan.setEndDate(LocalDate.of(2026, 11, 13));
        when(plans.findById(1L)).thenReturn(Optional.of(plan));
        user = new User();
        user.setId(7L);
        when(readings.findItemNumbers(anyLong(), eq(7L))).thenReturn(List.of());
    }

    private static void assertStatus(Throwable e, HttpStatus status) {
        assertThat(e).isInstanceOfSatisfying(ResponseStatusException.class, r -> assertThat(r.getStatusCode()).isEqualTo(status));
    }

    @Test
    void markingStoresTheReadingOnce() {
        ReadingPlanService service = serviceOn(LocalDate.of(2026, 10, 25));

        service.mark(1L, user, 12);

        verify(readings).save(argThat(r -> r.getItemNumber() == 12 && r.getUser() == user && r.getPlan() == plan));
    }

    @Test
    void markingAnAlreadyReadItemChangesNothing() {
        when(readings.existsByPlanIdAndUserIdAndItemNumber(1L, 7L, 12)).thenReturn(true);

        serviceOn(LocalDate.of(2026, 10, 25)).mark(1L, user, 12);

        verify(readings, never()).save(any());
    }

    @Test
    void takingTheMarkBackDeletesIt() {
        serviceOn(LocalDate.of(2026, 10, 25)).unmark(1L, user, 12);

        verify(readings).deleteByPlanIdAndUserIdAndItemNumber(1L, 7L, 12);
    }

    @Test
    void numbersOutsideThePlanAreRefused() {
        ReadingPlanService service = serviceOn(LocalDate.of(2026, 10, 25));

        assertStatus(catchThrowable(() -> service.mark(1L, user, 0)), HttpStatus.BAD_REQUEST);
        assertStatus(catchThrowable(() -> service.mark(1L, user, 151)), HttpStatus.BAD_REQUEST);
        verify(readings, never()).save(any());
    }

    @Test
    void nothingChangesBeforeTheStartOrAfterTheEnd() {
        assertStatus(catchThrowable(() -> serviceOn(LocalDate.of(2026, 10, 20)).mark(1L, user, 1)), HttpStatus.CONFLICT);
        assertStatus(catchThrowable(() -> serviceOn(LocalDate.of(2026, 11, 14)).mark(1L, user, 1)), HttpStatus.CONFLICT);
        assertStatus(catchThrowable(() -> serviceOn(LocalDate.of(2026, 11, 14)).unmark(1L, user, 1)), HttpStatus.CONFLICT);
    }

    @Test
    void theFirstAndLastDayAreOpen() {
        assertThat(serviceOn(LocalDate.of(2026, 10, 21)).isOpen(plan)).isTrue();
        assertThat(serviceOn(LocalDate.of(2026, 11, 13)).isOpen(plan)).isTrue();
    }

    @Test
    void unknownPlanIsNotFound() {
        assertStatus(catchThrowable(() -> serviceOn(LocalDate.of(2026, 10, 25)).mark(9L, user, 1)), HttpStatus.NOT_FOUND);
    }

    private static List<Object[]> rows(Object[]... rows) {
        return java.util.Arrays.asList(rows);
    }

    private static Object[] row(long id, String firstname, String lastname, long number) {
        return new Object[]{id, firstname, lastname, number};
    }

    @Test
    void theRankingCountsItemsPlusArticlePointsAndTiesShareARank() {
        // Éva 12 items; Béla 9 items + 3 article points = 12; Cili 9 items; Dóra only articles: 4 points
        when(readings.countPerUser(1L)).thenReturn(rows(row(1L, "Éva", "Kovács", 12), row(2L, "Béla", "Nagy", 9), row(3L, "Cili", "Szabó", 9)));
        when(articleReads.pointsPerUser(1L)).thenReturn(rows(row(2L, "Béla", "Nagy", 3), row(4L, "Dóra", "Tóth", 4)));
        when(readings.findItemNumbers(1L, 7L)).thenReturn(List.of());

        ReadingPlanLeaderboardDto board = serviceOn(LocalDate.of(2026, 10, 25)).leaderboard(1L, user, 0, 50);

        assertThat(board.entries()).extracting(ReadingPlanLeaderboardDto.Entry::name)
                .containsExactly("Kovács Éva", "Nagy Béla", "Szabó Cili", "Tóth Dóra"); // 12, 12 (name order), 9, 4
        assertThat(board.entries()).extracting(ReadingPlanLeaderboardDto.Entry::rank).containsExactly(1, 1, 3, 4);
        assertThat(board.entries()).extracting(ReadingPlanLeaderboardDto.Entry::count).containsExactly(12, 12, 9, 4);
        assertThat(board.entries().get(1).articlePoints()).isEqualTo(3);
        assertThat(board.total()).isEqualTo(4);
    }

    @Test
    void myPlaceUsesPointsWhileMyCountStaysTheNumberOfItems() {
        user.setId(2L);
        when(readings.countPerUser(1L)).thenReturn(rows(row(1L, "Éva", "Kovács", 12), row(2L, "Béla", "Nagy", 9)));
        when(articleReads.pointsPerUser(1L)).thenReturn(rows(row(2L, "Béla", "Nagy", 5)));

        ReadingPlanLeaderboardDto board = serviceOn(LocalDate.of(2026, 10, 25)).leaderboard(1L, user, 0, 50);

        assertThat(board.myRank()).isEqualTo(1); // 14 points beat Éva's 12
        assertThat(board.myCount()).isEqualTo(9); // items, as before articles existed
        assertThat(board.myPoints()).isEqualTo(14);
        assertThat(board.myArticlePoints()).isEqualTo(5);
    }

    @Test
    void somebodyWithNothingHasNoRank() {
        when(readings.countPerUser(1L)).thenReturn(rows(row(1L, "Éva", "Kovács", 3)));
        when(articleReads.pointsPerUser(1L)).thenReturn(List.of());

        ReadingPlanLeaderboardDto board = serviceOn(LocalDate.of(2026, 10, 25)).leaderboard(1L, user, 0, 50);

        assertThat(board.myRank()).isNull();
        assertThat(board.myPoints()).isZero();
    }

    @Test
    void laterPagesKeepTheRealRanks() {
        when(readings.countPerUser(1L)).thenReturn(rows(row(1L, "A", "A", 9), row(2L, "B", "B", 8), row(3L, "C", "C", 8), row(4L, "D", "D", 5)));
        when(articleReads.pointsPerUser(1L)).thenReturn(List.of());

        ReadingPlanLeaderboardDto board = serviceOn(LocalDate.of(2026, 10, 25)).leaderboard(1L, user, 1, 2);

        assertThat(board.entries()).extracting(ReadingPlanLeaderboardDto.Entry::rank).containsExactly(2, 4); // B and C share 2nd
        assertThat(board.page()).isEqualTo(1);
    }

    @Test
    void pageSizeIsCapped() {
        when(readings.countPerUser(1L)).thenReturn(List.of());
        when(articleReads.pointsPerUser(1L)).thenReturn(List.of());

        ReadingPlanLeaderboardDto board = serviceOn(LocalDate.of(2026, 10, 25)).leaderboard(1L, user, 0, 5000);

        assertThat(board.size()).isEqualTo(100);
        assertThat(board.entries()).isEmpty();
    }

    @Test
    void membersAndGuestsAreRankedApart() {
        // Members 1 and 7 (the caller); guests 2 and 4
        when(readings.userIdsWithPermission(Permission.MEMBER_AREA)).thenReturn(List.of(1L, 7L));
        when(readings.countPerUser(1L)).thenReturn(rows(row(1L, "Éva", "Kovács", 12), row(2L, "Béla", "Nagy", 20),
                row(7L, "Gábor", "Kiss", 5)));
        when(articleReads.pointsPerUser(1L)).thenReturn(rows(row(4L, "Dóra", "Tóth", 30)));
        ReadingPlanService service = serviceOn(LocalDate.of(2026, 10, 25));

        ReadingPlanLeaderboardDto board = service.leaderboard(1L, user, 0, 50);

        assertThat(board.group()).isEqualTo("members");
        assertThat(board.entries()).extracting(ReadingPlanLeaderboardDto.Entry::name).containsExactly("Kovács Éva", "Kiss Gábor");
        assertThat(board.total()).isEqualTo(2);
        assertThat(board.myRank()).isEqualTo(2); // 2nd among members, though two guests have more points
    }

    @Test
    void aGuestSeesOnlyTheGuests() {
        when(readings.userIdsWithPermission(Permission.MEMBER_AREA)).thenReturn(List.of(1L));
        when(readings.countPerUser(1L)).thenReturn(rows(row(1L, "Éva", "Kovács", 12), row(7L, "Gábor", "Kiss", 5)));
        when(articleReads.pointsPerUser(1L)).thenReturn(List.of());

        ReadingPlanLeaderboardDto board = serviceOn(LocalDate.of(2026, 10, 25)).leaderboard(1L, user, 0, 50);

        assertThat(board.group()).isEqualTo("guests");
        assertThat(board.entries()).extracting(ReadingPlanLeaderboardDto.Entry::name).containsExactly("Kiss Gábor");
        assertThat(board.myRank()).isEqualTo(1);
    }

    @Test
    void onlyManagersMaySeeTheOtherGroup() {
        when(readings.userIdsWithPermission(Permission.MEMBER_AREA)).thenReturn(List.of(7L));
        when(readings.countPerUser(1L)).thenReturn(rows(row(2L, "Béla", "Nagy", 20), row(7L, "Gábor", "Kiss", 5)));
        when(articleReads.pointsPerUser(1L)).thenReturn(List.of());
        ReadingPlanService service = serviceOn(LocalDate.of(2026, 10, 25));

        assertStatus(catchThrowable(() -> service.leaderboard(1L, user, ReadingPlanService.Group.GUESTS, false, 0, 50)), HttpStatus.FORBIDDEN);

        ReadingPlanLeaderboardDto guests = service.leaderboard(1L, user, ReadingPlanService.Group.GUESTS, true, 0, 50);
        assertThat(guests.entries()).extracting(ReadingPlanLeaderboardDto.Entry::name).containsExactly("Nagy Béla");
        assertThat(guests.myRank()).isNull(); // the manager is not in that list
        assertThat(guests.myPoints()).isZero();
        // asking for your own group by name is fine for anybody
        assertThat(service.leaderboard(1L, user, ReadingPlanService.Group.MEMBERS, false, 0, 50).myRank()).isEqualTo(1);
    }

    @Test
    void groupNamesAreParsed() {
        assertThat(ReadingPlanService.Group.parse(null)).isNull();
        assertThat(ReadingPlanService.Group.parse(" ")).isNull();
        assertThat(ReadingPlanService.Group.parse("Members")).isEqualTo(ReadingPlanService.Group.MEMBERS);
        assertThat(ReadingPlanService.Group.parse("guests")).isEqualTo(ReadingPlanService.Group.GUESTS);
        assertStatus(catchThrowable(() -> ReadingPlanService.Group.parse("everyone")), HttpStatus.BAD_REQUEST);
    }

    @Test
    void theTotalsCountOnlyTheCallersGroup() {
        when(readings.userIdsWithPermission(Permission.MEMBER_AREA)).thenReturn(List.of(1L, 7L));
        when(readings.countPerUser(1L)).thenReturn(rows(row(1L, "Éva", "Kovács", 12), row(2L, "Béla", "Nagy", 20),
                row(7L, "Gábor", "Kiss", 5)));

        var dto = serviceOn(LocalDate.of(2026, 10, 25)).describe(plan, user, null);

        assertThat(dto.participants()).isEqualTo(2);
        assertThat(dto.totalReadings()).isEqualTo(17);
    }

    private ReadingPlanText englishText() {
        ReadingPlanText text = new ReadingPlanText();
        text.setLanguageCode("en");
        text.setTitle("Psalms reading plan");
        text.setDescription("English description");
        return text;
    }

    @Test
    void theTitleAndDescriptionComeInTheRequestedLanguage() {
        plan.setTitle("Zsoltárok olvasási terv");
        plan.setDescription("Magyar leírás");
        when(texts.findByPlanIdAndLanguageCode(1L, "en")).thenReturn(Optional.of(englishText()));
        ReadingPlanService service = serviceOn(LocalDate.of(2026, 10, 25));

        assertThat(service.describe(plan, user, "en").title()).isEqualTo("Psalms reading plan");
        assertThat(service.describe(plan, user, "en").description()).isEqualTo("English description");
        // a locale such as en_US or en-GB is English too, and the case does not matter
        assertThat(service.describe(plan, user, "en_US").title()).isEqualTo("Psalms reading plan");
        assertThat(service.describe(plan, user, "EN-gb").title()).isEqualTo("Psalms reading plan");
    }

    @Test
    void withoutATranslationTheDefaultTextsAreUsed() {
        plan.setTitle("Zsoltárok olvasási terv");
        plan.setDescription("Magyar leírás");
        when(texts.findByPlanIdAndLanguageCode(anyLong(), any())).thenReturn(Optional.empty());
        ReadingPlanService service = serviceOn(LocalDate.of(2026, 10, 25));

        assertThat(service.describe(plan, user, "de").title()).isEqualTo("Zsoltárok olvasási terv");
        assertThat(service.describe(plan, user, null).title()).isEqualTo("Zsoltárok olvasási terv");
        assertThat(service.describe(plan, user, " ").description()).isEqualTo("Magyar leírás");
    }

    @Test
    void aTranslationWithoutADescriptionKeepsTheDefaultDescription() {
        plan.setTitle("Zsoltárok olvasási terv");
        plan.setDescription("Magyar leírás");
        ReadingPlanText text = englishText();
        text.setDescription(null);
        when(texts.findByPlanIdAndLanguageCode(1L, "en")).thenReturn(Optional.of(text));

        assertThat(serviceOn(LocalDate.of(2026, 10, 25)).describe(plan, user, "en").description()).isEqualTo("Magyar leírás");
    }
    private static ReadingPlan planOf(long id, String book, LocalDate start, LocalDate end) {
        ReadingPlan p = new ReadingPlan();
        p.setId(id);
        p.setBookKey(book);
        p.setStartDate(start);
        p.setEndDate(end);
        return p;
    }

    @Test
    void theCurrentPlanIsTheOneOpenTodayElseTheNewest() {
        ReadingPlan psalms = planOf(1L, "Ps", LocalDate.of(2026, 10, 21), LocalDate.of(2026, 12, 31));
        ReadingPlan luke = planOf(2L, "Luke", LocalDate.of(2027, 1, 4), LocalDate.of(2027, 1, 31));
        when(plans.findByActiveTrueOrderByStartDateDesc()).thenReturn(List.of(luke, psalms));

        // Luke is announced but not started: the psalms, still open, come first
        assertThat(serviceOn(LocalDate.of(2026, 12, 20)).current(true)).contains(psalms);
        // between the two: the one coming
        when(plans.findByActiveTrueOrderByStartDateDesc()).thenReturn(List.of(luke, psalms));
        assertThat(serviceOn(LocalDate.of(2027, 1, 2)).current(true)).contains(luke);
        assertThat(serviceOn(LocalDate.of(2027, 1, 10)).current(true)).contains(luke);
    }

    @Test
    void appsThatReadOnlyPsalmsAreOfferedOnlyPsalmsPlans() {
        ReadingPlan psalms = planOf(1L, "Ps", LocalDate.of(2026, 10, 21), LocalDate.of(2026, 12, 31));
        ReadingPlan old = planOf(3L, null, LocalDate.of(2025, 10, 21), LocalDate.of(2025, 12, 31));
        ReadingPlan luke = planOf(2L, "Luke", LocalDate.of(2027, 1, 4), LocalDate.of(2027, 1, 31));
        when(plans.findByActiveTrueOrderByStartDateDesc()).thenReturn(List.of(luke, psalms, old));

        assertThat(serviceOn(LocalDate.of(2027, 1, 10)).current(false)).contains(psalms);

        when(plans.findByActiveTrueOrderByStartDateDesc()).thenReturn(List.of(luke));
        assertThat(serviceOn(LocalDate.of(2027, 1, 10)).current(false)).isEmpty();
        assertThat(serviceOn(LocalDate.of(2027, 1, 10)).current(true)).contains(luke);
    }
}

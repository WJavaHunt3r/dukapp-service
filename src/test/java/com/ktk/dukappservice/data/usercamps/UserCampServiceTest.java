package com.ktk.dukappservice.data.usercamps;

import com.ktk.dukappservice.data.camps.Camp;
import com.ktk.dukappservice.data.camps.CampRepository;
import com.ktk.dukappservice.data.camps.CampService;
import com.ktk.dukappservice.data.seasons.Season;
import com.ktk.dukappservice.data.seasons.SeasonService;
import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.enums.Permission;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Camp registration and camp maintenance rules. */
class UserCampServiceTest {
    private final UserCampRepository userCamps = mock(UserCampRepository.class);
    private final CampRepository camps = mock(CampRepository.class);
    private final SeasonService seasons = mock(SeasonService.class);
    private final UserCampService service = new UserCampService(userCamps, camps);
    private final CampService campService = new CampService(camps, seasons, userCamps);
    private Camp camp;
    private Season season;

    @BeforeEach
    void setUp() {
        season = new Season();
        season.setId(9L);
        season.setSeasonYear(2027);
        camp = new Camp();
        camp.setId(5L);
        camp.setCampName("Summer");
        camp.setSeason(season);
        camp.setU18BrunstadFee(1);
        camp.setU18LocalFee(2);
        camp.setO18BrunstadFee(10);
        camp.setO18LocalFee(20);
        camp.setCampDate(LocalDate.of(2027, 7, 1));
        camp.setFinanceCheckDate(LocalDate.of(2027, 6, 1));
        when(camps.findById(5L)).thenReturn(Optional.of(camp));
        when(camps.existsById(5L)).thenReturn(true);
        when(camps.save(any(Camp.class))).thenAnswer(i -> i.getArgument(0));
        when(userCamps.save(any(UserCamp.class))).thenAnswer(i -> i.getArgument(0));
    }

    private static User user(Long id, boolean manager) {
        User user = spy(new User());
        user.setId(id);
        doReturn(manager).when(user).hasPermission(Permission.CAMP_MANAGE);
        return user;
    }

    private static void assertStatus(Throwable e, HttpStatus status) {
        assertThat(e).isInstanceOfSatisfying(ResponseStatusException.class, r -> assertThat(r.getStatusCode()).isEqualTo(status));
    }

    @Test
    void usersRegisterThemselvesAtTheCampFeeWhateverPriceTheySend() {
        User user = user(1L, false);

        UserCamp registered = service.register(user, user, 5L, 1, true);

        assertThat(registered.getPrice()).isEqualTo(30);
        assertThat(registered.isParticipates()).isTrue();
    }

    /** The goal contains the price of these registrations, so nobody changes them by hand. */
    @Test
    void lastSeasonsShortfallCantBeChangedByHand() {
        camp.setLeftover(true);
        User manager = user(1L, true);
        UserCamp owed = new UserCamp();
        owed.setUser(manager);
        owed.setCamp(camp);
        owed.setPrice(100);
        when(userCamps.findById(7L)).thenReturn(Optional.of(owed));

        assertStatus(catchThrowable(() -> service.register(manager, manager, 5L, null, true)), HttpStatus.CONFLICT);
        assertStatus(catchThrowable(() -> service.update(manager, 7L, null, 0, false)), HttpStatus.CONFLICT);
        assertStatus(catchThrowable(() -> service.delete(manager, 7L)), HttpStatus.CONFLICT);
        assertStatus(catchThrowable(() -> campService.update(5L, new Camp())), HttpStatus.CONFLICT);
        assertThat(owed.getPrice()).isEqualTo(100);
    }

    @Test
    void managersRegisterOthersWithACustomPrice() {
        UserCamp registered = service.register(user(1L, true), user(2L, false), 5L, 12345, true);
        assertThat(registered.getPrice()).isEqualTo(12345);
    }

    @Test
    void othersCantBeRegisteredWithoutPermissionAndDuplicatesAreRefused() {
        assertStatus(catchThrowable(() -> service.register(user(1L, false), user(2L, false), 5L, null, true)), HttpStatus.FORBIDDEN);
        when(userCamps.existsByUserAndCamp(any(), any())).thenReturn(true);
        assertStatus(catchThrowable(() -> service.register(user(1L, true), user(2L, false), 5L, null, true)), HttpStatus.CONFLICT);
        assertStatus(catchThrowable(() -> service.register(user(1L, true), user(2L, false), 6L, null, true)), HttpStatus.NOT_FOUND);
    }

    @Test
    void usersOnlyChangeWhetherTheyTakePart() {
        User user = user(1L, false);
        UserCamp existing = new UserCamp();
        existing.setUser(user);
        existing.setCamp(camp);
        existing.setPrice(30);
        when(userCamps.findById(7L)).thenReturn(Optional.of(existing));

        UserCamp updated = service.update(user, 7L, 5L, 0, true);

        assertThat(updated.getPrice()).isEqualTo(30);
        assertThat(updated.isParticipates()).isTrue();
        assertStatus(catchThrowable(() -> service.delete(user, 7L)), HttpStatus.FORBIDDEN);
        service.update(user(3L, true), 7L, 5L, 99, true);
        assertThat(existing.getPrice()).isEqualTo(99);
    }

    @Test
    void campsGetTheirSeasonByYearAndCantBeDeletedWithRegistrations() {
        Season byYear = new Season();
        byYear.setSeasonYear(2028);
        camp.setSeason(byYear);
        camp.setId(99L);
        Season created = new Season();
        created.setSeasonYear(2028);
        when(seasons.createSeasonForYear(2028)).thenReturn(created);

        Camp saved = campService.create(camp);

        assertThat(saved.getId()).isNull();
        assertThat(saved.getSeason()).isSameAs(created);

        camp.setCampDate(null);
        assertStatus(catchThrowable(() -> campService.update(5L, camp)), HttpStatus.BAD_REQUEST);

        when(userCamps.existsByCamp(camp)).thenReturn(true);
        assertStatus(catchThrowable(() -> campService.delete(5L)), HttpStatus.CONFLICT);
        when(userCamps.existsByCamp(camp)).thenReturn(false);
        campService.delete(5L);
        verify(camps).delete(camp);
    }
}

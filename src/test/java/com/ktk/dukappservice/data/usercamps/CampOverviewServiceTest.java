package com.ktk.dukappservice.data.usercamps;

import com.ktk.dukappservice.data.camps.Camp;
import com.ktk.dukappservice.data.camps.CampRepository;
import com.ktk.dukappservice.data.seasons.Season;
import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.dto.CampOverviewDto;
import com.ktk.dukappservice.enums.Permission;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** A user's camps of this and next year, with prices, and who may see them. */
class CampOverviewServiceTest {
    private final CampRepository camps = mock(CampRepository.class);
    private final UserCampRepository registrations = mock(UserCampRepository.class);
    private final CampOverviewService service = new CampOverviewService(camps, registrations, "Europe/Budapest");
    private final User user = user(1L, LocalDate.of(1990, 5, 5));
    private Camp easter;
    private Camp summer;

    @BeforeEach
    void setUp() {
        easter = camp(10L, "Easter", 2027, LocalDate.of(2027, 4, 1));
        summer = camp(11L, "Summer", 2027, LocalDate.of(2027, 7, 1));
        when(camps.findBySeasonYear(2026)).thenReturn(List.of());
        when(camps.findBySeasonYear(2027)).thenReturn(List.of(easter, summer));
        when(registrations.findByUserIdAndSeasonYears(eq(1L), any())).thenReturn(List.of());
    }

    private static User user(Long id, LocalDate birthDate) {
        User user = spy(new User());
        user.setId(id);
        user.setBirthDate(birthDate);
        user.setFirstname("Name");
        user.setLastname(String.valueOf(id));
        doReturn(false).when(user).hasPermission(any(Permission.class));
        return user;
    }

    private static Camp camp(Long id, String name, int year, LocalDate date) {
        Season season = new Season();
        season.setSeasonYear(year);
        Camp camp = new Camp();
        camp.setId(id);
        camp.setCampName(name);
        camp.setSeason(season);
        camp.setCampDate(date);
        camp.setFinanceCheckDate(date.minusMonths(1));
        camp.setU18BrunstadFee(100);
        camp.setU18LocalFee(50);
        camp.setO18BrunstadFee(1000);
        camp.setO18LocalFee(500);
        return camp;
    }

    private static UserCamp registration(Camp camp, User user, int price, boolean participates) {
        UserCamp uc = new UserCamp();
        uc.setId(camp.getId() * 100);
        uc.setCamp(camp);
        uc.setUser(user);
        uc.setPrice(price);
        uc.setParticipates(participates);
        return uc;
    }

    @Test
    void everyCampOfTheSeasonWithThePriceAndWhetherRegistered() {
        when(registrations.findByUserIdAndSeasonYears(eq(1L), any()))
                .thenReturn(List.of(registration(summer, user, 1200, true)));

        CampOverviewDto overview = service.overview(user, 2026);

        // This year has no camps: only next year is listed
        assertThat(overview.seasons()).hasSize(1);
        CampOverviewDto.Season season = overview.seasons().getFirst();
        assertThat(season.seasonYear()).isEqualTo(2027);
        assertThat(season.camps()).extracting(CampOverviewDto.CampEntry::campName).containsExactly("Easter", "Summer");
        CampOverviewDto.CampEntry notRegistered = season.camps().get(0);
        assertThat(notRegistered.registered()).isFalse();
        assertThat(notRegistered.price()).isEqualTo(1500);
        assertThat(notRegistered.userCampId()).isNull();
        CampOverviewDto.CampEntry registered = season.camps().get(1);
        assertThat(registered.registered()).isTrue();
        assertThat(registered.participates()).isTrue();
        assertThat(registered.price()).isEqualTo(1200);
        assertThat(registered.defaultPrice()).isEqualTo(1500);
        assertThat(season.total()).isEqualTo(1200);
        assertThat(season.count()).isEqualTo(1);
    }

    @Test
    void aRegistrationNotTakingPartIsNotCounted() {
        when(registrations.findByUserIdAndSeasonYears(eq(1L), any()))
                .thenReturn(List.of(registration(easter, user, 1500, false)));

        CampOverviewDto.Season season = service.overview(user, 2026).seasons().getFirst();

        assertThat(season.camps().getFirst().registered()).isTrue();
        assertThat(season.camps().getFirst().participates()).isFalse();
        assertThat(season.total()).isZero();
    }

    @Test
    void childrenPayTheU18Fees() {
        User child = user(2L, LocalDate.of(2015, 1, 1));
        when(registrations.findByUserIdAndSeasonYears(eq(2L), any())).thenReturn(List.of());

        CampOverviewDto.CampEntry entry = service.overview(child, 2026).seasons().getFirst().camps().getFirst();

        assertThat(entry.under18()).isTrue();
        assertThat(entry.price()).isEqualTo(150);
    }

    @Test
    void theUserTheirSpouseTheirParentsAndCampManagersMaySeeIt() {
        User child = user(2L, LocalDate.of(2015, 1, 1));
        child.setFamilyId(7L);
        user.setFamilyId(7L);
        User spouse = user(3L, LocalDate.of(1991, 1, 1));
        spouse.setSpouseId(1L);
        User stranger = user(4L, LocalDate.of(1980, 1, 1));
        User manager = user(5L, LocalDate.of(1980, 1, 1));
        doReturn(true).when(manager).hasPermission(Permission.CAMP_MANAGE);

        assertThat(CampOverviewService.canSee(user, user)).isTrue();
        assertThat(CampOverviewService.canSee(user, child)).isTrue();
        assertThat(CampOverviewService.canSee(spouse, user)).isTrue();
        assertThat(CampOverviewService.canSee(manager, user)).isTrue();
        assertThat(CampOverviewService.canSee(child, user)).isFalse();
        assertThat(CampOverviewService.canSee(stranger, user)).isFalse();

        Throwable thrown = catchThrowable(() -> service.overview(stranger, user));
        assertThat(((ResponseStatusException) thrown).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }
}

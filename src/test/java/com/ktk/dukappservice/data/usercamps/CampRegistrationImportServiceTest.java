package com.ktk.dukappservice.data.usercamps;

import com.ktk.dukappservice.data.camps.Camp;
import com.ktk.dukappservice.data.camps.CampRepository;
import com.ktk.dukappservice.data.seasons.Season;
import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.data.users.UserRepository;
import com.ktk.dukappservice.data.usercamps.CampRegistrationImportService.Result;
import com.ktk.dukappservice.data.usercamps.CampRegistrationImportService.Row;
import com.ktk.dukappservice.data.usercamps.CampRegistrationImportService.RowStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

class CampRegistrationImportServiceTest {
    private final UserRepository users = mock(UserRepository.class);
    private final CampRepository camps = mock(CampRepository.class);
    private final UserCampRepository userCamps = mock(UserCampRepository.class);
    private final CampRegistrationImportService service = new CampRegistrationImportService(users, camps, userCamps);
    private final List<Object[]> existing = new ArrayList<>();

    @BeforeEach
    void setUp() {
        Season season = new Season();
        season.setSeasonYear(2027);
        Camp camp = new Camp();
        camp.setId(5L);
        camp.setCampName("Påske");
        camp.setSeason(season);
        camp.setU18BrunstadFee(60000);
        camp.setU18LocalFee(40000);
        camp.setO18BrunstadFee(100000);
        camp.setO18LocalFee(60000);
        when(camps.findById(anyLong())).thenReturn(Optional.empty());
        when(camps.findById(5L)).thenReturn(Optional.of(camp));
        when(users.findByMyShareID(anyLong())).thenReturn(Optional.empty());
        when(users.findByMyShareID(100001L)).thenReturn(Optional.of(user(1L, LocalDate.of(1990, 5, 1))));
        // 17 on 1 January 2027, 18 later in the year: still the under-18 fee
        when(users.findByMyShareID(100002L)).thenReturn(Optional.of(user(2L, LocalDate.of(2009, 3, 1))));
        when(users.findByMyShareID(100003L)).thenReturn(Optional.of(user(3L, null)));
        when(userCamps.findUserAndCampIds(anyCollection())).thenReturn(existing);
    }

    private static User user(Long id, LocalDate birthDate) {
        User user = new User();
        user.setId(id);
        user.setFirstname("U");
        user.setLastname(String.valueOf(id));
        user.setBirthDate(birthDate);
        return user;
    }

    @Test
    void createsRegistrationsWithTheFeeOfTheAgeBandAndReportsTheRest() {
        existing.add(new Object[]{3L, 5L});
        String csv = """
                MyShareID;CampID
                100001;5
                100002 ; 5
                100003;5
                999999;5
                100001;77
                100001;5
                not;a row
                """;

        Result result = service.importCsv(csv, false);

        assertThat(result.rows()).extracting(Row::status).containsExactly(
                RowStatus.CREATE, RowStatus.CREATE, RowStatus.DUPLICATE, RowStatus.UNKNOWN_USER,
                RowStatus.UNKNOWN_CAMP, RowStatus.DUPLICATE, RowStatus.INVALID);
        assertThat(result.rows().get(0).price()).isEqualTo(160000);
        assertThat(result.rows().get(1).price()).isEqualTo(100000);
        assertThat(result.rows().get(1).under18()).isTrue();
        assertThat(result.rows().get(0).line()).isEqualTo(2);
        assertThat(result.created()).isEqualTo(2);
        assertThat(result.counts()).containsEntry(RowStatus.DUPLICATE, 2).containsEntry(RowStatus.INVALID, 1);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<UserCamp>> saved = ArgumentCaptor.forClass(List.class);
        verify(userCamps).saveAll(saved.capture());
        assertThat(saved.getValue()).hasSize(2).allMatch(UserCamp::isParticipates);
    }

    @Test
    void aDryRunWritesNothingAndUsersWithoutBirthDatePayTheAdultFee() {
        Result result = service.importCsv("100003,5", true);

        assertThat(result.rows()).singleElement().satisfies(row -> {
            assertThat(row.status()).isEqualTo(RowStatus.CREATE);
            assertThat(row.price()).isEqualTo(160000);
            assertThat(row.noBirthDate()).isTrue();
        });
        assertThat(result.created()).isZero();
        verify(userCamps, never()).saveAll(any());
    }

    @Test
    void parsesQuotedIds() {
        assertThat(CampRegistrationImportService.parseId(" \"123\" ")).isEqualTo(123L);
        assertThat(CampRegistrationImportService.parseId("12a")).isNull();
    }
}

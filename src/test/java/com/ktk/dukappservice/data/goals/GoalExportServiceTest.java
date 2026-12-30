package com.ktk.dukappservice.data.goals;

import com.ktk.dukappservice.data.users.User;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class GoalExportServiceTest {
    private final GoalRepository goals = mock(GoalRepository.class);
    private final GoalExportService service = new GoalExportService(goals, "Europe/Budapest");

    @Test
    void theFileIsLikeMyShareExample() {
        when(goals.findAllBySeasonYear(2027)).thenReturn(List.of(
                goal(300L, "Teszt", "Zita", LocalDate.of(2000, 12, 31), 260000),
                goal(100L, "Ács", "Éva", LocalDate.of(2000, 12, 30), 160000),
                goal(200L, "Teszt, ifj.", "Béla", null, 0)));

        GoalExportService.Export export = service.export(2027, LocalDate.of(2026, 12, 30));

        assertThat(export.csv()).isEqualTo("\uFEFF"
                + "PERSONID,AGE,LASTNAME,FIRSTNAME,CLUBID,TOTALPROPOSEDAMOUNT,DESCRIPTION,TARGETTYPEPRIORITY,CLUBSEASONID\n"
                + "100,26,Ács,Éva,3964,160000,,1,13\n"
                + "300,25,Teszt,Zita,3964,260000,,1,13\n"
                + "200,,\"Teszt, ifj.\",Béla,3964,0,,1,13\n");
        assertThat(export.fileName()).isEqualTo("clubtargetproposals_2027");
        assertThat(export.count()).isEqualTo(3);
        assertThat(export.withoutMyShareId()).isEmpty();
    }

    @Test
    void peopleMyShareDoesNotKnowAreLeftOutAndNamed() {
        when(goals.findAllBySeasonYear(2027)).thenReturn(List.of(
                goal(100L, "Teszt", "Anna", null, 1), goal(100001L, "Teszt", "Béla", null, 1), goal(null, "Teszt", "Cili", null, 1)));

        GoalExportService.Export export = service.export(2027, LocalDate.of(2026, 12, 30));

        assertThat(export.count()).isEqualTo(1);
        assertThat(export.csv()).doesNotContain("100001", "Cili");
        assertThat(export.withoutMyShareId()).hasSize(2);
    }

    private static Goal goal(Long myShareId, String lastname, String firstname, LocalDate birthDate, int amount) {
        User user = new User();
        user.setMyShareID(myShareId);
        user.setLastname(lastname);
        user.setFirstname(firstname);
        user.setBirthDate(birthDate);
        Goal goal = new Goal();
        goal.setUser(user);
        goal.setGoal(amount);
        return goal;
    }
}

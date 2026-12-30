package com.ktk.dukappservice.data.join;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class JoinRulesTest {

    @ParameterizedTest
    @CsvSource({
            "1996-12-31, ",     // already 30 when it starts
            "1997-01-01, UNG",  // turns 30 on the first day
            "1997-12-31, UNG",  // turns 30 on the last day of 2027
            "2008-12-31, UNG",  // 18 the day before it starts
            "2009-01-01, U18",  // turns 18 on the first day
            "2009-12-31, U18",  // turns 18 on the last day of 2027
            "2014-06-30, U18",  // 13 on 30 June 2027
            "2014-07-01, ",     // a day too young
    })
    void theBirthDateDecidesTheGroup(LocalDate birthDate, JoinGroup group) {
        assertThat(JoinRules.groupOf(birthDate).orElse(null)).isEqualTo(group);
    }

    @Test
    void withoutABirthDateThereIsNoGroup() {
        assertThat(JoinRules.groupOf(null)).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({
            "10, 9, true, 90, 9",
            "10, 8, false, 80, 9",
            "20, 18, true, 90, 18",
            "20, 17, false, 85, 18",
            "29, 26, false, 89, 27",      // 89.66 %, which rounds to 90
            "1000, 899, false, 89, 900",
            "1000, 900, true, 90, 900",
            "11, 10, true, 90, 10",
            "1, 1, true, 100, 1",
            "0, 0, false, 0, 0",          // nobody competes, nobody wins
    })
    void ninetyPercentIsComparedOnTheCounts(int count, int onTrack, boolean reached, int percentage, int needed) {
        assertThat(JoinRules.reached(count, onTrack)).isEqualTo(reached);
        assertThat(JoinRules.percentage(count, onTrack)).isEqualTo(percentage);
        assertThat(JoinRules.needed(count)).isEqualTo(needed);
        assertThat(JoinRules.meetsGoal(JoinGroup.U18, count, onTrack, false)).isEqualTo(reached);
    }

    @Test
    void ungAlsoNeedsAGreenSamvirk() {
        assertThat(JoinRules.meetsGoal(JoinGroup.UNG, 10, 10, false)).isFalse();
        assertThat(JoinRules.meetsGoal(JoinGroup.UNG, 10, 9, true)).isTrue();
        assertThat(JoinRules.meetsGoal(JoinGroup.UNG, 10, 8, true)).isFalse();
    }
}

package com.ktk.dukappservice.data.goals;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The goals-from-camps answer as the controller writes it. */
class CampGoalPlanJsonTest {
    @Test
    void thePlanIsWrittenAsJson() {
        var plan = CampGoalService.Plan.of(2027, false, List.of(
                new CampGoalService.GoalChange(1L, "Kiss Anna", 100001L, null, 160000, 1, CampGoalService.Action.CREATE)));
        String json = JsonMapper.builder().build().writeValueAsString(plan);
        assertThat(json).contains("\"seasonYear\":2027").contains("\"CREATE\":1");
    }
}

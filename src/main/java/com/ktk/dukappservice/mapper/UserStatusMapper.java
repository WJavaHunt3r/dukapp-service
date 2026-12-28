package com.ktk.dukappservice.mapper;

import com.ktk.dukappservice.data.goals.GoalService;
import com.ktk.dukappservice.data.paceuserround.RoundStatusCalculator;
import com.ktk.dukappservice.data.rounds.Round;
import com.ktk.dukappservice.data.userstatus.StatusTotals;
import com.ktk.dukappservice.data.userstatus.UserStatus;
import com.ktk.dukappservice.data.userstatus.UserStatusService;
import com.ktk.dukappservice.dto.UserStatusDto;
import org.springframework.stereotype.Service;

@Service
public class UserStatusMapper {

    private final UserStatusService userStatusService;
    private final GoalService goalService;

    public UserStatusMapper(UserStatusService userStatusService, GoalService goalService) {
        this.goalService = goalService;
        this.userStatusService = userStatusService;
    }

    public UserStatusDto entityToDto(UserStatus entity, Round round) {

        UserStatusDto dto = new UserStatusDto();

        dto.setId(entity.getId());
        dto.setUserId(entity.getUser().getId());
        dto.setStatus(entity.getStatus());
        dto.setGoal(entity.getGoal());
        dto.setTransition(entity.getTransition());
        dto.setTransactions(entity.getTransactions());
        // In the current round's season, a round goal above 100 % counts as 100 % for users without a goal for next
        // season (as in the round, RoundStatusCalculator.goalPercentage)
        int seasonYear = entity.getSeason().getSeasonYear();
        boolean noNextGoal = round.getSeason() != null && round.getSeason().getSeasonYear() == seasonYear
                && (round.getMyShareGoal() > 100 || round.getLocalMyShareGoal() > 100)
                && goalService.withoutNextSeasonGoal(entity.getUser().getId(), seasonYear);
        double myShareGoal = RoundStatusCalculator.goalPercentage(round.getMyShareGoal(), noNextGoal);
        double localMyShareGoal = RoundStatusCalculator.goalPercentage(round.getLocalMyShareGoal(), noNextGoal);
        dto.setOnTrack(entity.getStatus() * 100 >= myShareGoal);
        dto.setLocalOnTrack(entity.getStatus() * 100 >= localMyShareGoal);
        dto.setName(entity.getUser().getFullName());
        dto.setSeasonYear(entity.getSeason().getSeasonYear());
        StatusTotals totals = userStatusService.getStatusTotals(entity);
        double roundGoal = myShareGoal / 100 * totals.goal();
        double localRoundGoal = localMyShareGoal / 100 * totals.goal();
        int toOnTrack = (int) roundGoal - totals.transactions();
        int toLocalOnTrack = (int) localRoundGoal - totals.transactions();
        dto.setToOnTrack(Math.max(toOnTrack, 0));
        dto.setToLocalOnTrack(Math.max(toLocalOnTrack, 0));
        dto.setRoundNumber(round.getRoundNumber());
        dto.setRoundEndDate(round.getEndDateTime() == null ? null : round.getEndDateTime().toLocalDate());
        dto.setRoundGoalPercent(localMyShareGoal);
        dto.setRoundGoalCredit((int) localRoundGoal);
        dto.setTotalGoal(totals.goal());
        dto.setTotalTransactions(totals.transactions());
        dto.setSharedWithSpouse(totals.goal() != entity.getGoal() || totals.transactions() != entity.getTransactions());
        return dto;
    }

}

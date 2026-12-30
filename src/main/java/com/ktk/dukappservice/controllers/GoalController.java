package com.ktk.dukappservice.controllers;

import com.ktk.dukappservice.data.goals.CampGoalService;
import com.ktk.dukappservice.data.goals.Goal;
import com.ktk.dukappservice.data.rounds.Round;
import com.ktk.dukappservice.data.rounds.RoundService;
import org.springframework.web.server.ResponseStatusException;
import com.ktk.dukappservice.data.goals.GoalExportService;
import com.ktk.dukappservice.data.goals.GoalService;
import com.ktk.dukappservice.data.paceuserround.PaceUserRoundService;
import com.ktk.dukappservice.data.seasons.Season;
import com.ktk.dukappservice.data.seasons.SeasonService;
import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.data.users.UserService;
import com.ktk.dukappservice.data.userstatus.UserStatus;
import com.ktk.dukappservice.data.userstatus.UserStatusService;
import com.ktk.dukappservice.dto.GoalDto;
import com.ktk.dukappservice.mapper.GoalMapper;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.util.Optional;

@RestController
@RequestMapping("/api/goal")
public class GoalController {

    private final GoalService goalService;
    private final UserService userService;
    private final SeasonService seasonService;
    private final GoalMapper goalMapper;
    private final PaceUserRoundService userRoundService;
    private final UserStatusService userStatusService;
    private final CampGoalService campGoalService;
    private final RoundService roundService;
    private final GoalExportService goalExportService;

    public GoalController(GoalService goalService, UserService userService, SeasonService seasonService, GoalMapper goalMapper, PaceUserRoundService userRoundService, UserStatusService userStatusService,
                          CampGoalService campGoalService, RoundService roundService, GoalExportService goalExportService) {
        this.goalExportService = goalExportService;
        this.campGoalService = campGoalService;
        this.roundService = roundService;
        this.goalService = goalService;
        this.userService = userService;
        this.seasonService = seasonService;
        this.goalMapper = goalMapper;
        this.userRoundService = userRoundService;
        this.userStatusService = userStatusService;
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> getGoalById(@PathVariable Long id) {
        Optional<Goal> goal = goalService.findById(id);
        if (goal.isEmpty()) {
            return ResponseEntity.status(404).body("No goal found with id: " + goal);
        }
        return ResponseEntity.status(200).body(goalMapper.entityToDto(goal.get()));
    }

    @GetMapping()
    public ResponseEntity<?> getAllGoals(@RequestParam(value = "seasonYear", required = false) Integer seasonYear,
                                         @RequestParam(value = "userId", required = false) Long userId,
                                         Pageable pageable) {
        Page<Goal> goals = goalService.fetchByQuery(seasonYear, userId, pageable);
        return ResponseEntity.status(200).body(goals.map(goalMapper::entityToDto));
    }

    @PostMapping()
    @PreAuthorize("hasAuthority('GOAL_MANAGE')")
    public ResponseEntity<?> saveGoal(@Valid @RequestBody GoalDto goalDto) {
        Optional<User> user = userService.findById(goalDto.getUserId());
        if (user.isEmpty() || !goalService.fetchByQuery(goalDto.getSeasonYear(), goalDto.getUserId(), null).isEmpty()) {
            return ResponseEntity.status(404).body("No user found with id: " + goalDto.getUserId() + ". Or User already has a goal.");
        }
        Optional<Season> season = seasonService.findBySeasonYear(goalDto.getSeasonYear());
        if (season.isEmpty()) {
            return ResponseEntity.status(404).body("No Season found with the year: " + goalDto.getSeasonYear());
        }
        Goal goal = new Goal();
        goal.setUser(user.get());
        goal.setSeason(season.get());
        Goal goalEntity  = goalService.save(goalMapper.dtoToEntity(goalDto, goal));
        userStatusService.createUserStatus(user.get(), goalDto.getGoal(), season.get());
        Round currentRound = roundService.getCurrentRound();
        if (currentRound != null && currentRound.getSeason().getSeasonYear().equals(season.get().getSeasonYear())) {
            userRoundService.createPaceUserRound(user.get());
        } else if (currentRound != null) {
            // Next season's goal decides whether the user counts as on track in the current round
            userRoundService.calculateUserRoundStatus(currentRound, user.get());
        }


        return ResponseEntity.status(200).body(goalMapper.entityToDto(goalEntity));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('GOAL_MANAGE')")
    public ResponseEntity<?> editGoal(@Valid @RequestBody GoalDto goalDto, @PathVariable Long id) {
        Optional<Goal> goal = goalService.findById(id);
        if (goal.isEmpty() || !goalDto.getId().equals(id)) {
            return ResponseEntity.status(404).body("Goal not found with id: " + id);
        }

        Goal entity = goalService.save(goalMapper.dtoToEntity(goalDto, goal.get()));
        if (userStatusService.findByUserIdAndSeason(entity.getUser().getId(), entity.getSeason().getSeasonYear()).isPresent()) {
            userStatusService.calculateUserStatus(entity.getUser(), entity.getSeason());
        } else {
            userStatusService.createUserStatus(entity.getUser(), entity.getGoal(), entity.getSeason());
        }
        userRoundService.calculateUserRoundStatus(entity.getUser());
        return ResponseEntity.status(200).body(goalMapper.entityToDto(entity));
    }

    /** The season's goals as MyShare's import file ({@link GoalExportService}). */
    @GetMapping("/export")
    @PreAuthorize("hasAuthority('GOAL_MANAGE')")
    public ResponseEntity<?> exportGoals(@RequestParam("seasonYear") Integer seasonYear) {
        return ResponseEntity.status(200).body(goalExportService.export(seasonYear));
    }

    /** What {@link #applyGoalsFromCamps} would do for a season's camp registrations; writes nothing. */
    @GetMapping("/from-camps")
    @PreAuthorize("hasAuthority('GOAL_MANAGE')")
    public ResponseEntity<?> previewGoalsFromCamps(@RequestParam("seasonYear") Integer seasonYear) {
        return ResponseEntity.status(200).body(campGoalService.plan(seasonYear));
    }

    /** Creates / updates the season's goals from its camp registrations ({@link CampGoalService}). */
    @PostMapping("/from-camps")
    @PreAuthorize("hasAuthority('GOAL_MANAGE')")
    public ResponseEntity<?> applyGoalsFromCamps(@RequestParam("seasonYear") Integer seasonYear) {
        return ResponseEntity.status(200).body(campGoalService.apply(seasonYear));
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<String> handleStatus(ResponseStatusException e) {
        return ResponseEntity.status(e.getStatusCode()).body(e.getReason());
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('GOAL_MANAGE')")
    public ResponseEntity<?> deleteGoal(@PathVariable Long id) {
        if (goalService.existsById(id)) {
            Optional<Goal> g = goalService.findById(id);
            Optional<UserStatus> us = userStatusService.findByUserIdAndSeason(g.get().getUser().getId(), g.get().getSeason().getSeasonYear());
            us.ifPresent(u -> userStatusService.deleteById(u.getId()));
//            userRoundService.deleteByUserAndSeason(g.get().getUser(), g.get().getSeason());
            goalService.deleteById(id);
            // Without a status the season's carry-over item goes; next season's carry-over changes with the goal
            userStatusService.calculateUserStatus(g.get().getUser(), g.get().getSeason());
            Round currentRound = roundService.getCurrentRound();
            if (currentRound != null) {
                userRoundService.calculateUserRoundStatus(currentRound, g.get().getUser());
            }
            return ResponseEntity.status(200).body("Delete successful");
        }
        return ResponseEntity.status(403).body("No goal found with id:" + id);

    }

}

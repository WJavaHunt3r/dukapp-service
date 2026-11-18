package com.ktk.dukappservice.controllers;

import com.ktk.dukappservice.data.activity.Activity;
import com.ktk.dukappservice.data.activity.ActivityService;
import com.ktk.dukappservice.data.activity.ActivityTeamsSender;
import com.ktk.dukappservice.data.activityitems.ActivityItemService;
import com.ktk.dukappservice.data.jobs.JobService;
import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.data.users.UserService;
import com.ktk.dukappservice.dto.ActivityDto;
import com.ktk.dukappservice.enums.Permission;
import com.ktk.dukappservice.mapper.ActivityMapper;
import com.ktk.dukappservice.service.microsoft.MicrosoftService;
import com.microsoft.graph.models.odataerrors.ODataError;
import jakarta.validation.Valid;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.util.Optional;

@RestController
@RequestMapping("/api/activity")
public class ActivityController {

    private final ActivityService activityService;
    private final UserService userService;
    private final ActivityMapper activityMapper;
    private final ActivityItemService activityItemService;
    private final MicrosoftService microsoftService;
    private final JobService jobService;
    private final ActivityTeamsSender activityTeamsSender;

    public ActivityController(ActivityService activityService, UserService userService, ActivityMapper activityMapper, ActivityItemService activityItemService, MicrosoftService microsoftService, JobService jobService, ActivityTeamsSender activityTeamsSender) {
        this.activityService = activityService;
        this.userService = userService;
        this.activityMapper = activityMapper;
        this.activityItemService = activityItemService;
        this.microsoftService = microsoftService;
        this.jobService = jobService;
        this.activityTeamsSender = activityTeamsSender;
    }

    @GetMapping()
    public ResponseEntity<?> getActivities(@RequestParam(value = "responsibleId", required = false) Long responsibleId,
                                           @RequestParam(value = "employerId", required = false) Long employerId,
                                           @RequestParam(value = "registeredInApp", required = false) Boolean registeredInApp,
                                           @RequestParam(value = "registeredInMyShare", required = false) Boolean registeredInMyShare,
                                           @RequestParam(value = "createUserId", required = false) Long createUserId,
                                           @RequestParam(value = "referenceDate", required = false) String referenceMonth,
                                           @RequestParam(value = "searchText", required = false) String searchText, Pageable pageable) {
        return ResponseEntity.status(200).body(activityService.fetchByQuery(responsibleId, employerId, registeredInApp, registeredInMyShare, createUserId, referenceMonth, searchText, pageable).map((activityMapper::entityToDto)));
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> getActivity(@PathVariable Long id) {
        var activity = activityService.findById(id);
        if (activity.isEmpty()) {
            return ResponseEntity.status(404).body("No activity with id: " + id);
        }
        return ResponseEntity.status(200).body(activityMapper.entityToDto(activity.get()));
    }

    @PostMapping()
    public ResponseEntity<?> postActivity(@Valid @RequestBody ActivityDto activity, @AuthenticationPrincipal UserDetails userDetails) {
        Optional<User> createUser = userService.findByUsername(userDetails.getUsername());
        if (createUser.isEmpty()) {
            return ResponseEntity.status(400).body("No user with id:" + activity.getCreateUserId());
        }
        Optional<User> employer = userService.findById(activity.getEmployerId());
        if (employer.isEmpty()) {
            return ResponseEntity.status(400).body("No user with id:" + activity.getEmployerId());
        }
        Optional<User> responsibleUser = userService.findById(activity.getResponsibleId());
        if (responsibleUser.isEmpty()) {
            return ResponseEntity.status(400).body("No user with id:" + activity.getResponsibleId());
        }
        Activity entity = new Activity();
        entity.setCreateUser(createUser.get());
        entity.setResponsible(responsibleUser.get());
        entity.setEmployer(employer.get());
        return ResponseEntity.status(200).body(activityMapper.entityToDto(activityService.save(activityMapper.dtoToEntity(activity, entity))));
    }

    @PutMapping("/{id}")
    public ResponseEntity<?> putActivity(@Valid @RequestBody ActivityDto activityDto, @PathVariable Long id, @AuthenticationPrincipal UserDetails userDetails) {
        User user = userService.getCurrentUser(userDetails);
        Optional<Activity> activity = activityService.findById(id);
        if (activity.isEmpty() || !activityDto.getId().equals(id)) {
            return ResponseEntity.status(400).body("Invalid activityId");
        }
        if (!activity.get().getCreateUser().getId().equals(user.getId()) && !user.hasPermission(Permission.ACTIVITY_MANAGE_ALL)) {
            return ResponseEntity.status(403).body("Permission denied!");
        }
        return ResponseEntity.status(200).body(activityMapper.entityToDto(activityService.save(activityMapper.dtoToEntity(activityDto, activity.get()))));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<?> deleteActivity(@PathVariable Long id, @AuthenticationPrincipal UserDetails userDetails) {
        User user = userService.getCurrentUser(userDetails);
        Optional<Activity> item = activityService.findById(id);
        if (item.isPresent()) {
            if (!item.get().getCreateUser().getId().equals(user.getId()) && !user.hasPermission(Permission.ACTIVITY_MANAGE_ALL)) {
                return ResponseEntity.status(403).body("Permission denied!");
            }
            if (item.get().isRegisteredInApp() || item.get().isRegisteredInMyShare()) {
                return ResponseEntity.status(400).body("Activity already registered. Can't modify.");
            }
            // A job completed into this activity goes back to open instead of blocking the delete
            jobService.releaseActivity(id);
            activityItemService.deleteByActivityId(item.get().getId());
            activityService.deleteById(id);
            return ResponseEntity.status(200).body("Delete successful");
        }

        return ResponseEntity.status(404).body("No activity found with id:" + id);

    }

    @PostMapping("/{id}/register")
    @PreAuthorize("hasAuthority('ACTIVITY_REGISTER')")
    public ResponseEntity<?> registerActivity(@PathVariable Long id, @AuthenticationPrincipal UserDetails userDetails) {
        User user = userService.getCurrentUser(userDetails);
        Optional<Activity> activity = activityService.findById(id);
        if (activity.isEmpty()) {
            return ResponseEntity.status(400).body("No activity with id:" + id);
        }
        if (activity.get().isRegisteredInApp()) {
            return ResponseEntity.status(400).body("Activity already registered!");
        }

        Long transactionId = null;
        try {
            transactionId = activityService.registerActivity(activity.get(), user);
        } catch (Exception e) {
            activityService.rollbackTransactions(transactionId);
            return ResponseEntity.status(500).body(e.toString());
        }
        activityService.save(activity.get());
        // SharePoint, the worksheet and the employer's e-mail after the answer (several Microsoft calls in a row)
        activityTeamsSender.sendLater(id);

        return ResponseEntity.status(200).body("Registration successful");
    }

    @PostMapping("/{id}/registerInTeams")
    @PreAuthorize("hasAuthority('ACTIVITY_REGISTER')")
    public ResponseEntity<?> registerActivityInTeams(@PathVariable Long id) {
        Optional<Activity> activity = activityService.findById(id);
        if (activity.isEmpty()) {
            return ResponseEntity.status(400).body("No activity with id:" + id);
        }
        if (activity.get().isRegisteredInTeams()) {
            return ResponseEntity.status(400).body("Activity already registered!");
        }
        // not while the background send after the registration runs, or the list item would be created twice
        if (!activityTeamsSender.claim(id)) {
            return ResponseEntity.status(409).body("The activity is being sent to Teams right now.");
        }

        try {
            // read again under the claim: a background send may have finished since the check above
            Activity current = activityService.findById(id).orElseThrow();
            if (current.isRegisteredInTeams()) {
                return ResponseEntity.status(400).body("Activity already registered!");
            }
            microsoftService.sendActivityToSharePointListItem(current);
            current.setRegisteredInTeams(true);
            activityService.save(current);

            return ResponseEntity.status(200).body("Successfully registered in Teams");
        } catch (ODataError e) {
            return ResponseEntity.status(500).body(MicrosoftService.graphReason(e));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(e.toString());
        } finally {
            activityTeamsSender.release(id);
        }
    }

}

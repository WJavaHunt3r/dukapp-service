package com.ktk.dukappservice.controllers;

import com.ktk.dukappservice.data.camps.Camp;
import com.ktk.dukappservice.data.camps.CampService;
import com.ktk.dukappservice.data.seasons.Season;
import com.ktk.dukappservice.data.seasons.SeasonService;
import com.ktk.dukappservice.data.usercamps.CampOverviewService;
import com.ktk.dukappservice.data.usercamps.CampRegistrationImportService;
import com.ktk.dukappservice.data.usercamps.UserCamp;
import com.ktk.dukappservice.data.usercamps.UserCampService;
import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.data.users.UserService;
import com.ktk.dukappservice.dto.UserCampDto;
import com.ktk.dukappservice.enums.Permission;
import com.ktk.dukappservice.mapper.UserCampMapper;
import org.springframework.http.ResponseEntity;
import org.springframework.lang.Nullable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;

import org.springframework.web.server.ResponseStatusException;
import java.util.Optional;

@Controller
@RequestMapping("/api/userCamp")
public class UserCampController {
    private final UserCampService userCampService;
    private final UserService userService;
    private final UserCampMapper userCampMapper;
    private final CampService campService;
    private final SeasonService seasonService;
    private final CampRegistrationImportService importService;
    private final CampOverviewService overviewService;

    public UserCampController(UserCampService userCampService, UserService userService, UserCampMapper userCampMapper, CampService campService, SeasonService seasonService,
                              CampRegistrationImportService importService, CampOverviewService overviewService) {
        this.importService = importService;
        this.overviewService = overviewService;
        this.userCampService = userCampService;
        this.userService = userService;
        this.userCampMapper = userCampMapper;
        this.campService = campService;
        this.seasonService = seasonService;
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<String> handleStatus(ResponseStatusException e) {
        return ResponseEntity.status(e.getStatusCode()).body(e.getReason());
    }

    /** Everyone's registrations for {@code CAMP_MANAGE}; others only their own ({@code userId} = themselves). */
    @GetMapping()
    public ResponseEntity<?> getUserCamps(@AuthenticationPrincipal UserDetails userDetails,
                                       @Nullable @RequestParam("userId") Long userId,
                                       @Nullable @RequestParam("campId") Long campId,
                                       @Nullable @RequestParam("seasonYear") Integer seasonYear,
                                       @Nullable @RequestParam("participates") Boolean participates) {
        User currentUser = userService.getCurrentUser(userDetails);
        if (!currentUser.hasPermission(Permission.CAMP_MANAGE) && !currentUser.getId().equals(userId)) {
            return ResponseEntity.status(403).body("Permission denied!");
        }
        Optional<User> user = Optional.empty();
        Optional<Camp> camp = Optional.empty();
        Optional<Season> season = Optional.empty();
        if (userId != null) {
            user = userService.findById(userId);
            if (user.isEmpty()) {
                return ResponseEntity.status(404).body("No user with id: " + userId);
            }
        }

        if (campId != null) {
            camp = campService.findById(campId);
            if (camp.isEmpty()) {
                return ResponseEntity.status(404).body("No camp with id: " + campId);
            }
        }

        if (seasonYear != null) {
            season = seasonService.findBySeasonYear(seasonYear);
            if (season.isEmpty()) {
                return ResponseEntity.status(404).body("No season with year: " + seasonYear);
            }
        }

        return ResponseEntity.status(200).body(userCampService.fetchByQuery(user.orElse(null), camp.orElse(null), season.orElse(null), participates).stream().map(userCampMapper::entityToDto));
    }

    /**
     * The camps of this year and next year with the user's price and registration ({@link CampOverviewService});
     * {@code userId} defaults to the caller. Their own, their spouse's, their children's, or anybody's with CAMP_MANAGE.
     */
    @GetMapping("/overview")
    public ResponseEntity<?> getOverview(@AuthenticationPrincipal UserDetails userDetails,
                                         @Nullable @RequestParam(value = "userId", required = false) Long userId) {
        User currentUser = userService.getCurrentUser(userDetails);
        User user = userId == null ? currentUser : userService.findById(userId)
                .orElseThrow(() -> new ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND, "No user with id: " + userId));
        return ResponseEntity.ok(overviewService.overview(currentUser, user));
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> getUserCamp(@PathVariable Long id, @AuthenticationPrincipal UserDetails userDetails) {
        var userCamp = userCampService.findById(id);
        if (userCamp.isEmpty()) {
            return ResponseEntity.status(404).body("No userCamp with id: " + id);
        }
        User currentUser = userService.getCurrentUser(userDetails);
        if (!currentUser.hasPermission(Permission.CAMP_MANAGE) && !currentUser.getId().equals(userCamp.get().getUser().getId())) {
            return ResponseEntity.status(403).body("Permission denied!");
        }
        return ResponseEntity.status(200).body(userCampMapper.entityToDto(userCamp.get()));
    }

    @GetMapping("/user/{userId}")
    public ResponseEntity<?> getUserCampByUser(@PathVariable Long userId, @AuthenticationPrincipal UserDetails userDetails) {
        User currentUser = userService.getCurrentUser(userDetails);
        if (!currentUser.hasPermission(Permission.CAMP_MANAGE) && !currentUser.getId().equals(userId)) {
            return ResponseEntity.status(403).body("Permission denied!");
        }
        var user = userService.findById(userId);
        if (user.isEmpty()) {
            return ResponseEntity.status(404).body("No user with id: " + userId);
        }
        var userCamp = userCampService.findAllByUser(user.get());

        return ResponseEntity.status(200).body(userCamp.stream().map(userCampMapper::entityToDto));
    }

    @PostMapping()
    public ResponseEntity<?> postUserCamp(@RequestBody UserCampDto userCamp, @AuthenticationPrincipal UserDetails userDetails) {
        User currentUser = userService.getCurrentUser(userDetails);
        Long targetUserId = userCamp.getUser() == null ? null : userCamp.getUser().getId();
        Optional<User> user = targetUserId == null ? Optional.empty() : userService.findById(targetUserId);
        if (user.isEmpty()) {
            return ResponseEntity.status(404).body("No user found with id: " + targetUserId);
        }
        UserCamp created = userCampService.register(currentUser, user.get(), campId(userCamp), userCamp.getPrice(), userCamp.isParticipates());
        return ResponseEntity.status(200).body(userCampMapper.entityToDto(created));
    }

    @PutMapping("/{userCampId}")
    public ResponseEntity<?> putUserCamp(@RequestBody UserCampDto userCampDto, @PathVariable Long userCampId, @AuthenticationPrincipal UserDetails userDetails) {
        User currentUser = userService.getCurrentUser(userDetails);
        if (userCampDto.getId() != null && !userCampDto.getId().equals(userCampId)) {
            return ResponseEntity.status(400).body("Invalid userCampId");
        }
        UserCamp updated = userCampService.update(currentUser, userCampId, campId(userCampDto), userCampDto.getPrice(), userCampDto.isParticipates());
        return ResponseEntity.status(200).body(userCampMapper.entityToDto(updated));
    }

    @DeleteMapping("/{userCampId}")
    public ResponseEntity<?> deleteUserCamp(@PathVariable Long userCampId, @AuthenticationPrincipal UserDetails userDetails) {
        userCampService.delete(userService.getCurrentUser(userDetails), userCampId);
        return ResponseEntity.status(200).body("Delete successful");
    }

    /**
     * Creates registrations from a CSV of {@code myShareId, campId} rows ({@link CampRegistrationImportService}).
     * {@code dryRun} (default true) only answers what would happen.
     */
    @PostMapping("/import")
    @PreAuthorize("hasAuthority('CAMP_MANAGE')")
    public ResponseEntity<?> importUserCamps(@RequestBody CampRegistrationImportRequest request) {
        return ResponseEntity.status(200).body(importService.importCsv(request.csv(), request.dryRun() == null || request.dryRun()));
    }

    public record CampRegistrationImportRequest(String csv, Boolean dryRun) {
    }

    private static Long campId(UserCampDto dto) {
        return dto.getCamp() == null ? null : dto.getCamp().getId();
    }
}

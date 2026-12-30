package com.ktk.dukappservice.controllers;

import com.ktk.dukappservice.data.join.JoinService;
import com.ktk.dukappservice.data.users.UserService;
import com.ktk.dukappservice.dto.JoinAdminDto;
import com.ktk.dukappservice.dto.JoinDto;
import com.ktk.dukappservice.dto.JoinResultDto;
import com.ktk.dukappservice.dto.JoinWinnerDto;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;

/** The JOIN competition (U18 against UNG): group totals for its church, the settings for {@code SEASON_MANAGE}. */
@RestController
@RequestMapping("/api/join")
public class JoinController {
    private final JoinService joinService;
    private final UserService userService;

    public JoinController(JoinService joinService, UserService userService) {
        this.joinService = joinService;
        this.userService = userService;
    }

    public record EndDateRequest(@NotNull LocalDate endDate) {
    }

    public record SamvirkRequest(@NotNull Boolean green) {
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<String> handleStatus(ResponseStatusException e) {
        return ResponseEntity.status(e.getStatusCode()).body(e.getReason());
    }

    @GetMapping
    public JoinDto get(@AuthenticationPrincipal UserDetails userDetails) {
        if (!JoinService.canSee(userService.getCurrentUser(userDetails))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Permission denied!");
        }
        return joinService.get();
    }

    @GetMapping("/admin")
    @PreAuthorize("hasAuthority('SEASON_MANAGE')")
    public JoinAdminDto getForAdmin() {
        return joinService.getForAdmin();
    }

    @PutMapping("/admin/end-date")
    @PreAuthorize("hasAuthority('SEASON_MANAGE')")
    public JoinAdminDto setEndDate(@Valid @RequestBody EndDateRequest request) {
        joinService.setEndDate(request.endDate());
        return joinService.getForAdmin();
    }

    @PutMapping("/admin/months/{month}/samvirk")
    @PreAuthorize("hasAuthority('SEASON_MANAGE')")
    public JoinAdminDto setSamvirk(@PathVariable int month, @Valid @RequestBody SamvirkRequest request) {
        joinService.setSamvirk(month, request.green());
        return joinService.getForAdmin();
    }

    @PostMapping("/admin/months/{month}/recalculate")
    @PreAuthorize("hasAuthority('SEASON_MANAGE')")
    public JoinAdminDto recalculate(@PathVariable int month) {
        joinService.recalculate(month);
        return joinService.getForAdmin();
    }

    @PutMapping("/admin/months/{month}/result")
    @PreAuthorize("hasAuthority('SEASON_MANAGE')")
    public JoinAdminDto correct(@PathVariable int month, @Valid @RequestBody JoinResultDto result) {
        joinService.correct(month, result);
        return joinService.getForAdmin();
    }

    @PutMapping("/admin/months/{month}/winner")
    @PreAuthorize("hasAuthority('SEASON_MANAGE')")
    public JoinAdminDto setWinner(@PathVariable int month, @Valid @RequestBody JoinWinnerDto request) {
        joinService.setWinner(month, request.winner());
        return joinService.getForAdmin();
    }
}

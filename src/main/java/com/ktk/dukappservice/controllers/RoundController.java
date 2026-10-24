package com.ktk.dukappservice.controllers;

import com.ktk.dukappservice.data.rounds.Round;
import com.ktk.dukappservice.data.rounds.RoundService;
import com.ktk.dukappservice.dto.RoundEditDto;
import jakarta.validation.Valid;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;


@RestController
@RequestMapping("/api/round")
public class RoundController {
    private final RoundService roundService;

    public RoundController(RoundService roundService) {
        this.roundService = roundService;
    }

    @GetMapping()
    public ResponseEntity<?> getRounds(@RequestParam(value = "seasonYear", required = false) Integer seasonYear,
                                       @RequestParam(value = "activeRound", required = false) Boolean activeRounds, Pageable pageable) {
        return ResponseEntity.status(200).body(roundService.fetchByQuery(seasonYear, activeRounds, pageable));
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> getRound(@PathVariable Long id) {
        var round = roundService.findById(id);
        if (round.isEmpty()) {
            return ResponseEntity.status(404).body("No round with id: " + id);
        }
        return ResponseEntity.status(200).body(round.get());
    }

    @PostMapping()
    @PreAuthorize("hasAuthority('SEASON_MANAGE')")
    public ResponseEntity<?> postRound(@Valid @RequestBody RoundEditDto dto) {
        try {
            Round round = roundService.create(dto);
            return ResponseEntity.ok(round);
        } catch (ResponseStatusException e) {
            return ResponseEntity.status(e.getStatusCode()).body(e.getReason());
        }
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('SEASON_MANAGE')")
    public ResponseEntity<?> putRound(@Valid @RequestBody RoundEditDto dto, @PathVariable Long id) {
        try {
            Round round = roundService.update(id, dto);
            return ResponseEntity.ok(round);
        } catch (ResponseStatusException e) {
            return ResponseEntity.status(e.getStatusCode()).body(e.getReason());
        }
    }

    @GetMapping("/currentRound")
    public ResponseEntity getCurrentRound() {
        return ResponseEntity.status(200).body(roundService.getCurrentRound());
    }
}

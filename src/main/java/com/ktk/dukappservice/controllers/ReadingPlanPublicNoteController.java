package com.ktk.dukappservice.controllers;

import com.ktk.dukappservice.data.readingplan.ReadingPlanPublicNoteService;
import com.ktk.dukappservice.data.users.UserService;
import com.ktk.dukappservice.dto.ReadingPlanPublicNoteRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;
import java.util.function.Supplier;

/**
 * Public notes on the reading plan's items (psalms), for the church members taking part: read, write, edit and delete
 * your own, report others'. READING_PLAN_MANAGE moderates: sees hidden notes and report counts, lists the reported
 * notes, hides and deletes. Errors are plain-text bodies.
 */
@RestController
@RequestMapping("/api/reading-plan/{planId}/public-notes")
@PreAuthorize("hasAnyAuthority('READING_PLAN', 'READING_PLAN_MANAGE')")
public class ReadingPlanPublicNoteController {
    private final ReadingPlanPublicNoteService service;
    private final UserService userService;

    public ReadingPlanPublicNoteController(ReadingPlanPublicNoteService service, UserService userService) {
        this.service = service;
        this.userService = userService;
    }

    private static boolean manager(UserDetails userDetails) {
        return userDetails.getAuthorities().stream().anyMatch(a -> "READING_PLAN_MANAGE".equals(a.getAuthority()));
    }

    private static ResponseEntity<?> answer(Supplier<?> call) {
        try {
            return ResponseEntity.ok(call.get());
        } catch (ResponseStatusException e) {
            return ResponseEntity.status(e.getStatusCode()).body(e.getReason());
        }
    }

    /** The notes on one item (the psalm's number). */
    @GetMapping
    public ResponseEntity<?> forItem(@PathVariable Long planId, @RequestParam int item, @AuthenticationPrincipal UserDetails userDetails) {
        return answer(() -> service.forItem(planId, item, userService.getCurrentUser(userDetails), manager(userDetails)));
    }

    /** {item: count} of the visible notes, for the psalm grid. */
    @GetMapping("/counts")
    public ResponseEntity<?> counts(@PathVariable Long planId, @AuthenticationPrincipal UserDetails userDetails) {
        return answer(() -> service.counts(planId, userService.getCurrentUser(userDetails), manager(userDetails)));
    }

    @PostMapping
    public ResponseEntity<?> create(@PathVariable Long planId, @RequestBody ReadingPlanPublicNoteRequest body,
                                    @AuthenticationPrincipal UserDetails userDetails) {
        return answer(() -> service.create(planId, userService.getCurrentUser(userDetails), manager(userDetails), body));
    }

    @PutMapping("/{id}")
    public ResponseEntity<?> update(@PathVariable Long planId, @PathVariable Long id, @RequestBody ReadingPlanPublicNoteRequest body,
                                    @AuthenticationPrincipal UserDetails userDetails) {
        return answer(() -> service.update(planId, id, userService.getCurrentUser(userDetails), manager(userDetails), body));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<?> delete(@PathVariable Long planId, @PathVariable Long id, @AuthenticationPrincipal UserDetails userDetails) {
        return answer(() -> {
            service.delete(planId, id, userService.getCurrentUser(userDetails), manager(userDetails));
            return Map.of();
        });
    }

    /** Body {@code {reason}} (optional). */
    @PostMapping("/{id}/report")
    public ResponseEntity<?> report(@PathVariable Long planId, @PathVariable Long id, @RequestBody(required = false) Map<String, String> body,
                                    @AuthenticationPrincipal UserDetails userDetails) {
        return answer(() -> {
            service.report(planId, id, userService.getCurrentUser(userDetails), manager(userDetails), body == null ? null : body.get("reason"));
            return Map.of();
        });
    }

    @GetMapping("/reported")
    @PreAuthorize("hasAuthority('READING_PLAN_MANAGE')")
    public ResponseEntity<?> reported(@PathVariable Long planId, @AuthenticationPrincipal UserDetails userDetails) {
        return answer(() -> service.reported(planId, userService.getCurrentUser(userDetails)));
    }

    /** Body {@code {hidden: true|false}}. */
    @PutMapping("/{id}/hidden")
    @PreAuthorize("hasAuthority('READING_PLAN_MANAGE')")
    public ResponseEntity<?> setHidden(@PathVariable Long planId, @PathVariable Long id, @RequestBody Map<String, Boolean> body,
                                       @AuthenticationPrincipal UserDetails userDetails) {
        return answer(() -> service.setHidden(planId, id, userService.getCurrentUser(userDetails), Boolean.TRUE.equals(body.get("hidden"))));
    }
}

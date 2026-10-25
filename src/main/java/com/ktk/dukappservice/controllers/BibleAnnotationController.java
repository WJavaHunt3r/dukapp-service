package com.ktk.dukappservice.controllers;

import com.ktk.dukappservice.data.bible.BibleAnnotationService;
import com.ktk.dukappservice.data.users.UserService;
import com.ktk.dukappservice.dto.BibleAnnotationDto;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;

/**
 * The signed-in user's highlights, notes and bookmarks in the Bible reader, synced between their devices: the changes
 * since the last sync, save (create or update) and delete by the app's id. Errors are plain-text bodies.
 */
@RestController
@RequestMapping("/api/bible/annotations")
public class BibleAnnotationController {
    private final BibleAnnotationService service;
    private final UserService userService;

    public BibleAnnotationController(BibleAnnotationService service, UserService userService) {
        this.service = service;
        this.userService = userService;
    }

    /** All annotations, or with {@code since} (the {@code next} of the previous answer) the changes, deletions included. */
    @GetMapping
    public ResponseEntity<?> changes(@RequestParam(value = "since", required = false)
                                     @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant since,
                                     @AuthenticationPrincipal UserDetails userDetails) {
        return ResponseEntity.ok(service.changes(userService.getCurrentUser(userDetails), since));
    }

    @PutMapping("/{id}")
    public ResponseEntity<?> save(@PathVariable String id, @RequestBody BibleAnnotationDto body,
                                  @AuthenticationPrincipal UserDetails userDetails) {
        try {
            return ResponseEntity.ok(service.save(userService.getCurrentUser(userDetails), id, body));
        } catch (ResponseStatusException e) {
            return ResponseEntity.status(e.getStatusCode()).body(e.getReason());
        }
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<?> delete(@PathVariable String id, @AuthenticationPrincipal UserDetails userDetails) {
        try {
            service.delete(userService.getCurrentUser(userDetails), id);
            return ResponseEntity.noContent().build();
        } catch (ResponseStatusException e) {
            return ResponseEntity.status(e.getStatusCode()).body(e.getReason());
        }
    }
}

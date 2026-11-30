package com.ktk.dukappservice.controllers;

import com.ktk.dukappservice.data.camps.Camp;
import com.ktk.dukappservice.data.camps.CampService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@Controller
@RequestMapping("/api/camp")
public class CampController {

    private final CampService campService;

    public CampController(CampService campService) {
        this.campService = campService;
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<String> handleStatus(ResponseStatusException e) {
        return ResponseEntity.status(e.getStatusCode()).body(e.getReason());
    }

    /** Camps of a season; without {@code seasonYear} all camps. */
    @GetMapping()
    public ResponseEntity<?> getCamps(@RequestParam(value = "seasonYear", required = false) Integer seasonYear, Pageable pageable) {
        return ResponseEntity.status(200).body(campService.fetchByQuery(seasonYear, pageable));
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> getCamp(@PathVariable Long id) {
        var camp = campService.findById(id);
        if (camp.isEmpty()) {
            return ResponseEntity.status(404).body("No camp with id: " + id);
        }
        return ResponseEntity.status(200).body(camp.get());
    }

    @PostMapping()
    @PreAuthorize("hasAuthority('CAMP_MANAGE')")
    public ResponseEntity<?> postCamp(@Valid @RequestBody Camp camp) {
        return ResponseEntity.status(200).body(campService.create(camp));
    }

    @PutMapping("/{campId}")
    @PreAuthorize("hasAuthority('CAMP_MANAGE')")
    public ResponseEntity<?> putCamp(@Valid @RequestBody Camp camp, @PathVariable Long campId) {
        return ResponseEntity.status(200).body(campService.update(campId, camp));
    }

    /** 409 while the camp has registrations. */
    @DeleteMapping("/{campId}")
    @PreAuthorize("hasAuthority('CAMP_MANAGE')")
    public ResponseEntity<?> deleteCamp(@PathVariable Long campId) {
        campService.delete(campId);
        return ResponseEntity.status(200).body("Delete Successful");
    }
}

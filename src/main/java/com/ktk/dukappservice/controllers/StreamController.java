package com.ktk.dukappservice.controllers;

import com.ktk.dukappservice.data.auditlog.AuditLogService;
import com.ktk.dukappservice.data.users.UserService;
import com.ktk.dukappservice.dto.LiveStreamDto;
import com.ktk.dukappservice.dto.StreamCreateDto;
import com.ktk.dukappservice.dto.StreamDto;
import com.ktk.dukappservice.enums.AuditAction;
import com.ktk.dukappservice.enums.Permission;
import com.ktk.dukappservice.service.stream.CloudflareStreamService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** Cloudflare live streams for the WordPress site (admin menu "Streams", STREAM_MANAGE) and the list of what is on the air for viewers (members only). */
@RestController
@RequestMapping("/api/streams")
public class StreamController {
    /** Cloudflare live input ids: 32 hex characters. */
    private static final Pattern UID = Pattern.compile("[0-9a-fA-F]{32}");

    private final CloudflareStreamService streamService;
    private final AuditLogService auditLogService;
    private final UserService userService;

    public StreamController(CloudflareStreamService streamService, AuditLogService auditLogService, UserService userService) {
        this.userService = userService;
        this.streamService = streamService;
        this.auditLogService = auditLogService;
    }

    /** Streams on the air right now, for every signed-in user (no stream keys). */
    @GetMapping("/live")
    public ResponseEntity<List<LiveStreamDto>> getLiveStreams(@AuthenticationPrincipal UserDetails userDetails) {
        // The broadcasts are for the members (MEMBER_AREA, the USER role = users who belong to a church); everybody else
        // gets an empty list, which the app (including older versions) reads as "nothing on the air"
        if (!userService.getCurrentUser(userDetails).hasPermission(Permission.MEMBER_AREA)) {
            return ResponseEntity.ok(List.of());
        }
        return ResponseEntity.ok(streamService.live());
    }

    @GetMapping
    @PreAuthorize("hasAuthority('STREAM_MANAGE')")
    public ResponseEntity<List<StreamDto>> getStreams() {
        return ResponseEntity.ok(streamService.list());
    }

    @PostMapping
    @PreAuthorize("hasAuthority('STREAM_MANAGE')")
    public ResponseEntity<StreamDto> startStream(@Valid @RequestBody StreamCreateDto body) {
        StreamDto created = streamService.create(body.getTitle().trim(), body.getLanguage());
        auditLogService.record(AuditAction.CREATE, "Stream", created.uid(), Map.of("title", created.title()));
        return ResponseEntity.ok(created);
    }

    @PutMapping("/{uid}")
    @PreAuthorize("hasAuthority('STREAM_MANAGE')")
    public ResponseEntity<?> updateStream(@PathVariable String uid, @Valid @RequestBody StreamCreateDto body) {
        if (!UID.matcher(uid).matches()) {
            return ResponseEntity.badRequest().body("Invalid stream id");
        }
        StreamDto updated = streamService.update(uid, body.getTitle().trim(), body.getLanguage());
        auditLogService.record(AuditAction.UPDATE, "Stream", uid, Map.of("title", updated.title()));
        return ResponseEntity.ok(updated);
    }

    @DeleteMapping("/{uid}")
    @PreAuthorize("hasAuthority('STREAM_MANAGE')")
    public ResponseEntity<?> deleteStream(@PathVariable String uid) {
        if (!UID.matcher(uid).matches()) {
            return ResponseEntity.badRequest().body("Invalid stream id");
        }
        streamService.delete(uid);
        auditLogService.record(AuditAction.DELETE, "Stream", uid, null);
        return ResponseEntity.ok("Deleted");
    }
}

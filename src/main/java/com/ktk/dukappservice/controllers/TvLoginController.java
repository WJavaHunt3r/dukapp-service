package com.ktk.dukappservice.controllers;

import com.ktk.dukappservice.data.auditlog.AuditLogService;
import com.ktk.dukappservice.data.roles.AppRole;
import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.data.users.UserService;
import com.ktk.dukappservice.enums.AuditAction;
import com.ktk.dukappservice.security.JwtResponse;
import com.ktk.dukappservice.security.JwtUtils;
import com.ktk.dukappservice.security.RefreshToken;
import com.ktk.dukappservice.security.RefreshTokenService;
import com.ktk.dukappservice.security.TvLoginRequest;
import com.ktk.dukappservice.security.TvLoginService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.Map;

/**
 * Signing in a TV with a QR code ({@link TvLoginService}). The TV: {@code POST /api/auth/tv/start} (public) shows the
 * code, then {@code POST /api/auth/tv/poll} with its secret every few seconds: 202 while waiting, 200 with the tokens
 * once confirmed, 410 when expired. The phone (signed in): {@code GET /api/tv-login/{code}} shows which TV is waiting,
 * {@code POST /api/tv-login/{code}/approve} lets it in.
 */
@RestController
@RequestMapping("/api")
public class TvLoginController {

    private final TvLoginService tvLoginService;
    private final UserService userService;
    private final JwtUtils jwtUtils;
    private final RefreshTokenService refreshTokenService;
    private final AuditLogService auditLogService;
    private final String webUrl;

    public TvLoginController(TvLoginService tvLoginService, UserService userService, JwtUtils jwtUtils,
                             RefreshTokenService refreshTokenService, AuditLogService auditLogService,
                             @Value("${app.webUrl:https://dukapp.bcc-ktk.org}") String webUrl) {
        this.tvLoginService = tvLoginService;
        this.userService = userService;
        this.jwtUtils = jwtUtils;
        this.refreshTokenService = refreshTokenService;
        this.auditLogService = auditLogService;
        this.webUrl = webUrl.endsWith("/") ? webUrl.substring(0, webUrl.length() - 1) : webUrl;
    }

    public record StartRequest(String deviceName) {
    }

    /**
     * {@code url} is what the QR code holds: the phone app (or the web app) opens it and asks to confirm.
     * {@code expiresInSeconds} is the same as {@code expiresAt}, for TVs whose clock is wrong.
     */
    public record StartResponse(String userCode, String secret, String url, Instant expiresAt, long expiresInSeconds,
                                int pollSeconds) {
    }

    public record PollRequest(String secret) {
    }

    public record Waiting(String userCode, String deviceName, Instant expiresAt) {
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<String> handleStatus(ResponseStatusException e) {
        return ResponseEntity.status(e.getStatusCode()).body(e.getReason());
    }

    @PostMapping("/auth/tv/start")
    public ResponseEntity<StartResponse> start(@RequestBody(required = false) StartRequest body) {
        TvLoginService.Started started = tvLoginService.start(body == null ? null : body.deviceName());
        return ResponseEntity.ok(new StartResponse(started.userCode(), started.secret(),
                webUrl + "/tv-login?code=" + started.userCode(), started.expiresAt(),
                TvLoginService.LIFETIME.toSeconds(), started.pollSeconds()));
    }

    @PostMapping("/auth/tv/poll")
    public ResponseEntity<?> poll(@RequestBody PollRequest body) {
        TvLoginService.Poll poll = tvLoginService.poll(body == null ? null : body.secret());
        if (!poll.approved()) {
            return ResponseEntity.status(HttpStatus.ACCEPTED).body(Map.of("status", "pending"));
        }
        User user = poll.user();
        String jwt = jwtUtils.generateToken(user.getUsername());
        RefreshToken refreshToken = refreshTokenService.createRefreshToken(user.getUsername());
        auditLogService.recordAs(user.getUsername(), AuditAction.LOGIN, null, null, Map.of("method", "tv"));
        return ResponseEntity.ok(new JwtResponse(jwt, refreshToken.getToken(), user.getUsername(),
                user.getRoles().stream().map(AppRole::getName).toList(),
                user.getPermissions().stream().map(Enum::name).toList()));
    }

    @GetMapping("/tv-login/{code}")
    public ResponseEntity<Waiting> waiting(@PathVariable String code) {
        TvLoginRequest request = tvLoginService.find(code);
        return ResponseEntity.ok(new Waiting(request.getUserCode(), request.getDeviceName(), request.getExpiresAt()));
    }

    @PostMapping("/tv-login/{code}/approve")
    public ResponseEntity<Waiting> approve(@PathVariable String code, @AuthenticationPrincipal UserDetails userDetails) {
        User user = userService.getCurrentUser(userDetails);
        TvLoginRequest request = tvLoginService.approve(code, user);
        auditLogService.record(AuditAction.TV_SIGN_IN, "TvLoginRequest", request.getId(),
                request.getDeviceName() == null ? Map.of() : Map.of("device", request.getDeviceName()));
        return ResponseEntity.ok(new Waiting(request.getUserCode(), request.getDeviceName(), request.getExpiresAt()));
    }
}

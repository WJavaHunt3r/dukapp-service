package com.ktk.dukappservice.controllers;

import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdTokenVerifier;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.gson.GsonFactory;
import com.ktk.dukappservice.data.auditlog.AuditLogService;
import com.ktk.dukappservice.data.roles.AppRole;
import com.ktk.dukappservice.data.roles.AppRoleService;
import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.data.users.UserService;
import com.ktk.dukappservice.dto.*;
import com.ktk.dukappservice.enums.AuditAction;
import com.ktk.dukappservice.security.*;
import com.ktk.dukappservice.service.microsoft.MicrosoftService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.text.Normalizer;
import java.util.*;
import java.util.regex.Pattern;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(AuthController.class);

    private final AuthenticationManager authenticationManager;
    private final UserService userService;
    private final MicrosoftService microsoftService;
    private final JwtUtils jwtUtils;
    private final BookingJwtUtils bookingJwtUtils;
    private final PasswordEncoder passwordEncoder;
    private final DukAppDetailsManager detailsManager;
    private final RefreshTokenService refreshTokenService;
    private final GoogleIdTokenVerifier googleIdTokenVerifier;
    private final AppRoleService appRoleService;
    private final AuditLogService auditLogService;
    private final AppleIdTokenVerifier appleIdTokenVerifier;
    private final AppleAuthService appleAuthService;
    private final PasswordResetService passwordResetService;

    public AuthController(AuthenticationManager authenticationManager,
                          UserService userService,
                          MicrosoftService microsoftService,
                          JwtUtils jwtUtils,
                          BookingJwtUtils bookingJwtUtils, PasswordEncoder passwordEncoder, DukAppDetailsManager detailsManager, RefreshTokenService refreshTokenService,
                          @Value("${google.app.clientIds}") List<String> googleClientIds, AppRoleService appRoleService, AuditLogService auditLogService,
                          AppleIdTokenVerifier appleIdTokenVerifier, AppleAuthService appleAuthService,
                          PasswordResetService passwordResetService) {
        this.passwordResetService = passwordResetService;
        this.appleIdTokenVerifier = appleIdTokenVerifier;
        this.appleAuthService = appleAuthService;
        this.appRoleService = appRoleService;
        this.auditLogService = auditLogService;
        this.authenticationManager = authenticationManager;
        this.userService = userService;
        this.microsoftService = microsoftService;
        this.jwtUtils = jwtUtils;
        this.bookingJwtUtils = bookingJwtUtils;
        this.passwordEncoder = passwordEncoder;
        this.detailsManager = detailsManager;
        this.refreshTokenService = refreshTokenService;
        this.googleIdTokenVerifier = new GoogleIdTokenVerifier.Builder(new NetHttpTransport(), new GsonFactory())
                .setAudience(googleClientIds)
                .build();
    }

    @PostMapping("/login")
    public ResponseEntity<?> authenticateUser(@RequestBody LoginDto loginDto) {
        Authentication authentication;
        try {
            authentication = authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(loginDto.getUsername(), loginDto.getPassword())
            );
        } catch (AuthenticationException e) {
            auditLogService.recordAs(loginDto.getUsername(), AuditAction.LOGIN_FAILED, null, null,
                    Map.of("method", "password", "reason", e.getClass().getSimpleName()));
            throw e;
        }

        SecurityContextHolder.getContext().setAuthentication(authentication);

        // Fetch the actual username from the principal (in case they logged in with email)
        org.springframework.security.core.userdetails.User userDetails =
                (org.springframework.security.core.userdetails.User) authentication.getPrincipal();

        String jwt = jwtUtils.generateToken(userDetails.getUsername());
        RefreshToken refreshToken = refreshTokenService.createRefreshToken(userDetails.getUsername());

        List<String> authorities = userDetails.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .toList();
        List<String> roles = authorities.stream().filter(a -> a.startsWith("ROLE_")).toList();
        List<String> permissions = authorities.stream().filter(a -> !a.startsWith("ROLE_")).toList();

        auditLogService.recordAs(userDetails.getUsername(), AuditAction.LOGIN, null, null, Map.of("method", "password"));
        return ResponseEntity.ok(new JwtResponse(jwt, refreshToken.getToken(), userDetails.getUsername(), roles, permissions));
    }

    @PostMapping("/register")
    public ResponseEntity<?> registerUser(@RequestBody RegisterDto registerDto) {
        // 1. Validation logic
        if (userService.findByEmail(registerDto.getEmail()).isPresent()) {
            return ResponseEntity.badRequest().body("Email is already in use!");
        }

        // 2. Create and Save User
        User user = new User();
        String baseUsername = normalizeUsername(registerDto.getLastname(), registerDto.getFirstname());
        String finalUsername = baseUsername;
        int counter = 1;
        while (userService.findByUsername(finalUsername).isPresent()) {
            finalUsername = baseUsername + counter;
            counter++;
        }
        user.setUsername(finalUsername);
        user.setEmail(registerDto.getEmail());
        user.setPassword(passwordEncoder.encode(registerDto.getPassword()));
        user.setRoles(new HashSet<>(Set.of(appRoleService.getDefaultRole())));
        user.setChangedPassword(true);
        user.setFirstname(registerDto.getFirstname());
        user.setLastname(registerDto.getLastname());
        user.setGender(registerDto.getGender());

        userService.saveNewUser(user);
        auditLogService.recordAs(user.getUsername(), AuditAction.REGISTER, "User", user.getId(), Map.of("method", "password"));

        // 3. Optional: Return a JWT immediately so they don't have to log in right after registering
        String jwt = jwtUtils.generateToken(user.getUsername());
        RefreshToken refreshToken = refreshTokenService.createRefreshToken(user.getUsername());
        return ResponseEntity.ok(jwtResponse(jwt, refreshToken, user));
    }

    /**
     * The forced first change (the app's "choose a new password" screen) for accounts that still have a temporary
     * password. It asks for no old password, so it is refused once the password was changed: users change it in the
     * profile then ({@code POST /api/user/me/password}).
     */
    @PostMapping("/changePassword")
    public ResponseEntity<?> changePassword(@AuthenticationPrincipal UserDetails userDetails, @RequestBody ChangePasswordDto dto) {
        // Lookup by username or email
        Optional<User> userById = userService.findByUsername(userDetails.getUsername());
        if (userById.isEmpty()) {
            return ResponseEntity.status(404).body("User not found");
        }
        User user = userById.get();
        if (user.isChangedPassword()) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body("The password was changed already; change it in the profile");
        }
        if (dto.getNewPassword() == null || dto.getNewPassword().isBlank()) {
            return ResponseEntity.badRequest().body("The new password is empty");
        }

        user.setPassword(passwordEncoder.encode(dto.getNewPassword()));
        user.setChangedPassword(true);
        userService.save(user);
        auditLogService.record(AuditAction.PASSWORD_CHANGE, "User", user.getId(), null);

        return ResponseEntity.ok("Password updated successfully");
    }

    /**
     * An admin sends the user a one-time link to set a new password (the old password works until the link is used).
     * 409 when the user has no e-mail address, 502 when the mail could not be sent.
     */
    @PostMapping("/resetPassword")
    @PreAuthorize("hasAuthority('PASSWORD_RESET')")
    public ResponseEntity<?> resetPassword(@RequestBody ResetPasswordDto dto, @AuthenticationPrincipal UserDetails userDetails) {
        Optional<User> targetUser = dto.getUserId() == null ? Optional.empty() : userService.findById(dto.getUserId());
        if (targetUser.isEmpty()) {
            return ResponseEntity.status(404).body("User not found");
        }
        try {
            passwordResetService.sendResetLink(targetUser.get(), userDetails.getUsername());
        } catch (ResponseStatusException e) {
            return ResponseEntity.status(e.getStatusCode()).body(e.getReason());
        } catch (Exception e) {
            LOG.warn("Password reset link for user {} could not be sent", targetUser.get().getId(), e);
            // Admins only: the reason (e.g. Graph refusing the sender mailbox) helps fixing the mail setup
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body("The e-mail could not be sent: " + e.getMessage());
        }
        return ResponseEntity.ok("Reset link sent");
    }

    @GetMapping("/bookingToken")
    public ResponseEntity<?> resetPassword(@AuthenticationPrincipal UserDetails userDetails) {
        Optional<User> userById = userService.findByUsername(userDetails.getUsername());
        if (userById.isEmpty()) {
            return ResponseEntity.status(404).body("User not found");
        }

        String token = bookingJwtUtils.generateToken(userById.get());
        return ResponseEntity.ok(token);
    }

    /**
     * "Forgot password" from the login page (kept for older app versions, same as {@code /password-reset/request}): sends
     * a one-time reset link instead of a new password, and answers the same whether the account exists or not.
     */
    @PostMapping("/sendNewPassword")
    public ResponseEntity<?> sendNewPassword(@RequestBody SendNewPasswordDto newPasswordDto) {
        passwordResetService.requestReset(newPasswordDto.getUsername());
        return ResponseEntity.ok("If the account exists, a reset link was sent to its e-mail address");
    }

    @PostMapping("/password-reset/request")
    public ResponseEntity<?> requestPasswordReset(@RequestBody SendNewPasswordDto dto) {
        return sendNewPassword(dto);
    }

    /** Whether a reset link can still be used: 200, or 410 when it is unknown, used or expired. */
    @PostMapping("/password-reset/check")
    public ResponseEntity<?> checkPasswordReset(@RequestBody PasswordResetConfirmDto dto) {
        return passwordResetService.isValid(dto.getToken())
                ? ResponseEntity.ok("Valid")
                : ResponseEntity.status(HttpStatus.GONE).body("The link is invalid or has expired");
    }

    /** Sets the new password with a reset link; signs the account out everywhere. 400 too short, 410 link not usable. */
    @PostMapping("/password-reset/confirm")
    public ResponseEntity<?> confirmPasswordReset(@RequestBody PasswordResetConfirmDto dto) {
        try {
            passwordResetService.confirm(dto.getToken(), dto.getNewPassword());
            return ResponseEntity.ok("Password updated");
        } catch (ResponseStatusException e) {
            return ResponseEntity.status(e.getStatusCode()).body(e.getReason());
        }
    }

    @PostMapping("/google")
    public ResponseEntity<?> googleLogin(@RequestBody Map<String, String> payload) {
        String idTokenString = payload.get("idToken");

        // 1. Verify the token. Only problems with the token itself are "invalid token"; what goes wrong afterwards
        // (creating the user, ...) is a server problem and must not be reported as one.
        GoogleIdToken idToken;
        try {
            idToken = googleIdTokenVerifier.verify(idTokenString);
        } catch (Exception e) {
            LOG.warn("Google ID token could not be verified", e);
            auditLogService.recordAs(null, AuditAction.LOGIN_FAILED, null, null,
                    Map.of("method", "google", "reason", e.getClass().getSimpleName()));
            return ResponseEntity.status(401).body("Invalid Google Token");
        }

        try {
            if (idToken != null) {
                GoogleIdToken.Payload googlePayload = idToken.getPayload();

                // Get user info from Google payload
                String email = googlePayload.getEmail();
                ResolvedName name = resolveGoogleName((String) googlePayload.get("given_name"),
                        (String) googlePayload.get("family_name"), (String) googlePayload.get("name"));

                // 2. Find or Create the user in your database
                User user = userService.findByEmail(email).orElseGet(() -> {
                    User newUser = new User();
                    newUser.setEmail(email);
                    newUser.setFirstname(name.firstname());
                    newUser.setLastname(name.lastname());
                    // Generate username using your normalization logic; never from a placeholder name
                    String baseUsername = name.complete()
                            ? normalizeUsername(name.lastname(), name.firstname())
                            : normalizeUsername(email.substring(0, Math.max(email.indexOf('@'), 0)), "");
                    if (baseUsername.isEmpty()) {
                        baseUsername = "user";
                    }
                    baseUsername = baseUsername.substring(0, Math.min(baseUsername.length(), 25)); // USERNAME is max 30
                    String finalUsername = baseUsername;
                    int counter = 1;
                    while (userService.findByUsername(finalUsername).isPresent()) {
                        finalUsername = baseUsername + counter;
                        counter++;
                    }
                    newUser.setUsername(finalUsername);
                    newUser.setPassword(passwordEncoder.encode(UUID.randomUUID().toString())); // Random pass
                    newUser.setRoles(new HashSet<>(Set.of(appRoleService.getDefaultRole())));
                    newUser.setChangedPassword(true); // there is no password to change, see markSignedInWithoutPassword
                    User saved = userService.saveNewUser(newUser);
                    auditLogService.recordAs(saved.getUsername(), AuditAction.REGISTER, "User", saved.getId(), Map.of("method", "google"));
                    return saved;
                });
                if (markSignedInWithoutPassword(user)) {
                    userService.save(user);
                }
                auditLogService.recordAs(user.getUsername(), AuditAction.LOGIN, null, null, Map.of("method", "google"));

                // 3. Generate YOUR app's JWT
                String jwt = jwtUtils.generateToken(user.getUsername());
                RefreshToken refreshToken = refreshTokenService.createRefreshToken(user.getUsername());
                return ResponseEntity.ok(jwtResponse(jwt, refreshToken, user));
            }
        } catch (Exception e) {
            LOG.error("Google sign-in failed after the token was verified", e);
            // The audit log is for admins: it gets the database's own message (constraint name, column), which the
            // response to the caller must not carry.
            auditLogService.recordAs(null, AuditAction.LOGIN_FAILED, null, null,
                    Map.of("method", "google", "reason", e.getClass().getSimpleName(), "cause", rootCauseMessage(e)));
            return ResponseEntity.status(500).body("Google sign-in failed on the server: " + e.getClass().getSimpleName());
        }
        auditLogService.recordAs(null, AuditAction.LOGIN_FAILED, null, null, Map.of("method", "google", "reason", "token rejected"));
        return ResponseEntity.status(401).body("Google Authentication Failed");
    }

    private static String rootCauseMessage(Throwable e) {
        Throwable root = e;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        String message = root.getMessage() == null ? root.getClass().getSimpleName() : root.getMessage();
        return message.length() <= 400 ? message : message.substring(0, 400);
    }

    /**
     * "Sign in with Apple" from the iOS app. The identity token is checked against Apple's keys. Users are found by their
     * Apple id; a first-time Apple user whose verified, non-relay e-mail address belongs to an existing account is linked
     * to it, otherwise a new account is created (the name comes from the app, Apple's token doesn't carry it).
     */
    @PostMapping("/apple")
    public ResponseEntity<?> appleLogin(@RequestBody AppleLoginDto payload) {
        AppleIdTokenVerifier.AppleIdentity identity;
        try {
            identity = appleIdTokenVerifier.verify(payload.getIdentityToken());
        } catch (Exception e) {
            LOG.warn("Apple identity token rejected: {}", e.getMessage());
            auditLogService.recordAs(null, AuditAction.LOGIN_FAILED, null, null,
                    Map.of("method", "apple", "reason", e.getClass().getSimpleName()));
            return ResponseEntity.status(401).body("Invalid Apple Token");
        }
        try {
            User user = userService.findByAppleSubject(identity.subject()).orElse(null);
            if (user == null && identity.email() != null && identity.emailVerified() && !identity.privateEmail()) {
                user = userService.findByEmail(identity.email()).map(existing -> {
                    existing.setAppleSubject(identity.subject());
                    return userService.save(existing);
                }).orElse(null);
            }
            if (user == null) {
                user = createAppleUser(identity, payload);
                auditLogService.recordAs(user.getUsername(), AuditAction.REGISTER, "User", user.getId(), Map.of("method", "apple"));
            }
            // Apple proved who this is: never send them to a "choose a password" screen (also for an account that was linked)
            if (markSignedInWithoutPassword(user)) {
                user = userService.save(user);
            }
            // Keep Apple's refresh token, so it can be revoked when the account is deleted; a sign-in works without it
            String code = payload.getAuthorizationCode();
            if (appleAuthService.isConfigured() && code != null && !code.isBlank()) {
                final User signedIn = user;
                appleAuthService.exchangeAuthorizationCode(code).ifPresent(token -> {
                    signedIn.setAppleRefreshToken(token);
                    userService.save(signedIn);
                });
            }
            auditLogService.recordAs(user.getUsername(), AuditAction.LOGIN, null, null, Map.of("method", "apple"));
            String jwt = jwtUtils.generateToken(user.getUsername());
            RefreshToken refreshToken = refreshTokenService.createRefreshToken(user.getUsername());
            return ResponseEntity.ok(jwtResponse(jwt, refreshToken, user));
        } catch (Exception e) {
            LOG.error("Apple sign-in failed after the token was verified", e);
            auditLogService.recordAs(null, AuditAction.LOGIN_FAILED, null, null,
                    Map.of("method", "apple", "reason", e.getClass().getSimpleName(), "cause", rootCauseMessage(e)));
            return ResponseEntity.status(500).body("Apple sign-in failed on the server: " + e.getClass().getSimpleName());
        }
    }

    private User createAppleUser(AppleIdTokenVerifier.AppleIdentity identity, AppleLoginDto payload) {
        String given = blankToNull(payload.getGivenName());
        String family = blankToNull(payload.getFamilyName());
        ResolvedName name = new ResolvedName(nameOrPlaceholder(given), nameOrPlaceholder(family));
        String email = identity.email();

        User newUser = new User();
        newUser.setEmail(email);
        newUser.setFirstname(name.firstname());
        newUser.setLastname(name.lastname());
        newUser.setAppleSubject(identity.subject());
        // Same way as with Google: a username from the name, or from the address when Apple gave no name; never from a placeholder
        String baseUsername = name.complete()
                ? normalizeUsername(name.lastname(), name.firstname())
                : normalizeUsername(email == null ? "" : email.substring(0, Math.max(email.indexOf('@'), 0)), "");
        if (baseUsername.isEmpty()) {
            baseUsername = "user";
        }
        baseUsername = baseUsername.substring(0, Math.min(baseUsername.length(), 25)); // USERNAME is max 30
        String finalUsername = baseUsername;
        int counter = 1;
        while (userService.findByUsername(finalUsername).isPresent()) {
            finalUsername = baseUsername + counter;
            counter++;
        }
        newUser.setUsername(finalUsername);
        newUser.setPassword(passwordEncoder.encode(UUID.randomUUID().toString())); // Random pass
        newUser.setRoles(new HashSet<>(Set.of(appRoleService.getDefaultRole())));
        newUser.setChangedPassword(true); // there is no password to change, see markSignedInWithoutPassword
        return userService.saveNewUser(newUser);
    }

    @PostMapping("/refreshtoken")
    public ResponseEntity<?> refreshtoken(@RequestBody TokenRefreshRequest request) {
        String requestRefreshToken = request.refreshToken();

        return refreshTokenService.findByToken(requestRefreshToken)
                .map(refreshTokenService::verifyExpiration)
                .map(RefreshToken::getUser)
                .map(user -> {
                    String token = jwtUtils.generateToken(user.getUsername());
                    return ResponseEntity.ok(new TokenRefreshResponse(token, requestRefreshToken));
                })
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Refresh token is not in database!"));
    }

    /**
     * A sign-in with Apple or Google proves who the user is, so there is no password they could be asked to set: the app
     * sends users whose {@code changedPassword} is false to a "choose a new password" screen (meant for accounts created
     * with a temporary password), and App Review rejects that after Sign in with Apple. Returns whether the flag changed.
     */
    static boolean markSignedInWithoutPassword(User user) {
        if (user.isChangedPassword()) {
            return false;
        }
        user.setChangedPassword(true);
        return true;
    }

    private JwtResponse jwtResponse(String jwt, RefreshToken refreshToken, User user) {
        return new JwtResponse(jwt, refreshToken.getToken(), user.getUsername(),
                user.getRoles().stream().map(AppRole::getName).toList(),
                user.getPermissions().stream().map(Enum::name).toList());
    }

    @GetMapping("/isAlive")
    public ResponseEntity<?> isAlive() {
        return ResponseEntity.ok("OK");
    }

    record ResolvedName(String firstname, String lastname) {
        boolean complete() {
            return !User.NAME_PLACEHOLDER.equals(firstname) && !User.NAME_PLACEHOLDER.equals(lastname);
        }
    }

    /**
     * Google doesn't always send given_name / family_name. Falls back to the full display name ("name"): the part
     * that isn't the given name is the family name, which works for both "Anna Kis" and Hungarian "Kis Anna".
     * Whatever is still missing becomes {@link User#NAME_PLACEHOLDER}, which marks the profile as incomplete so the
     * frontend asks the user to fill it in.
     */
    static ResolvedName resolveGoogleName(String givenName, String familyName, String fullName) {
        String given = blankToNull(givenName);
        String family = blankToNull(familyName);
        String full = blankToNull(fullName);

        if (family == null && full != null) {
            if (given == null) {
                int split = full.lastIndexOf(' ');
                given = split > 0 ? full.substring(0, split).trim() : full;
                family = split > 0 ? full.substring(split + 1).trim() : null;
            } else if (full.contains(given)) {
                family = blankToNull(full.replaceFirst(Pattern.quote(given), "").replaceAll("\\s+", " "));
            }
        }
        return new ResolvedName(nameOrPlaceholder(given), nameOrPlaceholder(family));
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String nameOrPlaceholder(String name) {
        return name == null ? User.NAME_PLACEHOLDER : name.substring(0, Math.min(name.length(), 50));
    }

    public String normalizeUsername(String firstName, String lastName) {
        String input = (lastName + firstName).toLowerCase();

        // 1. Normalize Unicode (separates 'é' into 'e' + '´')
        String normalized = Normalizer.normalize(input, Normalizer.Form.NFD);

        // 2. Remove all non-ASCII characters (the accents we just separated)
        Pattern pattern = Pattern.compile("\\p{InCombiningDiacriticalMarks}+");
        String result = pattern.matcher(normalized).replaceAll("");

        // 3. Optional: Remove anything else that isn't a-z or 0-9
        // (like spaces, hyphens, or special symbols)
        return result.replaceAll("[^a-z0-9]", "");
    }

    public record TokenRefreshRequest(String refreshToken) {
    }

    public record TokenRefreshResponse(String accessToken, String refreshToken, String tokenType) {
        public TokenRefreshResponse(String accessToken, String refreshToken) {
            this(accessToken, refreshToken, "Bearer");
        }
    }

    @PostMapping("/logout")
    public ResponseEntity<?> logoutUser(@RequestParam(name = "refreshToken", required = true) String refreshToken, Authentication authentication) {
        if (authentication != null && authentication.getPrincipal() instanceof UserDetails userDetails) {
            refreshTokenService.logoutDevice(refreshToken);
            auditLogService.recordAs(userDetails.getUsername(), AuditAction.LOGOUT, null, null, null);
        }
        return ResponseEntity.ok("Logged out successfully.");
    }
}
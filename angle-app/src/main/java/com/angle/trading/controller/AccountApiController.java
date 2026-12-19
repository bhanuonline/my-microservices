package com.angle.trading.controller;

import com.angle.trading.persistence.AppUserEntity;
import com.angle.trading.user.PasswordPolicyService;
import com.angle.trading.user.UserService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.Map;

/**
 * JSON twin of {@link AccountController} for the React account page.
 *
 *   GET  /api/account                → my profile (safe fields only)
 *   POST /api/account/password       → { currentPassword, newPassword, confirmPassword }
 *   POST /api/account/email          → { email }   (blank = remove)
 *   POST /api/account/2fa/setup      → start enrolment → { username, secret, qrDataUri }
 *   POST /api/account/2fa/enable     → { code }
 *   POST /api/account/2fa/disable    → { confirm }  (password or current code)
 *
 * Every call acts on the logged-in principal only.
 *
 * CSRF: /api has no CSRF token. The session cookie is SameSite=Lax, and on top
 * of that these account-changing calls require either an Authorization header
 * (Basic — not sent by a cross-site form) or X-Requested-With: XMLHttpRequest
 * (a header a cross-site form cannot set; the React client always sends it).
 *
 * Validation errors (IllegalArgumentException from the services) → 400 {error}.
 */
@Slf4j
@RestController
@RequestMapping("/api/account")
@RequiredArgsConstructor
public class AccountApiController {

    private final UserService userService;
    private final PasswordPolicyService passwordPolicy;

    /** What the account page shows. Deliberately NOT the entity (it holds the password hash + TOTP secret). */
    public record AccountView(
            String username, String role, boolean enabled, String email,
            Instant createdAt, Instant lastLoginAt, Instant passwordChangedAt,
            boolean totpEnabled, Instant totpEnabledAt) {

        static AccountView of(AppUserEntity u) {
            return new AccountView(u.getUsername(), u.getRole(), u.isEnabled(), u.getEmail(),
                    u.getCreatedAt(), u.getLastLoginAt(), u.getPasswordChangedAt(),
                    u.isTotpEnabled(), u.getTotpEnabledAt());
        }
    }

    public record PasswordChange(String currentPassword, String newPassword, String confirmPassword) {}
    public record EmailChange(String email) {}
    public record Code(String code) {}
    public record Confirm(String confirm) {}

    /** CSRF defence in depth for every POST here — see class comment. */
    @ModelAttribute
    void requireNonFormRequest(HttpServletRequest request) {
        if ("GET".equals(request.getMethod())) return;
        boolean basic = request.getHeader("Authorization") != null;
        boolean xhr = "XMLHttpRequest".equals(request.getHeader("X-Requested-With"));
        if (!basic && !xhr) {
            log.warn("Account API {} rejected: missing X-Requested-With (possible CSRF)", request.getRequestURI());
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "X-Requested-With header required");
        }
    }

    @GetMapping
    public AccountView me(Authentication auth) {
        return AccountView.of(load(auth));
    }

    @PostMapping("/password")
    public Map<String, Object> changePassword(Authentication auth, @RequestBody PasswordChange body) {
        if (body.newPassword() == null || !body.newPassword().equals(body.confirmPassword())) {
            throw new IllegalArgumentException("New password and confirmation do not match");
        }
        AppUserEntity me = load(auth);
        passwordPolicy.validateOrThrow(me.getUsername(), me.getEmail(), body.newPassword());
        userService.changePassword(auth.getName(), body.currentPassword(), body.newPassword());
        log.info("User '{}' changed password (React)", auth.getName());
        return ok("Password changed. Use the new password next time.");
    }

    @PostMapping("/email")
    public Map<String, Object> changeEmail(Authentication auth, @RequestBody EmailChange body) {
        AppUserEntity me = load(auth);
        String email = body.email();
        String normalised = (email == null || email.isBlank()) ? null : email.trim().toLowerCase();
        if (normalised != null && !normalised.contains("@")) {
            throw new IllegalArgumentException("Invalid email format");
        }
        userService.update(me.getId(), normalised, null, null);
        log.info("User '{}' updated email (React)", auth.getName());
        return ok(normalised == null ? "Email removed" : "Email updated");
    }

    @PostMapping("/2fa/setup")
    public Map<String, Object> startTotp(Authentication auth) {
        UserService.TotpEnrolment e = userService.startTotpEnrolment(auth.getName());
        return Map.of("username", auth.getName(), "secret", e.secret(), "qrDataUri", e.qrDataUri());
    }

    @PostMapping("/2fa/enable")
    public Map<String, Object> enableTotp(Authentication auth, @RequestBody Code body) {
        userService.confirmTotpEnrolment(auth.getName(), body.code() == null ? "" : body.code().trim());
        return ok("Two-factor authentication enabled. Keep your app safe!");
    }

    @PostMapping("/2fa/disable")
    public Map<String, Object> disableTotp(Authentication auth, @RequestBody Confirm body) {
        userService.disableTotp(auth.getName(), body.confirm() == null ? "" : body.confirm());
        log.info("User '{}' disabled 2FA (React)", auth.getName());
        return ok("Two-factor authentication disabled");
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, Object>> badRequest(IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(Map.of("ok", false, "error", e.getMessage()));
    }

    private AppUserEntity load(Authentication auth) {
        return userService.findByUsername(auth.getName())
                .orElseThrow(() -> new IllegalStateException("Logged-in user not in DB: " + auth.getName()));
    }

    private static Map<String, Object> ok(String message) {
        return Map.of("ok", true, "message", message);
    }
}

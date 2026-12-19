package com.angle.trading.controller;

import com.angle.trading.persistence.AppUserEntity;
import com.angle.trading.user.PasswordPolicyService;
import com.angle.trading.user.UserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * JSON twin of {@link UserAdminController} for the React admin page.
 * Admin-only: /api/admin/** requires ROLE_ADMIN (SecurityConfig).
 *
 *   GET    /api/admin/users              → list (no password hash / TOTP secret)
 *   GET    /api/admin/users/{id}
 *   POST   /api/admin/users              → create   {username, password, email, role, enabled}
 *   PUT    /api/admin/users/{id}         → update   {email, role, enabled}
 *   POST   /api/admin/users/{id}/password {newPassword}
 *   POST   /api/admin/users/{id}/enable?on=
 *   POST   /api/admin/users/{id}/unlock
 *   POST   /api/admin/users/{id}/2fa/reset
 *   DELETE /api/admin/users/{id}
 *
 * Same guards as the page: you can't disable or delete yourself; also (new)
 * you can't remove your own ADMIN role.
 * Errors → 400 {error}.
 */
@Slf4j
@RestController
@RequestMapping("/api/admin/users")
@RequiredArgsConstructor
public class UserAdminApiController {

    private final UserService userService;
    private final PasswordPolicyService passwordPolicy;

    public record UserRow(Long id, String username, String email, String role, boolean enabled,
                          boolean locked, Instant lockedUntil, int failedLoginAttempts, boolean totpEnabled,
                          Instant lastLoginAt, Instant passwordChangedAt, Instant createdAt) {
        static UserRow of(AppUserEntity u) {
            boolean locked = u.getLockedUntil() != null && u.getLockedUntil().isAfter(Instant.now());
            return new UserRow(u.getId(), u.getUsername(), u.getEmail(), u.getRole(), u.isEnabled(),
                    locked, u.getLockedUntil(), u.getFailedLoginAttempts(), u.isTotpEnabled(),
                    u.getLastLoginAt(), u.getPasswordChangedAt(), u.getCreatedAt());
        }
    }

    public record CreateUser(String username, String password, String email, String role, Boolean enabled) {}
    public record UpdateUser(String email, String role, Boolean enabled) {}
    public record NewPassword(String newPassword) {}

    @GetMapping
    public List<UserRow> list() {
        return userService.findAll().stream().map(UserRow::of).toList();
    }

    @GetMapping("/{id}")
    public UserRow get(@PathVariable Long id) {
        return UserRow.of(find(id));
    }

    @PostMapping
    public Map<String, Object> create(@RequestBody CreateUser in) {
        if (in.username() == null || in.username().isBlank()) throw new IllegalArgumentException("Username is required");
        if (in.password() == null) throw new IllegalArgumentException("Password is required");
        passwordPolicy.validateOrThrow(in.username(), in.email(), in.password());
        AppUserEntity u = userService.create(in.username().trim(), in.password(), blankToNull(in.email()),
                role(in.role()), in.enabled() == null || in.enabled());
        return Map.of("ok", true, "id", u.getId(), "message", "User " + u.getUsername() + " created");
    }

    @PutMapping("/{id}")
    public Map<String, Object> update(@PathVariable Long id, @RequestBody UpdateUser in, Authentication auth) {
        AppUserEntity u = find(id);
        boolean self = isSelf(u, auth);
        if (self && Boolean.FALSE.equals(in.enabled())) throw new IllegalArgumentException("You can't disable your own account");
        if (self && in.role() != null && !"ROLE_ADMIN".equals(role(in.role())))
            throw new IllegalArgumentException("You can't remove your own admin role");
        // email: null = unchanged, "" = clear (UserService.update)
        userService.update(id, in.email(), in.role() == null ? null : role(in.role()), in.enabled());
        return Map.of("ok", true, "message", "User " + u.getUsername() + " updated");
    }

    @PostMapping("/{id}/password")
    public Map<String, Object> resetPassword(@PathVariable Long id, @RequestBody NewPassword in) {
        AppUserEntity u = find(id);
        if (in.newPassword() == null) throw new IllegalArgumentException("New password is required");
        passwordPolicy.validateOrThrow(u.getUsername(), u.getEmail(), in.newPassword());
        userService.resetPassword(id, in.newPassword());
        return Map.of("ok", true, "message", "Password reset for " + u.getUsername());
    }

    @PostMapping("/{id}/enable")
    public Map<String, Object> enable(@PathVariable Long id, @RequestParam boolean on, Authentication auth) {
        AppUserEntity u = find(id);
        if (!on && isSelf(u, auth)) throw new IllegalArgumentException("You can't disable your own account");
        userService.update(id, null, null, on);
        return Map.of("ok", true, "message", "User " + u.getUsername() + " " + (on ? "enabled" : "disabled"));
    }

    @PostMapping("/{id}/unlock")
    public Map<String, Object> unlock(@PathVariable Long id) {
        AppUserEntity u = find(id);
        userService.unlock(id);
        return Map.of("ok", true, "message", "User " + u.getUsername() + " unlocked");
    }

    @PostMapping("/{id}/2fa/reset")
    public Map<String, Object> resetTotp(@PathVariable Long id) {
        AppUserEntity u = find(id);
        userService.adminDisableTotp(id);
        return Map.of("ok", true, "message", "2FA cleared for " + u.getUsername() + ". They can re-enrol from /account.");
    }

    @DeleteMapping("/{id}")
    public Map<String, Object> delete(@PathVariable Long id, Authentication auth) {
        AppUserEntity u = find(id);
        if (isSelf(u, auth)) throw new IllegalArgumentException("You can't delete your own account");
        userService.delete(id);
        return Map.of("ok", true, "message", "User " + u.getUsername() + " deleted");
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, Object>> badRequest(IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(Map.of("ok", false, "error", String.valueOf(e.getMessage())));
    }

    private AppUserEntity find(Long id) {
        return userService.findById(id).orElseThrow(() -> new IllegalArgumentException("User not found: " + id));
    }

    private static boolean isSelf(AppUserEntity u, Authentication auth) {
        return auth != null && u.getUsername().equals(auth.getName());
    }

    /** Only the two roles the form offers. */
    private static String role(String r) {
        if (r == null || r.isBlank()) return "ROLE_USER";
        String v = r.startsWith("ROLE_") ? r : "ROLE_" + r;
        if (!v.equals("ROLE_USER") && !v.equals("ROLE_ADMIN")) throw new IllegalArgumentException("Unknown role: " + r);
        return v;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}

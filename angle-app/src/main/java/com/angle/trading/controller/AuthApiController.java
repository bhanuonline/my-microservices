package com.angle.trading.controller;

import com.angle.trading.config.RememberMeProperties;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.web.authentication.logout.CookieClearingLogoutHandler;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.authentication.rememberme.PersistentTokenRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * Session endpoints for the React app.
 *
 * Login itself stays on Spring's /auth/login page (form login + 2FA). These
 * endpoints are reachable with that login session (the /api chain reads it)
 * or HTTP Basic. Unauthenticated callers get 401 from the security chain
 * before any method here runs — that is how React knows to redirect to login.
 */
@Slf4j
@RestController
@RequiredArgsConstructor
public class AuthApiController {

    private final PersistentTokenRepository rememberMeTokens;
    private final RememberMeProperties rememberMeProps;

    @GetMapping("/api/auth/me")
    public Map<String, Object> me(Authentication authentication) {
        List<String> roles = authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .map(a -> a.startsWith("ROLE_") ? a.substring(5) : a)
                .toList();
        log.debug("API me: '{}' roles={}", authentication.getName(), roles);
        return Map.of(
                "username", authentication.getName(),
                "roles", roles,
                "admin", roles.contains("ADMIN"));
    }

    /**
     * JSON equivalent of the form chain's POST /logout (which needs a CSRF
     * token React doesn't have): invalidate the session, drop remember-me
     * tokens, clear both cookies. React then navigates to /auth/login?logout.
     */
    @PostMapping("/api/auth/logout")
    public ResponseEntity<Void> logout(HttpServletRequest request, HttpServletResponse response,
                                       Authentication authentication) {
        log.info("User '{}' logged out from the React app", authentication.getName());
        if (rememberMeProps.isEnabled()) {
            rememberMeTokens.removeUserTokens(authentication.getName());
        }
        new CookieClearingLogoutHandler("ANGLE_SESSION", rememberMeProps.getCookieName())
                .logout(request, response, authentication);
        new SecurityContextLogoutHandler().logout(request, response, authentication);
        return ResponseEntity.noContent().build();
    }
}

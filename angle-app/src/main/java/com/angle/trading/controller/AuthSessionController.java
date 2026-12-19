package com.angle.trading.controller;

import com.angle.trading.config.PasswordPolicyProperties;
import com.angle.trading.config.RememberMeProperties;
import com.angle.trading.config.SignupProperties;
import com.angle.trading.security.TwoFactorAuthenticationFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * GET /auth/session — what the React sign-in pages (/app/auth/**) need to render
 * a native form that posts to Spring's own handlers (/auth/login, /auth/2fa,
 * /auth/signup, /logout):
 *
 *   csrf      — token for the web chain (the forms are plain POSTs, not /api calls)
 *   username  — the caller's own name, or null when anonymous
 *   twoFactorPending — signed in by password, 2FA code not entered yet
 *   signup    — whether self-signup is on, and its password hints
 *
 * Lives under /auth/** so it is public and exempt from the 2FA filter, like the
 * pages it serves. It only ever reveals the caller's own session.
 */
@RestController
@RequiredArgsConstructor
public class AuthSessionController {

    private final SignupProperties signupProps;
    private final PasswordPolicyProperties policyProps;
    private final RememberMeProperties rememberMeProps;

    @GetMapping("/auth/session")
    public ResponseEntity<Map<String, Object>> session(HttpServletRequest request, Authentication auth) {
        Map<String, Object> body = new LinkedHashMap<>();

        CsrfToken csrf = (CsrfToken) request.getAttribute(CsrfToken.class.getName());
        if (csrf != null) {
            body.put("csrf", Map.of(
                    "parameterName", csrf.getParameterName(),
                    "headerName",    csrf.getHeaderName(),
                    "token",         csrf.getToken()));   // getToken() also saves it in the session
        }

        boolean signedIn = auth != null && auth.isAuthenticated() && !(auth instanceof AnonymousAuthenticationToken);
        HttpSession session = request.getSession(false);
        boolean passed = session != null
                && Boolean.TRUE.equals(session.getAttribute(TwoFactorAuthenticationFilter.SESSION_TWO_FA_PASSED));
        body.put("username", signedIn ? auth.getName() : null);
        body.put("twoFactorPending", signedIn && !passed);
        body.put("rememberMeParameter", rememberMeProps.getParameterName());

        int minPwd = policyProps.isEnabled() ? policyProps.getMinLength() : signupProps.getMinPasswordLength();
        body.put("signup", Map.of(
                "enabled", signupProps.isEnabled(),
                "minPasswordLength", minPwd,
                "requireLetterAndDigit", policyProps.isEnabled() && policyProps.isRequireLetterAndDigit()));

        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}

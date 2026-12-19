package com.angle.trading.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * 2FA gate for session-authenticated /api calls.
 *
 * The /api chain now accepts the browser's login session (for React), but a
 * session exists — and is "authenticated" — right after the password step,
 * before the TOTP code. {@link TwoFactorAuthenticationFilter} only guards the
 * page chains, so without this filter a half-logged-in user could call APIs.
 *
 * Rule: if the request carries a logged-in session that has not been marked
 * TWO_FA_PASSED, reject with 401. The web chain sets that flag on the first
 * page load for users without 2FA, and after the code for users with it —
 * React is served through the web chain (/app/**), so the flag is always set
 * before React's first API call.
 *
 * HTTP Basic callers carry no session and are not affected.
 *
 * Deliberately NOT a @Component: Spring Boot would otherwise register it as a
 * servlet filter for every request.
 */
@Slf4j
public class ApiTwoFactorGuardFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        HttpSession session = request.getSession(false);
        boolean sessionLogin = session != null && session.getAttribute(
                HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY) != null;
        boolean twoFaPassed = session != null && Boolean.TRUE.equals(
                session.getAttribute(TwoFactorAuthenticationFilter.SESSION_TWO_FA_PASSED));

        if (sessionLogin && !twoFaPassed) {
            log.warn("API call blocked — 2FA not completed for this session: {} {}",
                    request.getMethod(), request.getRequestURI());
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.getWriter().write("{\"error\":\"two_factor_required\"}");
            return;
        }
        chain.doFilter(request, response);
    }
}

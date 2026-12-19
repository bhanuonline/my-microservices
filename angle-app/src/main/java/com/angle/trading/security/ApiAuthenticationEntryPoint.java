package com.angle.trading.security;

import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.authentication.www.BasicAuthenticationEntryPoint;

import java.io.IOException;

/**
 * 401 handling for /api/**.
 *
 *   • Browser XHR (React sends X-Requested-With: XMLHttpRequest) → plain JSON
 *     401 with NO WWW-Authenticate header, so the browser doesn't pop up its
 *     native Basic-auth dialog. React redirects to /auth/login instead.
 *   • Everything else (curl, Postman, scripts) → the usual Basic challenge.
 */
@Slf4j
public class ApiAuthenticationEntryPoint implements AuthenticationEntryPoint {

    private final BasicAuthenticationEntryPoint basic = new BasicAuthenticationEntryPoint();

    public ApiAuthenticationEntryPoint() {
        basic.setRealmName("angle-app");
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
                         AuthenticationException ex) throws IOException {
        log.debug("API 401 {} {} — {}", request.getMethod(), request.getRequestURI(), ex.getMessage());
        if ("XMLHttpRequest".equals(request.getHeader("X-Requested-With"))) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.getWriter().write("{\"error\":\"unauthenticated\"}");
            return;
        }
        basic.commence(request, response, ex);
    }
}

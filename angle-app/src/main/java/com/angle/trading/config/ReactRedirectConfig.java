package com.angle.trading.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.Optional;

/**
 * The ui.version=react switch.
 *
 * When on, a GET to a migrated Thymeleaf page (UiProperties.REACT_PAGES, e.g.
 * /dashboard) is redirected to its React twin (/app/dashboard). That covers
 * the post-login landing page, bookmarks, and links in the Thymeleaf sidebar.
 * Unmigrated pages are untouched.
 *
 * Escape hatch: add ?classic to see the Thymeleaf version anyway, e.g.
 * /dashboard?classic — handy for side-by-side checks.
 *
 * Runs after Spring Security, so login and 2FA still happen first.
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
public class ReactRedirectConfig implements WebMvcConfigurer {

    private final UiProperties uiProperties;

    /** One line at startup so the log always says which UI users get. */
    @EventListener(ApplicationReadyEvent.class)
    public void logUiMode() {
        if (uiProperties.isReact()) {
            String origin = uiProperties.getReactOrigin();
            log.info("UI mode: REACT — migrated pages redirect to {}: {} (others stay Thymeleaf; add ?classic to bypass)",
                    origin == null || origin.isBlank() ? "this server" : origin, UiProperties.REACT_PAGES);
        } else {
            log.info("UI mode: {} (Thymeleaf) — React only at /app/**", uiProperties.getActive());
        }
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new HandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
                    throws Exception {
                if (!"GET".equals(request.getMethod()) || request.getParameter("classic") != null) {
                    return true;
                }
                String path = request.getRequestURI().substring(request.getContextPath().length());
                Optional<String> target = uiProperties.reactTargetFor(path);
                if (target.isEmpty()) return true;

                String qs = request.getQueryString();
                log.info("UI react: {} → {} (user={})", path, target.get(),
                        request.getUserPrincipal() != null ? request.getUserPrincipal().getName() : "anonymous");
                response.sendRedirect(target.get() + (qs == null ? "" : "?" + qs));
                return false;
            }
        }).addPathPatterns(UiProperties.REACT_PAGES.keySet().toArray(String[]::new));
    }
}

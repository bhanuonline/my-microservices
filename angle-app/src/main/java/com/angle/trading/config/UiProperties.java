package com.angle.trading.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import java.util.Map;
import java.util.Optional;

/**
 * UI version selector.
 *
 * ui.version=v1 (default)  → use existing templates (templates/dashboard/...)
 * ui.version=v2            → use new templates (templates/v2/dashboard/...)
 * ui.version=react         → pages already migrated to React redirect to their
 *                            /app/... twin (see {@link #REACT_PAGES}); every
 *                            other page keeps rendering the v1 templates.
 *
 * Switch by editing application.properties and restarting (or POST
 * /actuator/refresh). Instant rollback if a version breaks — set back to v1.
 *
 * Controllers inject this bean and call {@link #prefix()} before returning a
 * view name:
 *
 *     return uiProperties.prefix() + "dashboard/welcome";
 *
 * V1 prefix is empty string → view name unchanged → existing templates used.
 * V2 prefix is "v2/" → Thymeleaf resolves templates/v2/dashboard/welcome.html.
 * React mode also uses "" — only unmigrated pages still reach a template.
 */
@Data
@Configuration
@ConfigurationProperties(prefix = "ui")
public class UiProperties {

    /**
     * Thymeleaf page → React route, for pages already migrated.
     * Add one line here when a page moves to React (and set react: true in
     * frontend/src/layout/nav.ts).
     *
     * A key ending in "/**" is a prefix rule: "/journal/**" → "/app/journal/**"
     * sends /journal/42/edit to /app/journal/42/edit. Exact keys win over prefixes.
     */
    public static final Map<String, String> REACT_PAGES = Map.ofEntries(
            Map.entry("/dashboard", "/app/dashboard"),
            Map.entry("/markets",   "/app/markets"),
            Map.entry("/portfolio", "/app/portfolio"),
            Map.entry("/news",      "/app/news"),       // query string (?sentiment=…&hours=…) is kept
            Map.entry("/briefing",  "/app/briefing"),
            Map.entry("/coverage",  "/app/coverage"),
            Map.entry("/screener",  "/app/screener"),
            Map.entry("/research",  "/app/research"),
            Map.entry("/account",   "/app/account"),
            // GET here used to create a new TOTP secret; React only does that on an explicit click.
            Map.entry("/account/2fa/setup", "/app/account/2fa"),
            Map.entry("/journal",    "/app/journal"),
            Map.entry("/journal/**", "/app/journal/**"),  // /journal/new, /journal/{id}, /journal/{id}/edit
            Map.entry("/signals",    "/app/signals"),     // ?source=ORB (ORB Report) is kept
            Map.entry("/signal-calculator/history", "/app/signals/history"),
            Map.entry("/signal-calculator", "/app/signals/calculator"),   // ?load={id} is kept
            Map.entry("/paper/sessions", "/app/paper/sessions"),
            Map.entry("/bias",       "/app/bias"),         // ?asOf= (historical snapshot) is kept
            Map.entry("/bias/**",    "/app/bias/**"),      // /bias/{symbolToken}
            Map.entry("/heatmap",    "/app/heatmap"),
            Map.entry("/heatmap/**", "/app/heatmap/**"),   // /heatmap/{code}?symbol=
            // Exact only: /hedge/expiries, /hedge/strikes, … are JSON calls of the classic page.
            Map.entry("/hedge",      "/app/hedge"),
            // Wave 4 — exact paths only; /api/live/** stays on the server.
            Map.entry("/live/analysis",  "/app/live/analysis"),
            Map.entry("/live/adx",       "/app/live/adx"),
            Map.entry("/live/trades",    "/app/live/trades"),
            Map.entry("/live/watchlist", "/app/live/watchlist"),
            Map.entry("/live/chart",     "/app/live/chart"),
            Map.entry("/live/ticker",    "/app/live/ticker"),
            Map.entry("/live/orb",       "/app/live/orb"),
            // Wave 5 — admin pages. Exact keys: JSON/form endpoints live under several of these.
            Map.entry("/admin/pipeline",          "/app/admin/pipeline"),
            Map.entry("/admin/cache/indicators",  "/app/admin/cache/indicators"),
            Map.entry("/admin/news",              "/app/admin/news"),
            Map.entry("/admin/backtest",          "/app/admin/backtest"),
            Map.entry("/admin/instruments",       "/app/admin/instruments"),   // /admin/instruments/data etc. stay
            Map.entry("/admin/users",             "/app/admin/users"),
            Map.entry("/admin/users/**",          "/app/admin/users/**"),      // GET /new and /{id} only (redirect is GET-only)
            Map.entry("/admin/audit",             "/app/admin/audit"),
            Map.entry("/jobs",                    "/app/jobs"),                // /jobs/status etc. stay
            // Wave 6 — landing + sign-in pages. GET only: the POSTs (/auth/login, /auth/2fa,
            // /auth/signup, /logout) are still handled by Spring. Query strings (?error&locked…) are kept.
            Map.entry("/",                    "/app/welcome"),
            Map.entry("/auth/login",          "/app/auth/login"),
            Map.entry("/auth/2fa",            "/app/auth/2fa"),
            Map.entry("/auth/signup",         "/app/auth/signup"),
            Map.entry("/auth/access-denied",  "/app/auth/access-denied")
    );

    /** Active UI version. "v1", "v2" or "react". Case-insensitive. */
    private String version = "v1";

    /**
     * Where the React app is served from, prepended to redirects.
     * Empty (default) = this server, which serves the built bundle from
     * static/app/. Set to http://localhost:5173 while running `npm run dev`.
     */
    private String reactOrigin = "";

    /**
     * View-name prefix for the active version.
     * v1 / react → "" (points to existing templates/*)
     * v2         → "v2/" (points to templates/v2/*)
     */
    public String prefix() {
        return "v2".equalsIgnoreCase(version) ? "v2/" : "";
    }

    /** Convenience for templates — exposes the version as a bean property. */
    public String getActive() {
        if ("react".equalsIgnoreCase(version)) return "react";
        return "v2".equalsIgnoreCase(version) ? "v2" : "v1";
    }

    /** "/journal/42/edit" + rule "/journal/**" → "/app/journal/**" gives "/app/journal/42/edit". */
    private static String prefixRoute(String path) {
        for (Map.Entry<String, String> e : REACT_PAGES.entrySet()) {
            String key = e.getKey();
            if (!key.endsWith("/**")) continue;
            String prefix = key.substring(0, key.length() - 2);            // "/journal/"
            if (path.startsWith(prefix) && path.length() > prefix.length()) {
                String target = e.getValue();
                return target.substring(0, target.length() - 2) + path.substring(prefix.length());
            }
        }
        return null;
    }

    public boolean isReact() {
        return "react".equalsIgnoreCase(version);
    }

    /** Full redirect target for a migrated Thymeleaf path, if React mode is on and the page is migrated. */
    public Optional<String> reactTargetFor(String path) {
        if (!isReact()) return Optional.empty();
        String route = REACT_PAGES.get(path);
        if (route == null) route = prefixRoute(path);
        if (route == null) return Optional.empty();
        String origin = reactOrigin == null ? "" : reactOrigin.replaceAll("/+$", "");
        return Optional.of(origin + route);
    }
}

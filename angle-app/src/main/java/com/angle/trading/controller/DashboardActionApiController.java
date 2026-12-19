package com.angle.trading.controller;

import com.angle.trading.bias.BiasWarmer;
import com.angle.trading.dashboard.DashboardActionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.Map;

/**
 * JSON twin of {@link DashboardActionController} for the React dashboard.
 *
 * Same URLs. Spring picks this controller when the request has NO
 * {@code HX-Request} header (React, curl); HTMX requests still go to the
 * fragment-returning controller. The React page re-fetches
 * /api/dashboard/summary after each action, so these only return a short
 * result message.
 */
@Slf4j
@RestController
@RequestMapping(value = "/api/dashboard/action", headers = "!HX-Request")
@RequiredArgsConstructor
public class DashboardActionApiController {

    private final DashboardActionService actions;

    // The action itself is logged by DashboardActionService; this line only
    // records that it came from the React UI (HTMX calls go to the other controller).
    @org.springframework.web.bind.annotation.ModelAttribute
    void logSource(jakarta.servlet.http.HttpServletRequest request) {
        log.debug("React dashboard action: {}", request.getRequestURI());
    }

    @PostMapping("/bias-module/{name}/toggle")
    public ResponseEntity<Map<String, Object>> biasModuleToggle(@PathVariable String name) {
        return actions.toggleBiasModule(name)
                .map(on -> ResponseEntity.ok(Map.<String, Object>of(
                        "ok", true, "module", name, "enabled", on,
                        "message", name + " → " + (on ? "ON" : "OFF"))))
                .orElseGet(() -> ResponseEntity.badRequest().body(Map.of(
                        "ok", false, "error", "unknown module: " + name)));
    }

    @PostMapping("/cache/warm")
    public Map<String, Object> cacheWarm() {
        return warmResult(actions.warmCache());
    }

    @PostMapping("/cache/clear")
    public Map<String, Object> cacheClear() {
        long dropped = actions.clearCache();
        return Map.of("ok", true, "dropped", dropped, "message", "Cleared " + dropped + " entries");
    }

    @PostMapping("/warmer/force")
    public Map<String, Object> warmerForce() {
        return warmResult(actions.forceWarm());
    }

    @PostMapping("/warmer/reset")
    public Map<String, Object> warmerReset() {
        actions.resetCircuit();
        return Map.of("ok", true, "message", "Circuit breaker reset");
    }

    @PostMapping("/reports/finalize")
    public Map<String, Object> reportsFinalize() throws IOException {
        String path = String.valueOf(actions.finalizeReport());
        return Map.of("ok", true, "path", path, "message", "Report written: " + path);
    }

    private static Map<String, Object> warmResult(BiasWarmer.WarmResult r) {
        return Map.of(
                "ok", r.failed() == 0,
                "total", r.total(),
                "succeeded", r.succeeded(),
                "failed", r.failed(),
                "message", r.total() == 0
                        ? "Nothing warmed (warmer skipped — market closed or circuit open)"
                        : r.succeeded() + " ok / " + r.failed() + " failed");
    }
}

package com.angle.trading.dashboard;

import com.angle.trading.bias.BiasWarmer;
import com.angle.trading.cache.CandleCache;
import com.angle.trading.config.BiasProperties;
import com.angle.trading.report.DailyReportService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;

/**
 * The dashboard card actions (cache, warmer, bias modules, reports).
 *
 * Shared by DashboardActionController (HTMX → HTML fragment) and
 * DashboardActionApiController (React → JSON), so both UIs do exactly the
 * same thing.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DashboardActionService {

    private final CandleCache candleCache;
    private final BiasWarmer biasWarmer;
    private final BiasProperties biasProperties;
    private final DailyReportService reportService;

    /** Flip one bias sub-module (vix / correlated / breadth / circuit). Empty if the name is unknown. */
    public Optional<Boolean> toggleBiasModule(String name) {
        boolean newState;
        switch (name.toLowerCase()) {
            case "vix" -> {
                newState = !biasProperties.getVix().isEnabled();
                biasProperties.getVix().setEnabled(newState);
            }
            case "correlated" -> {
                newState = !biasProperties.getCorrelated().isEnabled();
                biasProperties.getCorrelated().setEnabled(newState);
            }
            case "breadth" -> {
                newState = !biasProperties.getBreadth().isEnabled();
                biasProperties.getBreadth().setEnabled(newState);
            }
            case "circuit" -> {
                newState = !biasProperties.getWarmer().getCircuit().isEnabled();
                biasProperties.getWarmer().getCircuit().setEnabled(newState);
            }
            default -> {
                log.warn("Dashboard: unknown bias module '{}'", name);
                return Optional.empty();
            }
        }
        log.info("Dashboard: bias module '{}' → {}", name, newState ? "ON" : "OFF");
        return Optional.of(newState);
    }

    /** Warm the cache now (non-forced — respects circuit breaker). */
    public BiasWarmer.WarmResult warmCache() {
        BiasWarmer.WarmResult r = biasWarmer.warmNow(false);
        log.info("Dashboard: cache warm triggered — {} ok / {} failed", r.succeeded(), r.failed());
        return r;
    }

    /** Clear all cache entries. Returns how many were dropped. */
    public long clearCache() {
        long sizeBefore = candleCache.stats().size();
        candleCache.clear();
        log.info("Dashboard: cache cleared (dropped {} entries)", sizeBefore);
        return sizeBefore;
    }

    /** Force a warmer round bypassing the circuit breaker. */
    public BiasWarmer.WarmResult forceWarm() {
        BiasWarmer.WarmResult r = biasWarmer.warmNow(true);
        log.info("Dashboard: warmer FORCE-triggered — {} ok / {} failed", r.succeeded(), r.failed());
        return r;
    }

    /** Reset the circuit breaker to CLOSED. */
    public void resetCircuit() {
        biasWarmer.resetCircuit();
        log.info("Dashboard: warmer circuit breaker reset");
    }

    /** Finalize today's daily report — writes markdown to disk. */
    public Path finalizeReport() throws IOException {
        Path path = reportService.writeForToday();
        log.info("Dashboard: today's report finalized → {}", path);
        return path;
    }
}

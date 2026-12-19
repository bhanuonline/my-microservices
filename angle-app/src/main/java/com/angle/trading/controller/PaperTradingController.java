package com.angle.trading.controller;

import com.angle.trading.paper.PaperTradingSessionManager;
import com.angle.trading.paper.model.CreateSessionRequest;
import com.angle.trading.paper.model.ManualEntryRequest;
import com.angle.trading.paper.model.ManualExitRequest;
import com.angle.trading.paper.model.SessionSnapshot;
import com.angle.trading.strategy.StrategyRegistry;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * Paper-trading session lifecycle.
 *
 *   POST /api/paper/sessions
 *     Body: { "strategyName": "ob-retest", "sourceType": "replay-nifty-csv", "candlesPerSecond": 50 }
 *     Returns: SessionSnapshot (contains sessionId).
 *
 *   GET  /api/paper/sessions
 *     All sessions in this JVM.
 *
 *   GET  /api/paper/sessions/{id}
 *     Snapshot of one session — poll this to watch trades happen live.
 *
 *   POST /api/paper/sessions/{id}/stop
 *     Force-stops a session and closes any open position at the last price.
 *
 *   GET  /api/paper/strategies
 *     Strategy names for the "New Session" dropdown (React page).
 *
 * Bad input (unknown session, missing symbolToken, …) → 400 {error}.
 */
@RestController
@RequestMapping("/api/paper")
@RequiredArgsConstructor
public class PaperTradingController {

    private final PaperTradingSessionManager manager;
    private final StrategyRegistry strategyRegistry;

    @GetMapping("/strategies")
    public List<String> strategies() {
        return strategyRegistry.availableNames().stream().sorted().toList();
    }

    @PostMapping("/sessions")
    public SessionSnapshot create(@RequestBody CreateSessionRequest req) {
        return manager.create(req);
    }

    @GetMapping("/sessions")
    public List<SessionSnapshot> list() {
        return manager.list();
    }

    @GetMapping("/sessions/{id}")
    public SessionSnapshot get(@PathVariable String id) {
        return manager.get(id);
    }

    @PostMapping("/sessions/{id}/stop")
    public SessionSnapshot stop(@PathVariable String id) {
        return manager.stop(id);
    }

    @PostMapping("/sessions/{id}/enter")
    public SessionSnapshot enter(@PathVariable String id, @RequestBody ManualEntryRequest req) {
        return manager.manualEnter(id, req.direction(), req.entry(), req.stop(), req.target(), req.rationale());
    }

    @PostMapping("/sessions/{id}/exit")
    public SessionSnapshot exit(@PathVariable String id, @RequestBody ManualExitRequest req) {
        return manager.manualExit(id, req.exitPrice());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, Object>> badRequest(IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(Map.of("ok", false, "error", String.valueOf(e.getMessage())));
    }
}

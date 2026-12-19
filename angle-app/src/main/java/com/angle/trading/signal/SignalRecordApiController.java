package com.angle.trading.signal;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * JSON API for the React signal-history page (the calculator itself is still Thymeleaf).
 *
 *   GET    /api/signal-records?page=&market=&symbol=&from=&to=  → one page of records (no stateJson)
 *   GET    /api/signal-records/{id}   → one record incl. stateJson (calculator "Load")
 *   POST   /api/signal-records        → create  (body: SignalRecordRequest) → { id }
 *   PUT    /api/signal-records/{id}   → update
 *   DELETE /api/signal-records/{id}
 */
@Slf4j
@RestController
@RequestMapping("/api/signal-records")
@RequiredArgsConstructor
public class SignalRecordApiController {

    private static final int PAGE_SIZE = 10;

    private final SignalRecordRepository repo;

    /** History row — the calculator's stateJson blob is left out (only "Load" needs it). */
    public record RecordRow(Long id, String market, String symbol, LocalDate tradeDate, String note,
                            String overallSignal, Integer overallSum, Instant createdAt, Instant updatedAt) {
        static RecordRow of(SignalRecordEntity e) {
            return new RecordRow(e.getId(), e.getMarket(), e.getSymbol(), e.getTradeDate(), e.getNote(),
                    e.getOverallSignal(), e.getOverallSum(), e.getCreatedAt(), e.getUpdatedAt());
        }
    }

    @GetMapping
    public Map<String, Object> history(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(required = false) String market,
            @RequestParam(required = false) String symbol,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {

        PageRequest pageable = PageRequest.of(Math.max(page, 0), PAGE_SIZE,
                Sort.by(Sort.Direction.DESC, "tradeDate", "createdAt"));
        Page<SignalRecordEntity> result = repo.findAll(SignalRecordController.filters(market, symbol, from, to), pageable);

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("records",     result.getContent().stream().map(RecordRow::of).toList());
        m.put("totalPages",  result.getTotalPages());
        m.put("totalItems",  result.getTotalElements());
        m.put("currentPage", page);
        m.put("markets",     SignalRecordController.MARKETS);
        return m;
    }

    /** Full record for the calculator, plus the market list for its dropdown. */
    @GetMapping("/{id}")
    public ResponseEntity<Map<String, Object>> get(@PathVariable Long id) {
        return repo.findById(id).<ResponseEntity<Map<String, Object>>>map(r -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id",        r.getId());
            m.put("market",    r.getMarket());
            m.put("symbol",    r.getSymbol());
            m.put("tradeDate", r.getTradeDate());
            m.put("note",      r.getNote() != null ? r.getNote() : "");
            m.put("stateJson", r.getStateJson());
            return ResponseEntity.ok(m);
        }).orElse(ResponseEntity.notFound().build());
    }

    @GetMapping("/markets")
    public java.util.List<String> markets() {
        return SignalRecordController.MARKETS;
    }

    @PostMapping
    public Map<String, Object> create(@RequestBody SignalRecordRequest req) {
        validate(req);
        SignalRecordEntity e = new SignalRecordEntity();
        SignalRecordController.applyRequest(e, req);
        e.setCreatedAt(Instant.now());
        repo.save(e);
        log.info("Signal record {} created (React) market={} symbol={}", e.getId(), e.getMarket(), e.getSymbol());
        return Map.of("ok", true, "id", e.getId());
    }

    @PutMapping("/{id}")
    public ResponseEntity<Map<String, Object>> update(@PathVariable Long id, @RequestBody SignalRecordRequest req) {
        validate(req);
        return repo.findById(id).<ResponseEntity<Map<String, Object>>>map(e -> {
            SignalRecordController.applyRequest(e, req);
            repo.save(e);
            log.info("Signal record {} updated (React)", id);
            return ResponseEntity.ok(Map.of("ok", true, "id", id));
        }).orElse(ResponseEntity.notFound().build());
    }

    private static void validate(SignalRecordRequest req) {
        if (req.tradeDate() == null || req.tradeDate().isBlank()) throw new IllegalArgumentException("Pick a date first");
        try {
            LocalDate.parse(req.tradeDate());
        } catch (java.time.format.DateTimeParseException ex) {
            throw new IllegalArgumentException("Invalid date: " + req.tradeDate());
        }
        if (req.market() == null || !SignalRecordController.MARKETS.contains(req.market()))
            throw new IllegalArgumentException("Unknown market: " + req.market());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, Object>> badRequest(IllegalArgumentException ex) {
        return ResponseEntity.badRequest().body(Map.of("ok", false, "error", String.valueOf(ex.getMessage())));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Map<String, Object>> delete(@PathVariable Long id) {
        if (!repo.existsById(id)) return ResponseEntity.notFound().build();
        repo.deleteById(id);
        log.info("Signal record {} deleted (React)", id);
        return ResponseEntity.ok(Map.of("ok", true, "message", "Record deleted."));
    }
}

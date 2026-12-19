package com.angle.trading.journal;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * JSON API for the React trade journal.
 *
 *   GET    /api/journal?outcome=&segment=&q=   → { trades, total, wins, losses, opens, winRate, totalPnl }
 *   GET    /api/journal/options                → dropdown/checkbox values for the form
 *   GET    /api/journal/{id}                   → one trade
 *   POST   /api/journal                        → create  (body: TradeInput) → saved trade
 *   PUT    /api/journal/{id}                   → update  (body: TradeInput) → saved trade
 *   DELETE /api/journal/{id}                   → delete
 *
 * The body is a dedicated record, not the entity, so a caller cannot set id,
 * outcome, P&L or timestamps — those are always computed server-side.
 * Validation errors → 400 {error}.
 */
@RestController
@RequestMapping("/api/journal")
@RequiredArgsConstructor
public class TradeJournalApiController {

    private final TradeJournalService service;

    /** User-editable fields only. Dates: ISO local date-time, e.g. 2026-10-30T09:20. */
    public record TradeInput(
            String symbol, String segment, String tradeType,
            BigDecimal entryPrice, LocalDateTime entryDateTime,
            BigDecimal exitPrice, LocalDateTime exitDateTime,
            BigDecimal stopLoss, BigDecimal target,
            Integer quantity, Integer lotSize, String timeframe,
            List<String> indicators,
            String strategy, String reasonForEntry, String marketCondition, String emotionalState,
            String notes) {

        TradeJournalEntity toEntity() {
            TradeJournalEntity t = new TradeJournalEntity();
            t.setSymbol(trim(symbol));
            t.setSegment(segment);
            t.setTradeType(tradeType);
            t.setEntryPrice(entryPrice);
            t.setEntryDateTime(entryDateTime);
            t.setExitPrice(exitPrice);
            t.setExitDateTime(exitDateTime);
            t.setStopLoss(stopLoss);
            t.setTarget(target);
            t.setQuantity(quantity);
            t.setLotSize(lotSize);
            t.setTimeframe(timeframe);
            t.setStrategy(trim(strategy));
            t.setReasonForEntry(trim(reasonForEntry));
            t.setMarketCondition(blankToNull(marketCondition));
            t.setEmotionalState(blankToNull(emotionalState));
            t.setNotes(trim(notes));
            TradeJournalService.validate(t);
            return t;
        }

        String[] indicatorArray() {
            return indicators == null ? null : indicators.toArray(String[]::new);
        }

        private static String trim(String s) { return s == null ? null : s.trim(); }
        private static String blankToNull(String s) { return s == null || s.isBlank() ? null : s; }
    }

    @GetMapping
    public Map<String, Object> list(@RequestParam(required = false) String outcome,
                                    @RequestParam(required = false) String segment,
                                    @RequestParam(required = false) String q) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("trades", service.list(outcome, segment, q));
        m.putAll(service.stats());
        return m;
    }

    @GetMapping("/options")
    public Map<String, Object> options() {
        return service.formOptions();
    }

    @GetMapping("/{id}")
    public TradeJournalEntity get(@PathVariable Long id) {
        return service.get(id);
    }

    @PostMapping
    public TradeJournalEntity create(@RequestBody TradeInput in) {
        return service.create(in.toEntity(), in.indicatorArray());
    }

    @PutMapping("/{id}")
    public TradeJournalEntity update(@PathVariable Long id, @RequestBody TradeInput in) {
        return service.update(id, in.toEntity(), in.indicatorArray());
    }

    @DeleteMapping("/{id}")
    public Map<String, Object> delete(@PathVariable Long id) {
        service.delete(id);
        return Map.of("ok", true, "message", "Trade deleted.");
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, Object>> badRequest(IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(Map.of("ok", false, "error", e.getMessage()));
    }
}

package com.angle.trading.journal;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Manual trade journal — shared by TradeJournalController (Thymeleaf) and
 * TradeJournalApiController (React), so both compute P&L/outcome identically.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TradeJournalService {

    public static final List<String> SEGMENTS   = List.of("NSE", "BSE", "MCX", "NFO", "BFO", "CDS");
    public static final List<String> TIMEFRAMES = List.of("1m", "3m", "5m", "15m", "30m", "1h", "1d");
    public static final List<String> CONDITIONS = List.of("Trending", "Sideways", "Volatile", "Choppy");
    public static final List<String> EMOTIONS   = List.of("Calm", "Confident", "Anxious", "FOMO", "Greedy", "Fearful", "Neutral");
    public static final List<String> INDICATORS = List.of("RSI", "MACD", "ADX", "+DI/-DI", "EMA", "SMA", "VWAP",
            "Bollinger Bands", "Supertrend", "Stochastic", "ATR", "ORB", "OB/FVG");

    private final TradeJournalRepository repo;

    /** Filter precedence matches the old page: search, then outcome, then segment. */
    public List<TradeJournalEntity> list(String outcome, String segment, String q) {
        if (q != null && !q.isBlank())             return repo.searchBySymbol(q.trim());
        if (outcome != null && !outcome.isBlank()) return repo.findByOutcomeOrderByEntryDateTimeDesc(outcome);
        if (segment != null && !segment.isBlank()) return repo.findBySegmentOrderByEntryDateTimeDesc(segment);
        return repo.findAllByOrderByEntryDateTimeDesc();
    }

    /** Header counters (over ALL trades, not the filtered list). */
    public Map<String, Object> stats() {
        long wins   = repo.countByOutcome("WIN");
        long losses = repo.countByOutcome("LOSS");
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("total",    repo.count());
        m.put("wins",     wins);
        m.put("losses",   losses);
        m.put("opens",    repo.countByOutcome("OPEN"));
        m.put("winRate",  (wins + losses) == 0 ? 0 : Math.round(100.0 * wins / (wins + losses)));
        m.put("totalPnl", repo.totalPnl().setScale(2, RoundingMode.HALF_UP));
        return m;
    }

    public Map<String, Object> formOptions() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("segments",      SEGMENTS);
        m.put("timeframes",    TIMEFRAMES);
        m.put("conditions",    CONDITIONS);
        m.put("emotions",      EMOTIONS);
        m.put("allIndicators", INDICATORS);
        return m;
    }

    public TradeJournalEntity get(Long id) {
        return repo.findById(id).orElseThrow(() -> new IllegalArgumentException("Trade not found: " + id));
    }

    public static List<String> indicatorList(TradeJournalEntity t) {
        return t.getIndicatorsUsed() != null && !t.getIndicatorsUsed().isBlank()
                ? Arrays.asList(t.getIndicatorsUsed().split(","))
                : List.of();
    }

    /** Create from user-editable fields. */
    public TradeJournalEntity create(TradeJournalEntity form, String[] indicators) {
        TradeJournalEntity t = new TradeJournalEntity();
        copyEditable(form, t, indicators);
        t.setCreatedAt(Instant.now());
        t.setUpdatedAt(Instant.now());
        computeOutcome(t);
        TradeJournalEntity saved = repo.save(t);
        log.info("Journal: trade {} created ({} {})", saved.getId(), saved.getTradeType(), saved.getSymbol());
        return saved;
    }

    /** Update only user-editable fields; outcome/P&L are recomputed. */
    public TradeJournalEntity update(Long id, TradeJournalEntity form, String[] indicators) {
        TradeJournalEntity existing = get(id);
        copyEditable(form, existing, indicators);
        existing.setUpdatedAt(Instant.now());
        computeOutcome(existing);
        log.info("Journal: trade {} updated", id);
        return repo.save(existing);
    }

    public void delete(Long id) {
        repo.deleteById(id);
        log.info("Journal: trade {} deleted", id);
    }

    /**
     * Required-field checks for JSON callers (the HTML form relies on browser
     * `required`). Messages are shown to the user as-is.
     */
    public static void validate(TradeJournalEntity f) {
        if (f.getSymbol() == null || f.getSymbol().isBlank())       throw new IllegalArgumentException("Symbol is required");
        if (f.getSegment() == null || f.getSegment().isBlank())     throw new IllegalArgumentException("Segment is required");
        if (!"BUY".equals(f.getTradeType()) && !"SELL".equals(f.getTradeType()))
                                                                     throw new IllegalArgumentException("Trade type must be BUY or SELL");
        if (f.getEntryPrice() == null || f.getEntryPrice().signum() <= 0)
                                                                     throw new IllegalArgumentException("Entry price must be greater than 0");
        if (f.getEntryDateTime() == null)                            throw new IllegalArgumentException("Entry date/time is required");
        if (f.getQuantity() == null || f.getQuantity() <= 0)        throw new IllegalArgumentException("Quantity must be greater than 0");
        if (f.getTimeframe() == null || f.getTimeframe().isBlank()) throw new IllegalArgumentException("Timeframe is required");
    }

    private static void copyEditable(TradeJournalEntity from, TradeJournalEntity to, String[] indicators) {
        to.setSymbol(from.getSymbol());
        to.setSegment(from.getSegment());
        to.setTradeType(from.getTradeType());
        to.setEntryPrice(from.getEntryPrice());
        to.setEntryDateTime(from.getEntryDateTime());
        to.setExitPrice(from.getExitPrice());
        to.setExitDateTime(from.getExitDateTime());
        to.setStopLoss(from.getStopLoss());
        to.setTarget(from.getTarget());
        to.setQuantity(from.getQuantity());
        to.setLotSize(from.getLotSize());
        to.setTimeframe(from.getTimeframe());
        to.setIndicatorsUsed(indicators != null ? String.join(",", indicators) : "");
        to.setStrategy(from.getStrategy());
        to.setReasonForEntry(from.getReasonForEntry());
        to.setMarketCondition(from.getMarketCondition());
        to.setEmotionalState(from.getEmotionalState());
        to.setNotes(from.getNotes());
    }

    static void computeOutcome(TradeJournalEntity t) {
        if (t.getExitPrice() == null || t.getQuantity() == null) {
            t.setOutcome("OPEN");
            t.setPnl(null);
            t.setPnlPercent(null);
            return;
        }
        BigDecimal diff = "SELL".equals(t.getTradeType())
                ? t.getEntryPrice().subtract(t.getExitPrice())
                : t.getExitPrice().subtract(t.getEntryPrice());

        BigDecimal pnl = diff.multiply(BigDecimal.valueOf(t.getQuantity()));
        t.setPnl(pnl.setScale(2, RoundingMode.HALF_UP));

        BigDecimal pct = diff.divide(t.getEntryPrice(), 6, RoundingMode.HALF_UP)
                             .multiply(BigDecimal.valueOf(100))
                             .setScale(2, RoundingMode.HALF_UP);
        t.setPnlPercent(pct);

        int cmp = pnl.compareTo(BigDecimal.ZERO);
        t.setOutcome(cmp > 0 ? "WIN" : cmp < 0 ? "LOSS" : "BREAKEVEN");
    }
}

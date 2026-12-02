package com.angle.trading.adx;

import com.angle.trading.analysis.MarketCalendarService;
import com.angle.trading.broker.model.Candle;
import com.angle.trading.broker.model.Interval;
import com.angle.trading.indicator.AverageDirectionalIndex;
import com.angle.trading.indicator.AverageDirectionalIndex.AdxDiValue;
import com.angle.trading.marketdata.MarketDataService;
import com.angle.trading.marketdata.model.Instrument;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Daily ADX(+DI/−DI) series for a stock, persisted in adx_daily.
 *
 * Read path:
 *   1. If the range ends before today and adx_daily already has every trading day
 *      in it → serve straight from DB (no broker call).
 *   2. Otherwise fetch ONE_DAY candles from (from − warm-up) … to, compute ADX,
 *      upsert the completed days into adx_daily and return.
 *
 * Today's bar is still forming, so it is returned with live=true and never saved.
 */
@Slf4j
@Service
public class AdxSeriesService {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final BigDecimal TWENTY      = BigDecimal.valueOf(20);
    private static final BigDecimal TWENTY_FIVE = BigDecimal.valueOf(25);
    private static final BigDecimal FORTY       = BigDecimal.valueOf(40);

    private final MarketDataService marketData;
    private final MarketCalendarService calendar;
    private final AdxDailyRepository repo;
    private final TransactionTemplate tx;

    public AdxSeriesService(MarketDataService marketData,
                            MarketCalendarService calendar,
                            AdxDailyRepository repo,
                            PlatformTransactionManager txManager) {
        this.marketData = marketData;
        this.calendar   = calendar;
        this.repo       = repo;
        this.tx         = new TransactionTemplate(txManager);
    }

    public AdxSeriesDto getSeries(Instrument inst, LocalDate from, LocalDate to, int period) {
        LocalDate today = LocalDate.now(IST);
        if (to.isAfter(today)) to = today;
        LocalDate lastCompleted = to.isBefore(today) ? to : today.minusDays(1);
        boolean wantsToday = !to.isBefore(today) && isTradingDay(inst, today);

        // ── 1. Try DB ────────────────────────────────────────────────
        if (!wantsToday && !lastCompleted.isBefore(from)) {
            List<AdxDailyEntity> rows = repo.findBySymbolAndPeriodAndTradeDateBetweenOrderByTradeDateAsc(
                    inst.symbol(), period, from, lastCompleted);
            if (coversAllTradingDays(inst, rows, from, lastCompleted)) {
                List<AdxSeriesDto.Point> pts = rows.stream()
                        .map(r -> point(r.getTradeDate(), r.getClosePrice(), r.getAdx(),
                                r.getPlusDi(), r.getMinusDi(), false))
                        .toList();
                log.debug("ADX series DB hit: {} {} rows", inst.symbol(), pts.size());
                return dto(inst, period, from, to, "DB", pts);
            }
        }

        // ── 2. Compute from candles ──────────────────────────────────
        LocalDate fetchFrom = from.minusDays(warmupDays(period));
        List<Candle> candles = marketData.getCandles(
                "ANGEL", inst.exchange(), inst.token(), Interval.ONE_DAY, fetchFrom, to);
        List<AdxDiValue> values = new AverageDirectionalIndex(period).computeWithDi(candles);

        List<AdxSeriesDto.Point> pts = new ArrayList<>();
        for (int i = 0; i < candles.size(); i++) {
            AdxDiValue v = values.get(i);
            LocalDate d = candles.get(i).timestamp().atZone(IST).toLocalDate();
            if (d.isBefore(from) || d.isAfter(to) || v == null || v.adx() == null) continue;
            pts.add(point(d, candles.get(i).close(), v.adx(), v.plusDi(), v.minusDi(), !d.isBefore(today)));
        }

        save(inst, period, from, lastCompleted, pts);
        return dto(inst, period, from, to, "COMPUTED", pts);
    }

    // ─────────────────────────────────────────────────────────────────

    private void save(Instrument inst, int period, LocalDate from, LocalDate lastCompleted,
                      List<AdxSeriesDto.Point> pts) {
        List<AdxDailyEntity> entities = pts.stream()
                .filter(p -> !p.live())
                .map(p -> {
                    AdxDailyEntity e = new AdxDailyEntity();
                    e.setSymbol(inst.symbol());
                    e.setToken(inst.token());
                    e.setPeriod(period);
                    e.setTradeDate(p.date());
                    e.setClosePrice(p.close());
                    e.setAdx(p.adx());
                    e.setPlusDi(p.plusDi());
                    e.setMinusDi(p.minusDi());
                    e.setComputedAt(Instant.now());
                    return e;
                })
                .toList();
        if (entities.isEmpty() || lastCompleted.isBefore(from)) return;
        try {
            tx.executeWithoutResult(s -> {
                repo.deleteRange(inst.symbol(), period, from, lastCompleted);
                repo.saveAll(entities);
            });
            log.debug("ADX series saved {} rows for {}", entities.size(), inst.symbol());
        } catch (Exception e) {
            // Best effort — the response is still correct without persistence.
            log.warn("ADX series DB save failed for {}: {}", inst.symbol(), e.getMessage());
        }
    }

    /** True when DB has a row for every trading day (per market calendar) in [from, to]. */
    private boolean coversAllTradingDays(Instrument inst, List<AdxDailyEntity> rows,
                                         LocalDate from, LocalDate to) {
        if (rows.isEmpty()) return false;
        Set<LocalDate> have = new HashSet<>();
        rows.forEach(r -> have.add(r.getTradeDate()));
        LocalDate d = calendar.nextTradingDay(inst.exchange(), from);
        while (!d.isAfter(to)) {
            if (!have.contains(d)) return false;
            d = calendar.nextTradingDay(inst.exchange(), d.plusDays(1));
        }
        return true;
    }

    private boolean isTradingDay(Instrument inst, LocalDate date) {
        return calendar.nextTradingDay(inst.exchange(), date).equals(date);
    }

    /**
     * Calendar days of extra history so Wilder smoothing settles before `from`.
     * ADX needs ~2×period bars to start and ~100 bars to stabilise; 1 trading day ≈ 1.45 calendar days.
     */
    static int warmupDays(int period) {
        return Math.max(200, period * 15);
    }

    static AdxSeriesDto.Point point(LocalDate d, BigDecimal close, BigDecimal adx,
                                    BigDecimal plusDi, BigDecimal minusDi, boolean live) {
        return new AdxSeriesDto.Point(d, r2(close), r2(adx), r2(plusDi), r2(minusDi),
                strength(adx), direction(plusDi, minusDi), live);
    }

    static String strength(BigDecimal adx) {
        if (adx == null) return null;
        if (adx.compareTo(TWENTY) < 0)      return "RANGING";
        if (adx.compareTo(TWENTY_FIVE) < 0) return "DEVELOPING";
        if (adx.compareTo(FORTY) < 0)       return "TRENDING";
        return "VERY_STRONG";
    }

    static String direction(BigDecimal plusDi, BigDecimal minusDi) {
        if (plusDi == null || minusDi == null) return null;
        int c = plusDi.compareTo(minusDi);
        return c > 0 ? "BULLISH" : c < 0 ? "BEARISH" : "NEUTRAL";
    }

    private static BigDecimal r2(BigDecimal v) {
        return v == null ? null : v.setScale(2, RoundingMode.HALF_UP);
    }

    private static AdxSeriesDto dto(Instrument inst, int period, LocalDate from, LocalDate to,
                                    String source, List<AdxSeriesDto.Point> pts) {
        AdxSeriesDto.Point latest = pts.isEmpty() ? null : pts.get(pts.size() - 1);
        return new AdxSeriesDto(inst.symbol(), inst.token(), inst.name(), Interval.ONE_DAY.name(),
                period, from, to, source, latest, pts);
    }
}

package com.angle.trading.heatmap;

import com.angle.trading.broker.model.Candle;
import com.angle.trading.broker.model.Interval;
import com.angle.trading.heatmap.HeatmapDtos.RunStatus;
import com.angle.trading.heatmap.HeatmapDtos.Signal;
import com.angle.trading.indicator.AverageDirectionalIndex;
import com.angle.trading.indicator.AverageTrueRange;
import com.angle.trading.indicator.ExponentialMovingAverage;
import com.angle.trading.indicator.MACD;
import com.angle.trading.indicator.RelativeStrengthIndex;
import com.angle.trading.indicator.SimpleMovingAverage;
import com.angle.trading.indicator.SuperTrend;
import com.angle.trading.marketdata.InstrumentMasterService;
import com.angle.trading.marketdata.MarketDataService;
import com.angle.trading.marketdata.model.Instrument;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Computes the end-of-day indicator snapshot for every index constituent and stores it
 * in stock_daily_snapshot.
 *
 * Runs one symbol at a time on a single background thread: AngelClient already
 * rate-limits candle calls (2/s), and daily candles already in candle_history are
 * served from cache, so a normal post-market run takes seconds.
 */
@Slf4j
@Service
public class HeatmapSnapshotService {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final MathContext MC = MathContext.DECIMAL64;

    private final IndexConstituentRepository constituents;
    private final StockDailySnapshotRepository snapshots;
    private final InstrumentMasterService instruments;
    private final MarketDataService marketData;
    private final HeatmapProperties props;

    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "heatmap-snapshot");
        t.setDaemon(true);
        return t;
    });

    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicInteger total = new AtomicInteger();
    private final AtomicInteger done = new AtomicInteger();
    private final List<String> failed = Collections.synchronizedList(new ArrayList<>());
    private volatile Instant startedAt;
    private volatile Instant finishedAt;

    public HeatmapSnapshotService(IndexConstituentRepository constituents,
                                  StockDailySnapshotRepository snapshots,
                                  InstrumentMasterService instruments,
                                  MarketDataService marketData,
                                  HeatmapProperties props) {
        this.constituents = constituents;
        this.snapshots = snapshots;
        this.instruments = instruments;
        this.marketData = marketData;
        this.props = props;
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }

    /** Starts a background run over every unique constituent. Returns false if one is already running. */
    public boolean startRun() {
        if (!running.compareAndSet(false, true)) return false;
        List<String> symbols = constituents.findDistinctSymbols();
        total.set(symbols.size());
        done.set(0);
        failed.clear();
        startedAt = Instant.now();
        finishedAt = null;
        executor.submit(() -> {
            try {
                log.info("Heatmap snapshot: starting {} symbols", symbols.size());
                for (String sym : symbols) {
                    if (Thread.currentThread().isInterrupted()) break;
                    try {
                        if (!computeAndSave(sym)) failed.add(sym);
                    } catch (Exception e) {
                        log.warn("Heatmap snapshot failed for {}: {}", sym, e.getMessage());
                        failed.add(sym);
                    }
                    done.incrementAndGet();
                }
                log.info("Heatmap snapshot: finished {} symbols, {} failed {}", symbols.size(), failed.size(), failed);
            } finally {
                finishedAt = Instant.now();
                running.set(false);
            }
        });
        return true;
    }

    public RunStatus status() {
        List<String> f;
        synchronized (failed) { f = List.copyOf(failed); }
        return new RunStatus(running.get(), total.get(), done.get(), f.size(), startedAt, finishedAt, f);
    }

    /**
     * Computes and upserts today's snapshot for one NSE symbol (without -EQ).
     * @return false when the instrument or its candles can't be found
     */
    public boolean computeAndSave(String symbol) {
        Instrument inst = instruments.findBySymbol(symbol + "-EQ").orElse(null);
        if (inst == null) {
            log.warn("Heatmap snapshot: no NSE instrument for {}-EQ", symbol);
            return false;
        }
        LocalDate to = LocalDate.now(IST);
        List<Candle> candles = marketData.getCandles(
                "ANGEL", inst.exchange(), inst.token(), Interval.ONE_DAY, to.minusDays(props.getLookbackDays()), to);
        if (candles == null || candles.size() < 30) {
            log.warn("Heatmap snapshot: only {} daily candles for {}", candles == null ? 0 : candles.size(), symbol);
            return false;
        }

        StockDailySnapshotEntity s = compute(symbol, candles);
        StockDailySnapshotEntity row = snapshots.findBySymbolAndTradeDate(symbol, s.getTradeDate()).orElse(s);
        if (row != s) {
            s.setId(row.getId());
        }
        snapshots.save(s);
        return true;
    }

    /** Pure computation from daily candles (oldest first). Package-private for tests. */
    static StockDailySnapshotEntity compute(String symbol, List<Candle> candles) {
        int n = candles.size(), last = n - 1;
        Candle c = candles.get(last);

        List<BigDecimal> ema20  = new ExponentialMovingAverage(20).compute(candles);
        List<BigDecimal> ema50  = new ExponentialMovingAverage(50).compute(candles);
        List<BigDecimal> ema200 = new ExponentialMovingAverage(200).compute(candles);
        List<BigDecimal> sma200 = new SimpleMovingAverage(200).compute(candles);
        List<BigDecimal> rsi    = new RelativeStrengthIndex(14).compute(candles);
        List<BigDecimal> atr    = new AverageTrueRange(14).compute(candles);
        List<AverageDirectionalIndex.AdxDiValue> adx = new AverageDirectionalIndex(14).computeWithDi(candles);
        List<MACD.MacdValue> macd = new MACD(12, 26, 9).computeSeries(candles);
        List<SuperTrend.Value> st = new SuperTrend(10, 3.0).compute(candles);

        StockDailySnapshotEntity s = new StockDailySnapshotEntity();
        s.setSymbol(symbol);
        s.setTradeDate(c.timestamp().atZone(IST).toLocalDate());
        s.setClose(c.close());
        AverageDirectionalIndex.AdxDiValue a = adx.get(last);
        if (a != null) {
            s.setAdx(r4(a.adx()));
            s.setPlusDi(r4(a.plusDi()));
            s.setMinusDi(r4(a.minusDi()));
        }
        s.setEma20(r4(at(ema20, last)));
        s.setEma50(r4(at(ema50, last)));
        // EMA 200 needs ~200 bars to mean anything; leave it empty for young listings.
        s.setEma200(n >= 200 ? r4(at(ema200, last)) : null);
        BigDecimal smaNow = at(sma200, last);
        s.setSma200(r4(smaNow));
        BigDecimal smaPrev = last >= 20 ? at(sma200, last - 20) : null;
        s.setSma200Rising(smaNow != null && smaPrev != null ? smaNow.compareTo(smaPrev) > 0 : null);
        s.setRsi14(r4(at(rsi, last)));
        s.setAtr14(r4(at(atr, last)));

        MACD.MacdValue m = at(macd, last);
        s.setMacdAboveSignal(m != null && m.macd() != null && m.signal() != null
                ? m.macd().compareTo(m.signal()) > 0 : null);
        SuperTrend.Value sv = at(st, last);
        s.setSupertrendBuy(sv != null && sv.line() != null ? sv.bullish() : null);

        // Volume vs average of the previous 20 sessions
        if (n > 20) {
            long sum = 0;
            for (int i = last - 20; i < last; i++) sum += candles.get(i).volume();
            if (sum > 0) {
                s.setVolumeRatio(BigDecimal.valueOf(c.volume())
                        .divide(BigDecimal.valueOf(sum / 20.0), 4, RoundingMode.HALF_UP));
            }
        }

        // 52-week high ≈ last 250 sessions
        BigDecimal hi = null;
        for (int i = Math.max(0, n - 250); i < n; i++) {
            BigDecimal h = candles.get(i).high();
            if (hi == null || h.compareTo(hi) > 0) hi = h;
        }
        s.setHigh52w(hi);
        if (hi != null && hi.signum() > 0) {
            s.setOffHighPct(hi.subtract(c.close()).divide(hi, MC).multiply(BigDecimal.valueOf(100))
                    .setScale(4, RoundingMode.HALF_UP));
        }

        Signal shortTerm = SignalEngine.shortTerm(s);
        Signal longTerm = SignalEngine.longTerm(s);
        s.setStScore(shortTerm.score());
        s.setStVerdict(shortTerm.verdict());
        s.setLtScore(longTerm.score());
        s.setLtVerdict(longTerm.verdict());
        s.setComputedAt(Instant.now());
        return s;
    }

    private static <T> T at(List<T> list, int i) {
        return list != null && i >= 0 && i < list.size() ? list.get(i) : null;
    }

    private static BigDecimal r4(BigDecimal v) {
        return v == null ? null : v.setScale(4, RoundingMode.HALF_UP);
    }
}

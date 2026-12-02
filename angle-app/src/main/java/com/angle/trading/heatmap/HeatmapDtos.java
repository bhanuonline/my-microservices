package com.angle.trading.heatmap;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** Response records for the heatmap APIs. */
public final class HeatmapDtos {

    private HeatmapDtos() {}

    public record Reason(int points, String text) {}

    public record PlanItem(String label, String value) {}

    /**
     * @param verdict STRONG_BUY / BUY / HOLD / SELL / STRONG_SELL
     * @param label   human label, e.g. "Strong buy"
     */
    public record Signal(int score, int max, String verdict, String label,
                         List<Reason> reasons, String note, List<PlanItem> plan) {}

    public record StockRow(
            String symbol, String company, String sector, boolean hasData, LocalDate tradeDate,
            BigDecimal close, BigDecimal adx, BigDecimal plusDi, BigDecimal minusDi,
            BigDecimal ema20, BigDecimal ema50, BigDecimal ema200,
            BigDecimal sma200, Boolean sma200Rising, BigDecimal rsi14,
            Boolean macdAboveSignal, Boolean supertrendBuy, BigDecimal atr14,
            BigDecimal volumeRatio, BigDecimal high52w, BigDecimal offHighPct,
            String stack, Signal shortTerm, Signal longTerm) {}

    public record IndexDetail(String code, String name, LocalDate asOf, int count, int withData,
                              List<StockRow> rows) {}

    public record IndexSummary(
            String code, String name, int count, int withData, BigDecimal avgAdx,
            int bull, int bear, int ranging,
            int pctAboveEma20, int pctAboveEma50, int pctAboveEma200, int pctAboveDma,
            int stBuy, int stSell, int ltBuy, int ltSell) {}

    public record Stats(int uniqueStocks, int withData, int trending, int aboveEma200,
                        int aboveDma, int bullishStack) {}

    public record Overview(LocalDate asOf, Stats stats, List<IndexSummary> indices, RunStatus run) {}

    public record RunStatus(boolean running, int total, int done, int failed,
                            Instant startedAt, Instant finishedAt, List<String> failedSymbols) {}
}

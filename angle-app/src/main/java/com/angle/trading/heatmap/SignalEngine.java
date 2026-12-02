package com.angle.trading.heatmap;

import com.angle.trading.heatmap.HeatmapDtos.PlanItem;
import com.angle.trading.heatmap.HeatmapDtos.Reason;
import com.angle.trading.heatmap.HeatmapDtos.Signal;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Rule-based Buy / Hold / Sell scores, exactly as specified in the heatmap design
 * ("How the signals work").
 *
 * Score ≥ 5 Strong buy · 3–4 Buy · −2…2 Hold · −3…−4 Sell · ≤ −5 Strong sell.
 * Short term (swing, 2–6 weeks) max 8; long term (positional, 6–12 months+) max 7.
 * A missing indicator contributes 0 points with an "n/a" reason.
 *
 * Pure functions — no Spring, easy to unit-test.
 */
public final class SignalEngine {

    private SignalEngine() {}

    // ── Verdicts ─────────────────────────────────────────────────────

    public static String verdictOf(int score) {
        if (score >= 5)  return "STRONG_BUY";
        if (score >= 3)  return "BUY";
        if (score <= -5) return "STRONG_SELL";
        if (score <= -3) return "SELL";
        return "HOLD";
    }

    public static String label(String verdict) {
        return switch (verdict) {
            case "STRONG_BUY"  -> "Strong buy";
            case "BUY"         -> "Buy";
            case "SELL"        -> "Sell";
            case "STRONG_SELL" -> "Strong sell";
            default            -> "Hold";
        };
    }

    public static boolean isBuy(String v)  { return "BUY".equals(v) || "STRONG_BUY".equals(v); }
    public static boolean isSell(String v) { return "SELL".equals(v) || "STRONG_SELL".equals(v); }

    /** Bullish 20 &gt; 50 &gt; 200 / Bearish / Mixed, or null when data is missing. */
    public static String stack(StockDailySnapshotEntity s) {
        Double c = d(s.getClose()), e20 = d(s.getEma20()), e50 = d(s.getEma50()), e200 = d(s.getEma200());
        if (c == null || e20 == null || e50 == null || e200 == null) return null;
        if (c > e20 && e20 > e50 && e50 > e200) return "BULLISH";
        if (c < e20 && e20 < e50 && e50 < e200) return "BEARISH";
        return "MIXED";
    }

    // ── Short term ───────────────────────────────────────────────────

    public static Signal shortTerm(StockDailySnapshotEntity s) {
        List<Reason> r = new ArrayList<>();
        Double close = d(s.getClose()), e20 = d(s.getEma20()), e50 = d(s.getEma50());
        Double adx = d(s.getAdx()), pdi = d(s.getPlusDi()), mdi = d(s.getMinusDi());
        Double rsi = d(s.getRsi14()), vol = d(s.getVolumeRatio());
        Boolean aboveE20 = close != null && e20 != null ? close > e20 : null;

        if (aboveE20 == null) na(r, "EMA 20");
        else r.add(new Reason(aboveE20 ? 1 : -1, aboveE20 ? "Close above EMA 20" : "Close below EMA 20"));

        if (e20 == null || e50 == null) na(r, "EMA 20 vs EMA 50");
        else r.add(new Reason(e20 > e50 ? 1 : -1, e20 > e50 ? "EMA 20 above EMA 50" : "EMA 20 below EMA 50"));

        if (adx == null || pdi == null || mdi == null) na(r, "ADX");
        else if (adx >= 20) r.add(new Reason(pdi >= mdi ? 2 : -2, "ADX " + f1(adx)
                + (pdi >= mdi ? " with +DI leading (up-trend)" : " with −DI leading (down-trend)")));
        else r.add(new Reason(0, "ADX " + f1(adx) + " below 20: no clear trend"));

        if (rsi == null) na(r, "RSI");
        else if (rsi > 70)  r.add(new Reason(-1, "RSI " + f1(rsi) + " overbought"));
        else if (rsi >= 50) r.add(new Reason(1, "RSI " + f1(rsi) + " in momentum zone (50–70)"));
        else if (rsi >= 40) r.add(new Reason(0, "RSI " + f1(rsi) + " neutral"));
        else                r.add(new Reason(-1, "RSI " + f1(rsi) + " weak momentum"));

        Boolean macd = s.getMacdAboveSignal();
        if (macd == null) na(r, "MACD");
        else r.add(new Reason(macd ? 1 : -1, macd ? "MACD above its signal line" : "MACD below its signal line"));

        Boolean st = s.getSupertrendBuy();
        if (st == null) na(r, "Supertrend");
        else r.add(new Reason(st ? 1 : -1, st ? "Supertrend (10, 3) on Buy" : "Supertrend (10, 3) on Sell"));

        if (vol == null) na(r, "Volume");
        else if (vol >= 1.5) {
            boolean up = Boolean.TRUE.equals(aboveE20);
            r.add(new Reason(up ? 1 : -1, "Volume " + f1(vol) + "× 20-day average " + (up ? "backs the move" : "on selling")));
        } else r.add(new Reason(0, "Volume " + f1(vol) + "× average: no confirmation"));

        int score = sum(r);
        String v = verdictOf(score);
        String note = null;
        if (isBuy(v) && rsi != null && rsi > 75) {
            v = "HOLD";
            note = "RSI above 75: overextended, so the buy is held back until a pullback.";
        }
        return new Signal(score, 8, v, label(v), r, note, shortPlan(s, v));
    }

    // ── Long term ────────────────────────────────────────────────────

    public static Signal longTerm(StockDailySnapshotEntity s) {
        List<Reason> r = new ArrayList<>();
        Double close = d(s.getClose()), e50 = d(s.getEma50()), e200 = d(s.getEma200()), dma = d(s.getSma200());
        Double adx = d(s.getAdx()), pdi = d(s.getPlusDi()), mdi = d(s.getMinusDi()), offHigh = d(s.getOffHighPct());

        if (close == null || dma == null) na(r, "200 DMA");
        else r.add(new Reason(close > dma ? 2 : -2, close > dma ? "Close above 200 DMA" : "Close below 200 DMA"));

        if (e50 == null || e200 == null) na(r, "EMA 50 vs EMA 200");
        else r.add(new Reason(e50 > e200 ? 1 : -1, e50 > e200
                ? "EMA 50 above EMA 200 (golden-cross zone)" : "EMA 50 below EMA 200 (death-cross zone)"));

        Boolean rising = s.getSma200Rising();
        if (rising == null) na(r, "200 DMA slope");
        else r.add(new Reason(rising ? 1 : -1, rising ? "200 DMA rising" : "200 DMA falling"));

        String stack = stack(s);
        if (stack == null) na(r, "EMA stack");
        else r.add(switch (stack) {
            case "BULLISH" -> new Reason(1, "Bullish stack 20 > 50 > 200");
            case "BEARISH" -> new Reason(-1, "Bearish stack 20 < 50 < 200");
            default        -> new Reason(0, "EMAs mixed");
        });

        if (offHigh == null) na(r, "52-week high");
        else if (offHigh <= 15) r.add(new Reason(1, f1(offHigh) + "% below 52-week high (leader)"));
        else if (offHigh > 30)  r.add(new Reason(-1, f1(offHigh) + "% below 52-week high (laggard)"));
        else                    r.add(new Reason(0, f1(offHigh) + "% below 52-week high"));

        if (adx == null || pdi == null || mdi == null) na(r, "ADX");
        else if (adx >= 25) r.add(new Reason(pdi >= mdi ? 1 : -1, "ADX " + f1(adx) + ": strong "
                + (pdi >= mdi ? "up-trend" : "down-trend")));
        else r.add(new Reason(0, "ADX " + f1(adx) + ": trend not strong yet"));

        int score = sum(r);
        String v = verdictOf(score);
        return new Signal(score, 7, v, label(v), r, null, longPlan(s, v));
    }

    // ── Trade plans ──────────────────────────────────────────────────

    static List<PlanItem> shortPlan(StockDailySnapshotEntity s, String v) {
        Double close = d(s.getClose()), atr = d(s.getAtr14()), e20 = d(s.getEma20()), rsi = d(s.getRsi14());
        if (close == null || atr == null || e20 == null) return List.of(new PlanItem("Plan", "Not enough data yet"));
        double risk = 1.5 * atr;
        if (isBuy(v)) return List.of(
                new PlanItem("Entry", rsi != null && rsi > 65
                        ? "Buy on a dip towards EMA 20 (₹" + money(e20) + ")" : "Around ₹" + money(close)),
                new PlanItem("Stop-loss", "₹" + money(close - risk) + " (1.5 × ATR, −" + f1(risk / close * 100) + "%)"),
                new PlanItem("Target", "₹" + money(close + 2 * risk) + " (+" + f1(2 * risk / close * 100) + "%, 2 : 1 reward to risk)"),
                new PlanItem("Hold until", "Target or stop is hit, 2 closes below EMA 20, or Supertrend flips to Sell"),
                new PlanItem("Time limit", "Exit if the target isn’t reached in 20 sessions (about 4 weeks)"));
        if (isSell(v)) return List.of(
                new PlanItem("Action", "Exit long positions or avoid. No fresh buying"),
                new PlanItem("Resistance", "EMA 20 at ₹" + money(e20)),
                new PlanItem("Re-check when", "Close is back above EMA 20 and Supertrend turns Buy"));
        return List.of(
                new PlanItem("Action", "No fresh entry. Wait for score 3 or more"),
                new PlanItem("If holding", "Keep stop at ₹" + money(close - risk) + " (1.5 × ATR)"),
                new PlanItem("Watch for", "ADX above 20 with +DI leading and RSI above 50"));
    }

    static List<PlanItem> longPlan(StockDailySnapshotEntity s, String v) {
        Double close = d(s.getClose()), dma = d(s.getSma200()), e50 = d(s.getEma50());
        if (close == null || dma == null || e50 == null) return List.of(new PlanItem("Plan", "Not enough data yet"));
        double below = (close - dma) / close * 100;
        if (isBuy(v)) return List.of(
                new PlanItem("Entry", "Buy in 2–3 parts. Add on dips to EMA 50 (₹" + money(e50) + ")"),
                new PlanItem("Stop-loss", "Weekly close below 200 DMA (₹" + money(dma) + ", −" + f1(Math.max(0, below)) + "%)"),
                new PlanItem("Hold until", "Weekly close below 200 DMA, or EMA 50 crosses below EMA 200 (death cross)"),
                new PlanItem("Trail", "Once up 25%, trail the stop to a weekly close below EMA 50"),
                new PlanItem("Horizon", "Review monthly. Typical hold is 6–12 months or longer"));
        if (isSell(v)) return List.of(
                new PlanItem("Action", "Avoid. If holding, exit on rallies towards 200 DMA (₹" + money(dma) + ")"),
                new PlanItem("Re-check when", "Close is back above 200 DMA and 200 DMA turns up"),
                new PlanItem("Horizon", "Review monthly"));
        return List.of(
                new PlanItem("Action", "Keep existing holding. No fresh buy until score is 3 or more"),
                new PlanItem("If holding", "Exit on a weekly close below 200 DMA (₹" + money(dma) + ")"),
                new PlanItem("Watch for", "Golden cross (EMA 50 above EMA 200) and a rising 200 DMA"));
    }

    // ── Helpers ──────────────────────────────────────────────────────

    private static void na(List<Reason> r, String what) {
        r.add(new Reason(0, what + ": not enough data"));
    }

    private static int sum(List<Reason> r) {
        return r.stream().mapToInt(Reason::points).sum();
    }

    static Double d(BigDecimal v) {
        return v == null ? null : v.doubleValue();
    }

    private static String f1(double v) {
        return String.format(Locale.ROOT, "%.1f", v);
    }

    private static String money(double v) {
        return String.format(new Locale("en", "IN"), "%,.2f", v);
    }
}

package com.angle.trading.heatmap;

import com.angle.trading.heatmap.HeatmapDtos.Signal;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class SignalEngineTest {

    private static BigDecimal bd(double v) { return BigDecimal.valueOf(v); }

    /** Close 110 above a rising 20 > 50 > 200 stack, trending up. */
    private static StockDailySnapshotEntity bullish() {
        StockDailySnapshotEntity s = new StockDailySnapshotEntity();
        s.setClose(bd(110)); s.setEma20(bd(105)); s.setEma50(bd(100)); s.setEma200(bd(90)); s.setSma200(bd(88));
        s.setSma200Rising(true); s.setAdx(bd(30)); s.setPlusDi(bd(28)); s.setMinusDi(bd(12));
        s.setRsi14(bd(60)); s.setMacdAboveSignal(true); s.setSupertrendBuy(true);
        s.setVolumeRatio(bd(1.8)); s.setAtr14(bd(2)); s.setOffHighPct(bd(5));
        return s;
    }

    @Test
    void verdictThresholdsMatchTheDesign() {
        assertThat(SignalEngine.verdictOf(5)).isEqualTo("STRONG_BUY");
        assertThat(SignalEngine.verdictOf(3)).isEqualTo("BUY");
        assertThat(SignalEngine.verdictOf(2)).isEqualTo("HOLD");
        assertThat(SignalEngine.verdictOf(-2)).isEqualTo("HOLD");
        assertThat(SignalEngine.verdictOf(-3)).isEqualTo("SELL");
        assertThat(SignalEngine.verdictOf(-5)).isEqualTo("STRONG_SELL");
    }

    @Test
    void fullyBullishStockScoresMaxOnBothHorizons() {
        Signal st = SignalEngine.shortTerm(bullish());
        Signal lt = SignalEngine.longTerm(bullish());
        assertThat(st.score()).isEqualTo(8);
        assertThat(st.verdict()).isEqualTo("STRONG_BUY");
        assertThat(st.reasons()).hasSize(7);
        assertThat(lt.score()).isEqualTo(7);
        assertThat(lt.verdict()).isEqualTo("STRONG_BUY");
        assertThat(st.plan()).extracting(HeatmapDtos.PlanItem::label).contains("Entry", "Stop-loss", "Target");
    }

    @Test
    void overboughtRsiHoldsBackTheShortTermBuy() {
        StockDailySnapshotEntity s = bullish();
        s.setRsi14(bd(78));                       // > 70 → −1, still a buy by score
        Signal st = SignalEngine.shortTerm(s);
        assertThat(st.score()).isEqualTo(6);
        assertThat(st.verdict()).isEqualTo("HOLD");
        assertThat(st.note()).contains("RSI above 75");
    }

    @Test
    void weakAdxGivesZeroPointsNotSell() {
        StockDailySnapshotEntity s = bullish();
        s.setAdx(bd(15));
        Signal st = SignalEngine.shortTerm(s);
        assertThat(st.score()).isEqualTo(6);       // lost the +2 trend points
        Signal lt = SignalEngine.longTerm(s);
        assertThat(lt.score()).isEqualTo(6);       // lost the +1 ADX ≥ 25 point
    }

    @Test
    void bearishStockIsStrongSell() {
        StockDailySnapshotEntity s = new StockDailySnapshotEntity();
        s.setClose(bd(80)); s.setEma20(bd(85)); s.setEma50(bd(90)); s.setEma200(bd(100)); s.setSma200(bd(102));
        s.setSma200Rising(false); s.setAdx(bd(32)); s.setPlusDi(bd(10)); s.setMinusDi(bd(30));
        s.setRsi14(bd(35)); s.setMacdAboveSignal(false); s.setSupertrendBuy(false);
        s.setVolumeRatio(bd(2.0)); s.setAtr14(bd(2)); s.setOffHighPct(bd(35));
        assertThat(SignalEngine.shortTerm(s).score()).isEqualTo(-8);
        assertThat(SignalEngine.longTerm(s).score()).isEqualTo(-7);
        assertThat(SignalEngine.longTerm(s).verdict()).isEqualTo("STRONG_SELL");
        assertThat(SignalEngine.stack(s)).isEqualTo("BEARISH");
    }

    @Test
    void missingDataCountsZeroInsteadOfFailing() {
        StockDailySnapshotEntity s = new StockDailySnapshotEntity();
        s.setClose(bd(100));
        Signal st = SignalEngine.shortTerm(s);
        assertThat(st.score()).isZero();
        assertThat(st.verdict()).isEqualTo("HOLD");
        assertThat(st.reasons()).allMatch(r -> r.points() == 0);
        assertThat(SignalEngine.stack(s)).isNull();
    }
}

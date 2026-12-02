package com.angle.trading.heatmap;

import com.angle.trading.broker.model.Candle;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class HeatmapSnapshotServiceTest {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    /** n daily candles in a steady up-trend with a little noise, last one on 2026-12-01. */
    private static List<Candle> uptrend(int n) {
        List<Candle> out = new ArrayList<>();
        LocalDate start = LocalDate.of(2026, 12, 1).minusDays(n - 1L);
        for (int i = 0; i < n; i++) {
            double base = 100 + i * 0.5 + Math.sin(i / 3.0);
            Instant t = start.plusDays(i).atTime(9, 15).atZone(IST).toInstant();
            out.add(new Candle(t, bd(base - 0.3), bd(base + 1), bd(base - 1), bd(base + 0.4), 100_000 + (i % 7) * 5_000L));
        }
        return out;
    }

    private static BigDecimal bd(double v) { return BigDecimal.valueOf(v); }

    @Test
    void uptrendProducesBullishSnapshot() {
        StockDailySnapshotEntity s = HeatmapSnapshotService.compute("TEST", uptrend(320));

        assertThat(s.getTradeDate()).isEqualTo(LocalDate.of(2026, 12, 1));
        assertThat(s.getEma200()).isNotNull();
        assertThat(s.getSma200()).isNotNull();
        assertThat(s.getSma200Rising()).isTrue();
        assertThat(s.getClose()).isGreaterThan(s.getSma200());
        assertThat(SignalEngine.stack(s)).isEqualTo("BULLISH");
        assertThat(s.getPlusDi()).isGreaterThan(s.getMinusDi());
        assertThat(s.getVolumeRatio()).isNotNull();
        assertThat(s.getOffHighPct().doubleValue()).isLessThan(15);
        assertThat(s.getLtVerdict()).isIn("BUY", "STRONG_BUY");
        assertThat(s.getStScore()).isNotNull();
    }

    @Test
    void shortHistoryLeaves200DayValuesEmpty() {
        StockDailySnapshotEntity s = HeatmapSnapshotService.compute("NEW", uptrend(60));
        assertThat(s.getEma200()).isNull();
        assertThat(s.getSma200()).isNull();
        assertThat(s.getSma200Rising()).isNull();
        assertThat(s.getEma20()).isNotNull();
        assertThat(s.getAdx()).isNotNull();
    }

    @Test
    void csvReaderHandlesNseFormatAndQuotes() throws Exception {
        String csv = "﻿Company Name,Industry,Symbol,Series,ISIN Code\n"
                + "\"Larsen & Toubro Ltd.\",Construction,LT,EQ,INE018A01030\n"
                + "\"Dr. Reddy's \"\"Labs\"\", Ltd.\",Healthcare,DRREDDY,EQ,INE089A01031\n";
        List<String[]> rows = IndexConstituentService.readCsv(
                new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8)));
        assertThat(rows).hasSize(3);
        assertThat(rows.get(0)[0]).isEqualTo("Company Name");
        assertThat(rows.get(2)[0]).isEqualTo("Dr. Reddy's \"Labs\", Ltd.");
        assertThat(rows.get(2)[2]).isEqualTo("DRREDDY");
    }
}

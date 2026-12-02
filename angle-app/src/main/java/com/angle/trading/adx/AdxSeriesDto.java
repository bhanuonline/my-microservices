package com.angle.trading.adx;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Response of GET /api/stocks/indicators/adx-series.
 *
 * @param source  DB       — every completed day came from adx_daily
 *                COMPUTED — candles were fetched and ADX recomputed (and saved)
 */
public record AdxSeriesDto(
        String symbol,
        String token,
        String name,
        String interval,
        int period,
        LocalDate from,
        LocalDate to,
        String source,
        Point latest,
        List<Point> series
) {
    /**
     * One trading day.
     *
     * @param strength  RANGING (&lt;20) / DEVELOPING (20–25) / TRENDING (25–40) / VERY_STRONG (&gt;40)
     * @param direction BULLISH when +DI &gt; −DI, BEARISH when −DI &gt; +DI
     * @param live      true for today's still-forming bar (not saved to DB)
     */
    public record Point(
            LocalDate date,
            BigDecimal close,
            BigDecimal adx,
            BigDecimal plusDi,
            BigDecimal minusDi,
            String strength,
            String direction,
            boolean live
    ) {}
}

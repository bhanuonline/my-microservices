package com.angle.trading.adx;

import com.angle.trading.marketdata.InstrumentMasterService;
import com.angle.trading.marketdata.model.Instrument;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Map;

/**
 * GET /api/stocks/indicators/adx-series?symbol=HDFCBANK-EQ&from=2026-09-01&to=2026-12-02&period=14
 *
 * Day-by-day ADX, +DI, −DI for a stock. Completed days are persisted in adx_daily.
 */
@Slf4j
@RestController
@RequestMapping("/api/stocks/indicators")
@RequiredArgsConstructor
public class AdxSeriesController {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final long MAX_RANGE_DAYS = 731;

    private final InstrumentMasterService instruments;
    private final AdxSeriesService service;

    @GetMapping("/adx-series")
    public ResponseEntity<?> adxSeries(
            @RequestParam String symbol,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "14") int period
    ) {
        LocalDate end   = to   != null ? to   : LocalDate.now(IST);
        LocalDate start = from != null ? from : end.minusDays(90);

        if (start.isAfter(end))
            return badRequest("'from' must be on or before 'to'");
        if (ChronoUnit.DAYS.between(start, end) > MAX_RANGE_DAYS)
            return badRequest("Range too large — max 2 years");
        if (period < 2 || period > 50)
            return badRequest("'period' must be between 2 and 50");

        Instrument inst = instruments.findBySymbol(symbol).orElse(null);
        if (inst == null) return ResponseEntity.notFound().build();

        try {
            return ResponseEntity.ok(service.getSeries(inst, start, end, period));
        } catch (Exception e) {
            log.warn("ADX series failed for {}: {}", symbol, e.getMessage());
            return ResponseEntity.internalServerError()
                    .body(Map.of("error", "Could not compute ADX: " + e.getMessage()));
        }
    }

    private static ResponseEntity<Map<String, String>> badRequest(String msg) {
        return ResponseEntity.badRequest().body(Map.of("error", msg));
    }
}

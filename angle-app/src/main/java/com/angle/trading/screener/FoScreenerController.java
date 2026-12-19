package com.angle.trading.screener;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.ResponseBody;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * F&O screener.
 *
 *   GET /screener[?refresh=true]      → HTML page
 *   GET /api/screener[?refresh=true]  → same data as JSON (React page)
 */
@Controller
@RequiredArgsConstructor
public class FoScreenerController {

    private static final DateTimeFormatter FMT =
            DateTimeFormatter.ofPattern("dd MMM yyyy HH:mm").withZone(ZoneId.of("Asia/Kolkata"));

    private final FoScreenerService screenerService;

    @GetMapping("/screener")
    public String index(@RequestParam(defaultValue = "false") boolean refresh, Model model) {
        Map<String, Object> d = overview(refresh);
        model.addAllAttributes(d);
        Instant at = (Instant) d.get("lastScannedAt");
        model.addAttribute("lastScanned", at == null ? "—" : FMT.format(at));
        return "screener/index";
    }

    /** Scan rows + score buckets. Shared by the page and the React API. */
    @GetMapping("/api/screener")
    @ResponseBody
    public Map<String, Object> overview(@RequestParam(defaultValue = "false") boolean refresh) {
        List<ScreenerRow> rows = screenerService.scan(refresh);

        long ready  = rows.stream().filter(r -> r.getError() == null && r.getScore() >= 4).count();
        long decent = rows.stream().filter(r -> r.getError() == null && r.getScore() == 3).count();
        long weak   = rows.stream().filter(r -> r.getError() == null && r.getScore() <= 2).count();
        long errors = rows.stream().filter(r -> r.getError() != null).count();

        Map<String, Object> m = new HashMap<>();   // HashMap: lastScannedAt may be null
        m.put("rows",          rows);
        m.put("ready",         ready);
        m.put("decent",        decent);
        m.put("weak",          weak);
        m.put("errors",        errors);
        m.put("lastScannedAt", screenerService.lastScannedAt());
        m.put("stale",         screenerService.isCacheStale());
        return m;
    }
}

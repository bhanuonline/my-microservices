package com.angle.trading.heatmap;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

/**
 * Heatmap REST API.
 *
 *   GET  /api/heatmap/indices                       overview: every index + market breadth
 *   GET  /api/heatmap/indices/{code}                one index: per-company rows with signals
 *   POST /api/heatmap/refresh                       start a snapshot run now (409 if one is running)
 *   GET  /api/heatmap/status                        progress of the current / last run
 *   POST /api/heatmap/indices/{code}/constituents   ADMIN: replace members from an NSE CSV
 */
@Slf4j
@RestController
@RequestMapping("/api/heatmap")
@RequiredArgsConstructor
public class HeatmapController {

    private final HeatmapQueryService query;
    private final HeatmapSnapshotService snapshots;
    private final IndexConstituentService constituents;

    @GetMapping("/indices")
    public HeatmapDtos.Overview overview() {
        return query.overview();
    }

    @GetMapping("/indices/{code}")
    public ResponseEntity<HeatmapDtos.IndexDetail> detail(@PathVariable String code) {
        return query.detail(code.toUpperCase()).map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @PostMapping("/refresh")
    public ResponseEntity<HeatmapDtos.RunStatus> refresh() {
        boolean started = snapshots.startRun();
        return ResponseEntity.status(started ? HttpStatus.ACCEPTED : HttpStatus.CONFLICT).body(snapshots.status());
    }

    @GetMapping("/status")
    public HeatmapDtos.RunStatus status() {
        return snapshots.status();
    }

    @PostMapping("/indices/{code}/constituents")
    public ResponseEntity<?> importConstituents(@PathVariable String code,
                                                @RequestParam(required = false) String name,
                                                @RequestParam(required = false) Integer order,
                                                @RequestParam("file") MultipartFile file,
                                                Authentication auth) {
        boolean admin = auth != null && auth.getAuthorities().stream()
                .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
        if (!admin) return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", "Admin only"));
        if (!code.matches("[A-Za-z0-9_]{2,32}"))
            return ResponseEntity.badRequest().body(Map.of("error", "code must be 2–32 letters, digits or _"));
        try {
            int n = constituents.importCsv(code.toUpperCase(), name, order, file.getInputStream());
            return ResponseEntity.ok(Map.of("code", code.toUpperCase(), "constituents", n));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        } catch (Exception e) {
            log.warn("Constituent import failed for {}: {}", code, e.getMessage());
            return ResponseEntity.internalServerError().body(Map.of("error", "Import failed"));
        }
    }
}

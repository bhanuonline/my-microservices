package com.angle.trading.heatmap;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Post-market trigger for the heatmap snapshot (default 15:50 IST, Mon–Fri). */
@Slf4j
@Component
@RequiredArgsConstructor
public class HeatmapSnapshotJob {

    private final HeatmapSnapshotService service;
    private final HeatmapProperties props;

    @Scheduled(cron = "#{@heatmapProperties.snapshotCron}", zone = "#{@heatmapProperties.zone}")
    public void postMarket() {
        if (!props.isEnabled()) return;
        if (!service.startRun()) log.info("Heatmap snapshot: previous run still in progress, skipping");
    }
}

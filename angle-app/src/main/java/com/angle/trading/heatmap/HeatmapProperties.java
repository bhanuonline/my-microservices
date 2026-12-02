package com.angle.trading.heatmap;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** application.properties prefix: heatmap */
@Data
@Configuration
@ConfigurationProperties(prefix = "heatmap")
public class HeatmapProperties {

    /** Master switch for the scheduled snapshot job (manual refresh still works). */
    private boolean enabled = true;

    /** Runs after the 15:40 candle-history job so daily candles are already cached. */
    private String snapshotCron = "0 50 15 * * MON-FRI";
    private String zone = "Asia/Kolkata";

    /** Calendar days of daily candles to load: EMA/SMA 200 + 20-day slope + 52-week high. */
    private int lookbackDays = 450;

    /** Seed indices and constituents from classpath:heatmap/ on startup when the tables are empty. */
    private boolean seedOnStartup = true;
}

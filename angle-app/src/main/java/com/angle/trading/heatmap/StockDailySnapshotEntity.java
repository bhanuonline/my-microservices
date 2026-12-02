package com.angle.trading.heatmap;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * End-of-day indicator snapshot for one stock, written by {@link HeatmapSnapshotService}.
 * One row per (symbol, trade_date); re-running a day overwrites it.
 *
 * Signal scores are stored so index-level counts are a cheap DB read; the reasons and
 * trade plans are rebuilt from these values by {@link SignalEngine} when a page asks.
 */
@Entity
@Table(name = "stock_daily_snapshot",
       uniqueConstraints = @UniqueConstraint(name = "uq_stock_snapshot_symbol_date", columnNames = {"symbol", "trade_date"}),
       indexes = @Index(name = "idx_stock_snapshot_date", columnList = "trade_date"))
@Data
@NoArgsConstructor
public class StockDailySnapshotEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 32) private String symbol;
    @Column(name = "trade_date", nullable = false) private LocalDate tradeDate;

    @Column(name = "close_price", precision = 20, scale = 4) private BigDecimal close;
    @Column(precision = 10, scale = 4) private BigDecimal adx;
    @Column(name = "plus_di",  precision = 10, scale = 4) private BigDecimal plusDi;
    @Column(name = "minus_di", precision = 10, scale = 4) private BigDecimal minusDi;
    @Column(precision = 20, scale = 4) private BigDecimal ema20;
    @Column(precision = 20, scale = 4) private BigDecimal ema50;
    @Column(precision = 20, scale = 4) private BigDecimal ema200;
    /** 200-day simple moving average (200 DMA). */
    @Column(precision = 20, scale = 4) private BigDecimal sma200;
    /** SMA200 today &gt; SMA200 twenty sessions ago. */
    @Column(name = "sma200_rising") private Boolean sma200Rising;
    @Column(precision = 10, scale = 4) private BigDecimal rsi14;
    @Column(name = "macd_above_signal") private Boolean macdAboveSignal;
    @Column(name = "supertrend_buy") private Boolean supertrendBuy;
    @Column(precision = 20, scale = 4) private BigDecimal atr14;
    /** Today's volume ÷ average of the previous 20 sessions. */
    @Column(name = "volume_ratio", precision = 10, scale = 4) private BigDecimal volumeRatio;
    @Column(name = "high_52w", precision = 20, scale = 4) private BigDecimal high52w;
    /** % below the 52-week high (0 = at the high). */
    @Column(name = "off_high_pct", precision = 10, scale = 4) private BigDecimal offHighPct;

    @Column(name = "st_score") private Integer stScore;
    @Column(name = "st_verdict", length = 16) private String stVerdict;
    @Column(name = "lt_score") private Integer ltScore;
    @Column(name = "lt_verdict", length = 16) private String ltVerdict;

    @Column(name = "computed_at", nullable = false) private Instant computedAt;
}

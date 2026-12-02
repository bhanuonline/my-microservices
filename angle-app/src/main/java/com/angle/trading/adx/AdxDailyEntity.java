package com.angle.trading.adx;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * One completed trading day's ADX / +DI / −DI for a symbol.
 *
 * Kept in its own table (not indicator_snapshot) so daily rows never mix into
 * the intraday day-breakdown lookups that read indicator_snapshot.
 *
 * Only COMPLETED days are stored — today's bar is still forming, so its ADX
 * is computed on the fly and never persisted.
 */
@Entity
@Table(
    name = "adx_daily",
    uniqueConstraints = @UniqueConstraint(
        name = "uq_adx_daily_symbol_period_date",
        columnNames = {"symbol", "period", "trade_date"}
    ),
    indexes = @Index(name = "idx_adx_daily_date", columnList = "trade_date")
)
@Data
@NoArgsConstructor
public class AdxDailyEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 64)
    private String symbol;

    @Column(nullable = false, length = 32)
    private String token;

    @Column(nullable = false)
    private int period;

    @Column(name = "trade_date", nullable = false)
    private LocalDate tradeDate;

    @Column(name = "close_price", precision = 20, scale = 4) private BigDecimal closePrice;
    @Column(precision = 10, scale = 4)                       private BigDecimal adx;
    @Column(name = "plus_di",  precision = 10, scale = 4)    private BigDecimal plusDi;
    @Column(name = "minus_di", precision = 10, scale = 4)    private BigDecimal minusDi;

    @Column(name = "computed_at", nullable = false)
    private Instant computedAt;
}

package com.angle.trading.heatmap;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;

/** An index shown on the heatmap (Nifty 50, Nifty Bank, ...). */
@Entity
@Table(name = "market_index",
       uniqueConstraints = @UniqueConstraint(name = "uq_market_index_code", columnNames = "code"))
@Data
@NoArgsConstructor
public class MarketIndexEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** URL-safe code, e.g. NIFTY50. */
    @Column(nullable = false, length = 32)
    private String code;

    @Column(nullable = false, length = 64)
    private String name;

    @Column(name = "display_order", nullable = false)
    private int displayOrder = 100;
}

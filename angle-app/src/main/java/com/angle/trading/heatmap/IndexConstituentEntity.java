package com.angle.trading.heatmap;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;

/** One company inside an index. {@code symbol} is the plain NSE symbol (no -EQ suffix). */
@Entity
@Table(name = "index_constituent",
       uniqueConstraints = @UniqueConstraint(name = "uq_index_constituent", columnNames = {"index_code", "symbol"}),
       indexes = @Index(name = "idx_index_constituent_symbol", columnList = "symbol"))
@Data
@NoArgsConstructor
public class IndexConstituentEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "index_code", nullable = false, length = 32)
    private String indexCode;

    @Column(nullable = false, length = 32)
    private String symbol;

    @Column(name = "company_name", length = 128)
    private String companyName;

    @Column(length = 64)
    private String sector;
}

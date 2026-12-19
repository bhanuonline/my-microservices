package com.example.partnerapi.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * One order line. Product data is a <b>snapshot</b> taken when the order was placed, so the
 * order stays historically correct even if the product is later renamed, repriced or deleted.
 */
@Entity
@Table(name = "order_item")
public class OrderItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id", nullable = false)
    private Order order;

    @Column(name = "line_no", nullable = false)
    private int lineNo;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "product_id", nullable = false, length = 36)
    private UUID productId;

    @Column(nullable = false, length = 40)
    private String sku;

    @Column(nullable = false, length = 200)
    private String name;

    @Column(nullable = false)
    private int quantity;

    @Column(name = "unit_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal unitAmount;

    @Column(name = "line_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal lineAmount;

    /** For JPA. */
    protected OrderItem() {
    }

    /**
     * @param lineNo   1-based line number
     * @param product  product being ordered (snapshotted)
     * @param quantity units
     */
    OrderItem(int lineNo, Product product, int quantity) {
        this.lineNo = lineNo;
        this.productId = product.getPublicId();
        this.sku = product.getSku();
        this.name = product.getName();
        this.quantity = quantity;
        this.unitAmount = product.getPriceAmount();
        this.lineAmount = product.getPriceAmount().multiply(BigDecimal.valueOf(quantity));
    }

    void attachTo(Order order) {
        this.order = order;
    }

    public int getLineNo() { return lineNo; }
    public UUID getProductId() { return productId; }
    public String getSku() { return sku; }
    public String getName() { return name; }
    public int getQuantity() { return quantity; }
    public BigDecimal getUnitAmount() { return unitAmount; }
    public BigDecimal getLineAmount() { return lineAmount; }
}

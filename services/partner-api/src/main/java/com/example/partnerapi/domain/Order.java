package com.example.partnerapi.domain;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.BatchSize;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * An order placed by a partner (aggregate root; {@link OrderItem}s are only reachable through it).
 *
 * <p>State changes go through intention-revealing methods ({@link #cancel}, {@link #ship},
 * {@link #deliver}) that assume the caller checked {@link OrderStatus}; there are no status
 * setters. Timestamps are truncated to microseconds so values round-trip exactly through
 * {@code TIMESTAMP(6)}: keyset-pagination cursors depend on exact equality.
 */
@Entity
@Table(name = "customer_order")
public class Order {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "public_id", nullable = false, updatable = false, length = 36)
    private UUID publicId;

    @Column(name = "owner_id", nullable = false, updatable = false, length = 100)
    private String ownerId;

    @Column(name = "external_reference", length = 64)
    private String externalReference;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OrderStatus status;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(nullable = false, length = 3)
    private String currency;

    @Column(name = "total_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal totalAmount;

    @Embedded
    private ShippingAddress shippingAddress;

    @Column(length = 50)
    private String carrier;

    @Column(name = "tracking_number", length = 64)
    private String trackingNumber;

    @Column(name = "shipped_at")
    private Instant shippedAt;

    @Column(name = "delivered_at")
    private Instant deliveredAt;

    @Column(name = "cancel_reason", length = 500)
    private String cancelReason;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @Version
    @Column(nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("lineNo ASC")
    @BatchSize(size = 100)      // listing/export: lines of 100 orders load in one query, not 100
    private List<OrderItem> items = new ArrayList<>();

    /** For JPA. */
    protected Order() {
    }

    /**
     * Builds a new order from locked, validated products.
     *
     * @param ownerId           owning partner
     * @param externalReference partner's own reference, optional
     * @param address           delivery address
     * @param lines             product → quantity, in request order
     * @param currency          the (single) currency of all products
     * @return unsaved order in state {@link OrderStatus#PLACED}
     */
    public static Order place(String ownerId, String externalReference, ShippingAddress address,
                              List<Map.Entry<Product, Integer>> lines, String currency) {
        Order o = new Order();
        o.ownerId = ownerId;
        o.externalReference = externalReference;
        o.shippingAddress = address;
        o.currency = currency;
        o.status = OrderStatus.PLACED;
        o.totalAmount = BigDecimal.ZERO;
        int lineNo = 1;
        for (Map.Entry<Product, Integer> line : lines) {
            OrderItem item = new OrderItem(lineNo++, line.getKey(), line.getValue());
            item.attachTo(o);
            o.items.add(item);
            o.totalAmount = o.totalAmount.add(item.getLineAmount());
        }
        return o;
    }

    @PrePersist
    void onCreate() {
        publicId = publicId == null ? UUID.randomUUID() : publicId;
        createdAt = now();
        updatedAt = createdAt;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = now();
    }

    private static Instant now() {
        return Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    /** @param reason why the partner cancelled */
    public void cancel(String reason) {
        status = OrderStatus.CANCELLED;
        cancelReason = reason;
        cancelledAt = now();
    }

    /**
     * @param carrier        carrier name
     * @param trackingNumber carrier tracking number
     */
    public void ship(String carrier, String trackingNumber) {
        status = OrderStatus.SHIPPED;
        this.carrier = carrier;
        this.trackingNumber = trackingNumber;
        shippedAt = now();
    }

    /** Marks the order delivered. */
    public void deliver() {
        status = OrderStatus.DELIVERED;
        deliveredAt = now();
    }

    public UUID getPublicId() { return publicId; }
    public String getOwnerId() { return ownerId; }
    public String getExternalReference() { return externalReference; }
    public OrderStatus getStatus() { return status; }
    public String getCurrency() { return currency; }
    public BigDecimal getTotalAmount() { return totalAmount; }
    public ShippingAddress getShippingAddress() { return shippingAddress; }
    public String getCarrier() { return carrier; }
    public String getTrackingNumber() { return trackingNumber; }
    public Instant getShippedAt() { return shippedAt; }
    public Instant getDeliveredAt() { return deliveredAt; }
    public String getCancelReason() { return cancelReason; }
    public Instant getCancelledAt() { return cancelledAt; }
    public long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public List<OrderItem> getItems() { return Collections.unmodifiableList(items); }
}

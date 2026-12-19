package com.example.partnerapi.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.SQLRestriction;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * A product in the partner catalogue.
 *
 * <p>Persistence-only type: it never leaves the service layer. The web layer exchanges
 * {@code ProductResponse} / request records, mapped by {@code ProductMapper}.
 *
 * <ul>
 *   <li>{@link #id} – internal surrogate key, never exposed.</li>
 *   <li>{@link #publicId} – random UUID exposed as {@code id}; not enumerable.</li>
 *   <li>{@link #ownerId} – the partner that owns the row; every query is scoped by it.</li>
 *   <li>{@link #version} – optimistic lock; exposed only as the {@code ETag} header.</li>
 *   <li>{@link #deleted} – soft-delete flag. {@link SQLRestriction} hides deleted rows from
 *       every JPA query, so callers cannot forget the filter.</li>
 * </ul>
 */
@Entity
@jakarta.persistence.EntityListeners(com.example.partnerapi.cache.ProductCacheInvalidator.class)
@Table(name = "product")
@SQLRestriction("deleted = false")
public class Product {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @JdbcTypeCode(SqlTypes.CHAR)   // portable CHAR(36), not H2 uuid / MySQL BINARY(16)
    @Column(name = "public_id", nullable = false, updatable = false, length = 36)
    private UUID publicId;

    /** OAuth2 client_id of the owning partner. Set once on creation; no setter, so mappers can't touch it. */
    @Column(name = "owner_id", nullable = false, updatable = false, length = 100)
    private String ownerId;

    @Column(nullable = false, updatable = false, length = 40)
    private String sku;

    @Column(nullable = false, length = 200)
    private String name;

    @Column(length = 2000)
    private String description;

    @Column(nullable = false, length = 60)
    private String category;

    @Column(name = "price_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal priceAmount;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "price_currency", nullable = false, length = 3)
    private String priceCurrency;

    @Column(name = "stock_quantity", nullable = false)
    private int stockQuantity;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ProductStatus status;

    @Version
    @Column(nullable = false)
    private long version;

    @Column(nullable = false)
    private boolean deleted;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Creates an empty, unsaved product; used by JPA and by {@code ProductMapper}. */
    public Product() {
    }

    @PrePersist
    void onCreate() {
        if (publicId == null) {
            publicId = UUID.randomUUID();
        }
        createdAt = Instant.now();
        updatedAt = createdAt;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }

    /**
     * Assigns the owning partner. Only valid before the first save.
     *
     * @param partnerId OAuth2 client id of the creating partner
     */
    public void assignOwner(String partnerId) {
        if (this.id != null) {
            throw new IllegalStateException("Owner of a persisted product cannot change");
        }
        this.ownerId = partnerId;
    }

    /** Marks the product deleted; it disappears from all queries after the transaction commits. */
    public void markDeleted() {
        this.deleted = true;
    }

    // ---- accessors (setters exist for MapStruct; identity/audit fields have none) ----

    public Long getId() { return id; }
    public UUID getPublicId() { return publicId; }
    public String getOwnerId() { return ownerId; }
    public String getSku() { return sku; }
    public void setSku(String sku) { this.sku = sku; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }
    public BigDecimal getPriceAmount() { return priceAmount; }
    public void setPriceAmount(BigDecimal priceAmount) { this.priceAmount = priceAmount; }
    public String getPriceCurrency() { return priceCurrency; }
    public void setPriceCurrency(String priceCurrency) { this.priceCurrency = priceCurrency; }
    public int getStockQuantity() { return stockQuantity; }
    public void setStockQuantity(int stockQuantity) { this.stockQuantity = stockQuantity; }
    public ProductStatus getStatus() { return status; }
    public void setStatus(ProductStatus status) { this.status = status; }
    public long getVersion() { return version; }
    public boolean isDeleted() { return deleted; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}

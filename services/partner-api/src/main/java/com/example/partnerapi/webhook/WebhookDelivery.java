package com.example.partnerapi.webhook;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import org.hibernate.annotations.BatchSize;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * One event to deliver to one subscription (an outbox row), plus its attempt history.
 * Status changes go through conditional updates in {@link WebhookDeliveryRepository}.
 */
@Entity
@Table(name = "webhook_delivery")
public class WebhookDelivery {

    /** Delivery state. */
    public enum Status {
        /** Waiting for {@code nextAttemptAt}. */
        PENDING,
        /** Claimed by a dispatcher thread (lease until {@code lockedUntil}). */
        DELIVERING,
        /** The endpoint answered 2xx. */
        DELIVERED,
        /** All attempts failed. Can be redelivered manually. */
        FAILED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "public_id", nullable = false, updatable = false, length = 36)
    private UUID publicId = UUID.randomUUID();

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "subscription_id", nullable = false, updatable = false)
    private WebhookSubscription subscription;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "event_id", nullable = false, updatable = false, length = 36)
    private UUID eventId;

    @Enumerated(EnumType.STRING)
    @Column(name = "event_type", nullable = false, updatable = false, length = 50)
    private WebhookEventType eventType;

    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(nullable = false, updatable = false)
    private String payload;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.PENDING;

    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;

    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt;

    @Column(name = "locked_until")
    private Instant lockedUntil;

    @Column(name = "last_status_code")
    private Integer lastStatusCode;

    @Column(name = "last_error", length = 500)
    private String lastError;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "delivered_at")
    private Instant deliveredAt;

    @OneToMany(mappedBy = "delivery")
    @OrderBy("attemptNo ASC")
    @BatchSize(size = 100)
    private List<WebhookAttempt> attempts = new ArrayList<>();

    /** For JPA. */
    protected WebhookDelivery() {
    }

    /**
     * @param subscription target
     * @param eventId      event id (same for every subscription receiving this event)
     * @param eventType    type
     * @param payload      exact JSON body to send (signed byte-for-byte)
     */
    public WebhookDelivery(WebhookSubscription subscription, UUID eventId, WebhookEventType eventType, String payload) {
        this.subscription = subscription;
        this.eventId = eventId;
        this.eventType = eventType;
        this.payload = payload;
        this.createdAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
        this.nextAttemptAt = createdAt;
    }

    public Long getId() { return id; }
    public UUID getPublicId() { return publicId; }
    public WebhookSubscription getSubscription() { return subscription; }
    public UUID getEventId() { return eventId; }
    public WebhookEventType getEventType() { return eventType; }
    public String getPayload() { return payload; }
    public Status getStatus() { return status; }
    public int getAttemptCount() { return attemptCount; }
    public Instant getNextAttemptAt() { return nextAttemptAt; }
    public Integer getLastStatusCode() { return lastStatusCode; }
    public String getLastError() { return lastError; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getDeliveredAt() { return deliveredAt; }
    public List<WebhookAttempt> getAttempts() { return attempts; }
}

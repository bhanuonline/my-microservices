package com.example.partnerapi.webhook;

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
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * A partner's webhook endpoint and the events it wants.
 */
@Entity
@Table(name = "webhook_subscription")
public class WebhookSubscription {

    /** Subscription state. */
    public enum Status {
        /** Receives deliveries. */
        ACTIVE,
        /** Paused (by the partner, after repeated failures, or after a 410 from the endpoint). */
        DISABLED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "public_id", nullable = false, updatable = false, length = 36)
    private UUID publicId = UUID.randomUUID();

    @Column(name = "owner_id", nullable = false, updatable = false, length = 100)
    private String ownerId;

    @Column(nullable = false, length = 2000)
    private String url;

    @Column(nullable = false, length = 500)
    private String events;

    @Column(length = 200)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.ACTIVE;

    @Column(name = "disabled_reason", length = 300)
    private String disabledReason;

    @Column(name = "secret_enc", nullable = false, length = 200)
    private String secretEnc;

    @Column(name = "previous_secret_enc", length = 200)
    private String previousSecretEnc;

    @Column(name = "previous_secret_expires_at")
    private Instant previousSecretExpiresAt;

    @Column(name = "consecutive_failures", nullable = false)
    private int consecutiveFailures;

    @Version
    @Column(nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** For JPA. */
    protected WebhookSubscription() {
    }

    /**
     * @param ownerId     partner
     * @param url         validated endpoint
     * @param events      subscribed types
     * @param description free text
     */
    public WebhookSubscription(String ownerId, String url, Set<WebhookEventType> events, String description) {
        this.ownerId = ownerId;
        this.url = url;
        setEvents(events);
        this.description = description;
    }

    @PrePersist
    void onCreate() {
        createdAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
        updatedAt = createdAt;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    /** @return subscribed event types */
    public Set<WebhookEventType> getEvents() {
        return Arrays.stream(events.split(",")).map(WebhookEventType::valueOf)
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(WebhookEventType.class)));
    }

    /** @param types new subscription set */
    public void setEvents(Set<WebhookEventType> types) {
        this.events = EnumSet.copyOf(types).stream().map(Enum::name).collect(Collectors.joining(","));
    }

    /**
     * @param type event type
     * @return whether this subscription receives it
     */
    public boolean wants(WebhookEventType type) {
        return getEvents().contains(type);
    }

    /**
     * Installs a new signing secret; the previous one keeps signing until {@code overlapUntil}
     * so receivers can switch over without dropping events.
     *
     * @param newSecretEnc encrypted new secret
     * @param overlapUntil when the old secret stops being used, or {@code null} for none
     */
    public void rotateSecret(String newSecretEnc, Instant overlapUntil) {
        if (secretEnc != null && overlapUntil != null) {
            previousSecretEnc = secretEnc;
            previousSecretExpiresAt = overlapUntil;
        }
        secretEnc = newSecretEnc;
    }

    /** Re-activates and clears the failure streak. */
    public void enable() {
        status = Status.ACTIVE;
        disabledReason = null;
        consecutiveFailures = 0;
    }

    /** @param reason why */
    public void disable(String reason) {
        status = Status.DISABLED;
        disabledReason = reason;
    }

    public Long getId() { return id; }
    public UUID getPublicId() { return publicId; }
    public String getOwnerId() { return ownerId; }
    public String getUrl() { return url; }
    public void setUrl(String url) { this.url = url; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public Status getStatus() { return status; }
    public String getDisabledReason() { return disabledReason; }
    public String getSecretEnc() { return secretEnc; }
    public String getPreviousSecretEnc() { return previousSecretEnc; }
    public Instant getPreviousSecretExpiresAt() { return previousSecretExpiresAt; }
    public int getConsecutiveFailures() { return consecutiveFailures; }
    public long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}

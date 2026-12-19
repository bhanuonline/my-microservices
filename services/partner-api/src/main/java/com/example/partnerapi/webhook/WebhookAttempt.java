package com.example.partnerapi.webhook;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * One HTTP attempt of a delivery: the delivery log partners read to debug their endpoint.
 */
@Entity
@Table(name = "webhook_attempt")
public class WebhookAttempt {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "delivery_id", nullable = false, updatable = false)
    private WebhookDelivery delivery;

    @Column(name = "attempt_no", nullable = false)
    private int attemptNo;

    @Column(name = "attempted_at", nullable = false)
    private Instant attemptedAt;

    @Column(name = "status_code")
    private Integer statusCode;

    @Column(name = "duration_ms", nullable = false)
    private long durationMs;

    @Column(length = 500)
    private String error;

    @Column(name = "response_excerpt", length = 500)
    private String responseExcerpt;

    /** For JPA. */
    protected WebhookAttempt() {
    }

    /**
     * @param delivery        parent
     * @param attemptNo       1-based
     * @param attemptedAt     start time
     * @param statusCode      HTTP status, or {@code null} if no response
     * @param durationMs      elapsed time
     * @param error           network / policy error, if any
     * @param responseExcerpt first characters of the response body
     */
    public WebhookAttempt(WebhookDelivery delivery, int attemptNo, Instant attemptedAt, Integer statusCode,
                          long durationMs, String error, String responseExcerpt) {
        this.delivery = delivery;
        this.attemptNo = attemptNo;
        this.attemptedAt = attemptedAt;
        this.statusCode = statusCode;
        this.durationMs = durationMs;
        this.error = error;
        this.responseExcerpt = responseExcerpt;
    }

    public int getAttemptNo() { return attemptNo; }
    public Instant getAttemptedAt() { return attemptedAt; }
    public Integer getStatusCode() { return statusCode; }
    public long getDurationMs() { return durationMs; }
    public String getError() { return error; }
    public String getResponseExcerpt() { return responseExcerpt; }
}

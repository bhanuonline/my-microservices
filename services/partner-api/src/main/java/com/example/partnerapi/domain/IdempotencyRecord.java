package com.example.partnerapi.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

/**
 * One Idempotency-Key: a lock while the request runs, then the stored response for replays.
 * See {@code IdempotencyService} for the protocol.
 */
@Entity
@Table(name = "idempotency_record")
public class IdempotencyRecord {

    /** Lifecycle of a key. */
    public enum State {
        /** A request holding this key is executing (or crashed; see {@code lockedUntil}). */
        IN_PROGRESS,
        /** The request succeeded; its response is stored for replay. */
        COMPLETED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "owner_id", nullable = false, updatable = false, length = 100)
    private String ownerId;

    @Column(name = "idem_key", nullable = false, updatable = false, length = 255)
    private String key;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "request_hash", nullable = false, updatable = false, length = 64)
    private String requestHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private State state;

    @Column(name = "response_status")
    private Integer responseStatus;

    @Column(name = "response_location", length = 500)
    private String responseLocation;

    @Column(name = "response_etag", length = 100)
    private String responseEtag;

    @JdbcTypeCode(SqlTypes.LONGVARCHAR)        // LONGTEXT on MySQL, VARCHAR on H2; no LOB streaming
    @Column(name = "response_body")
    private String responseBody;

    @Column(name = "locked_until", nullable = false)
    private Instant lockedUntil;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Version
    @Column(nullable = false)
    private long version;

    /** For JPA. */
    protected IdempotencyRecord() {
    }

    /**
     * @param ownerId     partner namespace
     * @param key         client-supplied key
     * @param requestHash fingerprint of the request
     * @param lockedUntil when an unfinished claim becomes takeover-able
     * @param expiresAt   when the record may be purged
     */
    public IdempotencyRecord(String ownerId, String key, String requestHash, Instant lockedUntil, Instant expiresAt) {
        this.ownerId = ownerId;
        this.key = key;
        this.requestHash = requestHash;
        this.state = State.IN_PROGRESS;
        this.lockedUntil = lockedUntil;
        this.expiresAt = expiresAt;
        this.createdAt = Instant.now();
    }

    /**
     * Stores the successful response.
     *
     * @param status   HTTP status
     * @param location {@code Location} header, if any
     * @param etag     {@code ETag} header, if any
     * @param body     JSON body
     */
    public void complete(int status, String location, String etag, String body) {
        this.state = State.COMPLETED;
        this.responseStatus = status;
        this.responseLocation = location;
        this.responseEtag = etag;
        this.responseBody = body;
    }

    /** @param until new lock expiry, after taking over an abandoned claim */
    public void relock(Instant until) {
        this.lockedUntil = until;
    }

    public Long getId() { return id; }
    public String getOwnerId() { return ownerId; }
    public String getKey() { return key; }
    public String getRequestHash() { return requestHash; }
    public State getState() { return state; }
    public Integer getResponseStatus() { return responseStatus; }
    public String getResponseLocation() { return responseLocation; }
    public String getResponseEtag() { return responseEtag; }
    public String getResponseBody() { return responseBody; }
    public Instant getLockedUntil() { return lockedUntil; }
    public Instant getExpiresAt() { return expiresAt; }
}

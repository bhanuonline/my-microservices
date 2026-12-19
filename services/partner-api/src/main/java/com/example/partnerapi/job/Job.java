package com.example.partnerapi.job;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * An asynchronous job and, once finished, its result metadata.
 *
 * <p>Read-mostly entity: after insertion, every state change is a conditional bulk update in
 * {@link JobRepository} (e.g. {@code ... WHERE status = 'RUNNING'}). That makes transitions
 * atomic across threads and instances without optimistic-lock retries, and is why the entity
 * has no setters and no {@code @Version}.
 */
@Entity
@Table(name = "job")
public class Job {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "public_id", nullable = false, updatable = false, length = 36)
    private UUID publicId;

    @Column(name = "owner_id", nullable = false, updatable = false, length = 100)
    private String ownerId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 30)
    private JobType type;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private JobStatus status;

    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(nullable = false, updatable = false)
    private String params;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "progress_done", nullable = false)
    private int progressDone;

    @Column(name = "progress_total")
    private Integer progressTotal;

    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    private String result;

    @Column(name = "result_file", length = 100)
    private String resultFile;

    @Column(name = "result_size")
    private Long resultSize;

    @Column(name = "result_digest", length = 100)
    private String resultDigest;

    @Column(name = "result_content_type", length = 100)
    private String resultContentType;

    @Column(name = "result_filename", length = 200)
    private String resultFilename;

    @Column(name = "error_code", length = 20)
    private String errorCode;

    @Column(name = "error_detail", length = 500)
    private String errorDetail;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "heartbeat_at")
    private Instant heartbeatAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    @Column(name = "expires_at")
    private Instant expiresAt;

    /** For JPA. */
    protected Job() {
    }

    /**
     * @param ownerId partner
     * @param type    job kind
     * @param params  JSON parameters for the handler
     */
    public Job(String ownerId, JobType type, String params) {
        this.publicId = UUID.randomUUID();
        this.ownerId = ownerId;
        this.type = type;
        this.params = params;
        this.status = JobStatus.QUEUED;
        this.createdAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    public Long getId() { return id; }
    public UUID getPublicId() { return publicId; }
    public String getOwnerId() { return ownerId; }
    public JobType getType() { return type; }
    public JobStatus getStatus() { return status; }
    public String getParams() { return params; }
    public int getAttempts() { return attempts; }
    public int getProgressDone() { return progressDone; }
    public Integer getProgressTotal() { return progressTotal; }
    public String getResult() { return result; }
    public String getResultFile() { return resultFile; }
    public Long getResultSize() { return resultSize; }
    public String getResultDigest() { return resultDigest; }
    public String getResultContentType() { return resultContentType; }
    public String getResultFilename() { return resultFilename; }
    public String getErrorCode() { return errorCode; }
    public String getErrorDetail() { return errorDetail; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getStartedAt() { return startedAt; }
    public Instant getHeartbeatAt() { return heartbeatAt; }
    public Instant getFinishedAt() { return finishedAt; }
    public Instant getExpiresAt() { return expiresAt; }
}

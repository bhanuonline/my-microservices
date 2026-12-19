package com.example.partnerapi.api.dto.job;

import com.example.partnerapi.job.JobStatus;
import com.example.partnerapi.job.JobType;
import com.fasterxml.jackson.databind.JsonNode;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Status monitor of an asynchronous job: what {@code 202 Accepted} points to.
 *
 * <p>Clients poll {@code links.self} (honouring {@code Retry-After}) until {@code status} is
 * terminal, then follow {@code links.download} (reports) or read {@code result} (imports).
 *
 * @param id         job id
 * @param type       kind of job
 * @param status     lifecycle status
 * @param progress   units done / total
 * @param createdAt  submission time
 * @param startedAt  when a worker picked it up
 * @param finishedAt when it reached a terminal status
 * @param expiresAt  when the result (or error) will be deleted
 * @param result     JSON summary (imports)
 * @param file       downloadable result metadata (reports)
 * @param error      failure reason (FAILED only)
 * @param links      {@code self}, and {@code download} once a file is ready
 */
@Schema(name = "Job", description = "An asynchronous job")
public record JobResponse(
        UUID id,
        JobType type,
        @Schema(example = "RUNNING") JobStatus status,
        Progress progress,
        Instant createdAt,
        Instant startedAt,
        Instant finishedAt,
        Instant expiresAt,
        @Schema(description = "Job-specific summary (see ImportResult for imports)") JsonNode result,
        ResultFile file,
        JobError error,
        Map<String, String> links) {

    /**
     * @param done    units processed (orders, rows)
     * @param total   units in total, once known
     * @param percent 0–100, once total is known
     */
    @Schema(name = "JobProgress")
    public record Progress(int done, Integer total, Integer percent) {
    }

    /**
     * @param filename    suggested name
     * @param contentType media type
     * @param size        bytes
     * @param digest      RFC 9530 digest, also sent as {@code Repr-Digest} on download
     */
    @Schema(name = "JobResultFile")
    public record ResultFile(@Schema(example = "orders-2026-12-01_2026-12-16.csv") String filename,
                             @Schema(example = "text/csv") String contentType,
                             long size,
                             @Schema(example = "sha-256=:X48E9qOokqqrvdts8nOJRJN3OWDUoyWxBf7kbu9DBPE=:") String digest) {
    }

    /**
     * @param errorCode catalogue code
     * @param detail    explanation
     */
    @Schema(name = "JobError")
    public record JobError(@Schema(example = "GEN-500-001") String errorCode, String detail) {
    }
}

package com.example.partnerapi.job;

import java.util.EnumSet;
import java.util.Set;

/**
 * Job lifecycle.
 *
 * <pre>
 *  QUEUED ──claim──► RUNNING ──► SUCCEEDED ──(ttl)──► EXPIRED
 *    │                 │  └────► FAILED    ──(ttl)──► EXPIRED
 *    │                 │
 *    └────cancel───────┴───────► CANCELLED ──(ttl)──► EXPIRED
 *            (worker crash: RUNNING ──► QUEUED, up to maxAttempts)
 * </pre>
 */
public enum JobStatus {
    /** Accepted, waiting for a worker. */
    QUEUED,
    /** A worker is processing it. */
    RUNNING,
    /** Finished; result available until {@code expiresAt}. */
    SUCCEEDED,
    /** Finished with an error (see {@code error}). */
    FAILED,
    /** Cancelled by the partner. */
    CANCELLED,
    /** Result deleted after the retention period. */
    EXPIRED;

    /** Statuses that still consume worker capacity / the partner's quota. */
    public static final Set<JobStatus> ACTIVE = EnumSet.of(QUEUED, RUNNING);
    /** Statuses whose result (or error) is retained until {@code expiresAt}. */
    public static final Set<JobStatus> FINISHED = EnumSet.of(SUCCEEDED, FAILED, CANCELLED);

    /** @return whether the job is still queued or running */
    public boolean isActive() {
        return ACTIVE.contains(this);
    }
}

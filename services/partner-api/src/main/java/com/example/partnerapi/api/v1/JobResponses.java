package com.example.partnerapi.api.v1;

import com.example.partnerapi.api.dto.job.JobResponse;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.net.URI;

/**
 * HTTP conventions shared by all job endpoints (the "asynchronous request-reply" pattern).
 */
final class JobResponses {

    /** Suggested polling interval while a job is active. */
    static final String POLL_SECONDS = "2";

    private JobResponses() {
    }

    /**
     * {@code 202 Accepted}: the work is queued, not done. {@code Location} is the status
     * monitor (not the result), {@code Retry-After} tells the client when to poll first.
     *
     * @param job new job
     * @return 202 response
     */
    static ResponseEntity<JobResponse> accepted(JobResponse job) {
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .location(URI.create(job.links().get("self")))
                .header(HttpHeaders.RETRY_AFTER, POLL_SECONDS)
                .cacheControl(CacheControl.noStore())
                .body(job);
    }

    /**
     * {@code 200} status monitor. While active, {@code Retry-After} paces polling; job state
     * changes constantly, so it must never be cached.
     *
     * @param job job
     * @return 200 response
     */
    static ResponseEntity<JobResponse> status(JobResponse job) {
        ResponseEntity.BodyBuilder ok = ResponseEntity.ok().cacheControl(CacheControl.noStore());
        if (job.status().isActive()) {
            ok.header(HttpHeaders.RETRY_AFTER, POLL_SECONDS);
        }
        return ok.body(job);
    }
}

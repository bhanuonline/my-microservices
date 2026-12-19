package com.example.partnerapi.job;

/**
 * Executes one {@link JobType}. Implementations are Spring beans, discovered by the worker.
 *
 * <p>Contract: call {@link JobContext#progress} regularly (it is the heartbeat, and the point
 * where cancellation is noticed); throw an {@link com.example.partnerapi.error.ApiException}
 * for an expected failure (its code and detail are shown to the partner), anything else for an
 * unexpected one (shown as a generic error, logged in full). Must be safe to re-run from the
 * start: a crashed job is retried.
 */
public interface JobHandler {

    /** @return the job type handled */
    JobType type();

    /**
     * @param ctx job, progress and parameters
     * @return the outcome to record
     * @throws Exception on failure
     */
    Outcome run(JobContext ctx) throws Exception;

    /**
     * A successful outcome: a JSON summary, a downloadable file, or both.
     *
     * @param resultJson  JSON summary shown in the job representation, or {@code null}
     * @param file        result file metadata, or {@code null}
     * @param unitsDone   final progress count
     */
    record Outcome(String resultJson, ResultFile file, int unitsDone) {
    }

    /**
     * @param storageName name in {@link JobFileStore}
     * @param size        bytes
     * @param digest      {@code sha-256} of the content, base64
     * @param contentType media type
     * @param filename    suggested download name
     */
    record ResultFile(String storageName, long size, String digest, String contentType, String filename) {
    }
}

package com.example.partnerapi.job;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Instant;

/**
 * What a running {@link JobHandler} sees: its job, parameters, and a progress/heartbeat hook.
 */
public final class JobContext {

    /** Thrown from {@link #progress} when the partner cancelled the job: the handler just stops. */
    public static final class CancelledException extends RuntimeException {
        CancelledException() {
            super("job cancelled", null, false, false);
        }
    }

    private final Job job;
    private final JobRepository repository;
    private final ObjectMapper objectMapper;

    JobContext(Job job, JobRepository repository, ObjectMapper objectMapper) {
        this.job = job;
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    /** @return the job being run */
    public Job job() {
        return job;
    }

    /**
     * @param type parameter record type
     * @param <T>  type
     * @return the job's parameters
     */
    public <T> T params(Class<T> type) {
        try {
            return objectMapper.readValue(job.getParams(), type);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Records progress and proves the worker is alive.
     *
     * @param done  units processed
     * @param total units in total, or {@code null} if unknown
     * @throws CancelledException if the job is no longer RUNNING (cancelled)
     */
    public void progress(int done, Integer total) {
        if (repository.heartbeat(job.getId(), done, total, Instant.now()) == 0) {
            throw new CancelledException();
        }
    }
}

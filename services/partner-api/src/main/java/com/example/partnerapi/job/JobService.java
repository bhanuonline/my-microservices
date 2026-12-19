package com.example.partnerapi.job;

import com.example.partnerapi.api.dto.job.JobResponse;
import com.example.partnerapi.config.PartnerApiProperties;
import com.example.partnerapi.error.ErrorCode;
import com.example.partnerapi.error.Exceptions.QuotaExceededException;
import com.example.partnerapi.error.Exceptions.ResourceNotFoundException;
import com.example.partnerapi.error.Exceptions.StateException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Job operations exposed through the API: submit, inspect, download, cancel/delete.
 * Every lookup is scoped by partner <i>and</i> job type.
 */
@Service
public class JobService {

    private static final Logger audit = LoggerFactory.getLogger("AUDIT");

    private final JobRepository repository;
    private final JobFileStore store;
    private final ObjectMapper objectMapper;
    private final PartnerApiProperties.Jobs config;

    /**
     * @param repository   job persistence
     * @param store        files
     * @param objectMapper JSON for parameters and results
     * @param properties   quotas and retention
     */
    public JobService(JobRepository repository, JobFileStore store, ObjectMapper objectMapper,
                      PartnerApiProperties properties) {
        this.repository = repository;
        this.store = store;
        this.objectMapper = objectMapper;
        this.config = properties.jobs();
    }

    /**
     * A downloadable result.
     *
     * @param resource    file (supports Range)
     * @param job         its job
     */
    public record Download(Resource resource, Job job) {
    }

    /**
     * Queues a job.
     *
     * <p>The active-job quota is a <i>soft</i> limit (check, then insert): two simultaneous
     * submissions may both pass. That is acceptable for fairness; a hard limit would need a
     * per-partner counter row locked on submit.
     *
     * @param partnerId owner
     * @param type      kind
     * @param params    parameters, stored as JSON
     * @param beforeSave hook receiving the not-yet-saved job (e.g. to store an upload under its id)
     * @return the queued job
     * @throws QuotaExceededException 429 when the partner already has too many active jobs
     */
    @Transactional
    public Job submit(String partnerId, JobType type, Object params, Consumer<Job> beforeSave) {
        long active = repository.countByOwnerIdAndStatusIn(partnerId, JobStatus.ACTIVE);
        if (active >= config.maxActivePerPartner()) {
            throw new QuotaExceededException(ErrorCode.TOO_MANY_ACTIVE_JOBS,
                    "At most %d jobs may be queued or running per partner; wait for one to finish or cancel one"
                            .formatted(config.maxActivePerPartner()), 10);
        }
        Job job = new Job(partnerId, type, toJson(params));
        beforeSave.accept(job);
        Job saved = repository.save(job);
        audit.info("partner={} action=job.submit type={} job={}", partnerId, type, saved.getPublicId());
        return saved;
    }

    /**
     * @param partnerId owner
     * @param type      kind (from the endpoint)
     * @param id        job id
     * @return the job
     */
    @Transactional(readOnly = true)
    public Job get(String partnerId, JobType type, UUID id) {
        return repository.findByPublicIdAndOwnerIdAndType(id, partnerId, type)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.JOB_NOT_FOUND, "Job", id));
    }

    /**
     * @param partnerId owner
     * @param type      kind
     * @param id        job id
     * @return the result file
     * @throws StateException 409 while not SUCCEEDED, 410 once expired
     */
    public Download download(String partnerId, JobType type, UUID id) {
        Job job = get(partnerId, type, id);
        if (job.getStatus() == JobStatus.EXPIRED) {
            throw new StateException(ErrorCode.JOB_RESULT_EXPIRED,
                    "The result was deleted after its retention period; submit the job again");
        }
        if (job.getStatus() != JobStatus.SUCCEEDED || job.getResultFile() == null) {
            throw new StateException(ErrorCode.JOB_RESULT_NOT_READY,
                    "No file is available: the job is %s".formatted(job.getStatus()));
        }
        Resource resource = store.resource(job.getResultFile());
        if (resource == null) {
            throw new StateException(ErrorCode.JOB_RESULT_EXPIRED, "The result is no longer available; submit the job again");
        }
        return new Download(resource, job);
    }

    /**
     * Cancels an active job, or deletes a finished one and its result. Repeating the call
     * after deletion gives 404, which is the expected end state.
     *
     * @param partnerId owner
     * @param type      kind
     * @param id        job id
     */
    @Transactional
    public void cancelOrDelete(String partnerId, JobType type, UUID id) {
        Job job = get(partnerId, type, id);
        Instant now = Instant.now();
        if (job.getStatus().isActive() && repository.cancel(job.getId(), now, now.plus(config.resultTtl())) == 1) {
            audit.info("partner={} action=job.cancel job={}", partnerId, id);
            return;
        }
        store.delete(job.getResultFile());
        store.delete(JobFileStore.inputName(job.getPublicId()));
        repository.deleteById(job.getId());
        audit.info("partner={} action=job.delete job={}", partnerId, id);
    }

    /**
     * @param job job
     * @return API representation
     */
    public JobResponse toResponse(Job job) {
        Integer total = job.getProgressTotal();
        Integer percent = total == null ? null : total == 0 ? 100 : (int) Math.min(100, job.getProgressDone() * 100L / total);
        String self = baseUrl() + job.getType().basePath() + "/" + job.getPublicId();
        Map<String, String> links = new LinkedHashMap<>();
        links.put("self", self);
        boolean hasFile = job.getStatus() == JobStatus.SUCCEEDED && job.getResultFile() != null;
        if (hasFile) {
            links.put("download", self + "/file");
        }
        return new JobResponse(job.getPublicId(), job.getType(), job.getStatus(),
                new JobResponse.Progress(job.getProgressDone(), total, percent),
                job.getCreatedAt(), job.getStartedAt(), job.getFinishedAt(), job.getExpiresAt(),
                parse(job.getResult()),
                hasFile ? new JobResponse.ResultFile(job.getResultFilename(), job.getResultContentType(),
                        job.getResultSize(), "sha-256=:" + job.getResultDigest() + ":") : null,
                job.getErrorCode() == null ? null : new JobResponse.JobError(job.getErrorCode(), job.getErrorDetail()),
                links);
    }

    private static String baseUrl() {
        return RequestContextHolder.getRequestAttributes() == null ? ""
                : ServletUriComponentsBuilder.fromCurrentContextPath().toUriString();
    }

    private JsonNode parse(String json) {
        try {
            return json == null ? null : objectMapper.readTree(json);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}

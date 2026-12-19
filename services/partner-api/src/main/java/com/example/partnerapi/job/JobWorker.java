package com.example.partnerapi.job;

import com.example.partnerapi.config.PartnerApiProperties;
import com.example.partnerapi.error.ApiException;
import com.example.partnerapi.error.ErrorCode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.example.partnerapi.webhook.WebhookEventType;
import com.example.partnerapi.webhook.WebhookPublisher;
import com.example.partnerapi.observability.PartnerApiMetrics;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Semaphore;

/**
 * Runs queued jobs.
 *
 * <p><b>Database as queue.</b> Submitting a job only inserts a {@code QUEUED} row, in the
 * request's transaction: if the request fails, there is no job; if the server crashes after
 * the 202, the job is still there. Workers poll, and claim with a compare-and-set update, so
 * any number of threads or instances can poll safely. (At much higher volume a broker such as
 * Kafka or SQS would replace polling; the contract to clients would not change.)
 *
 * <p><b>Back-pressure.</b> A semaphore sized to the pool means a job is only claimed when a
 * thread is free, so nothing sits claimed-but-not-running.
 *
 * <p><b>Crash recovery.</b> Running jobs heartbeat through progress updates. A job whose
 * heartbeat is older than {@code heartbeatTimeout} is re-queued, up to {@code maxAttempts}
 * runs, then failed with {@code JOB-500-001}.
 *
 * <p><b>Retention.</b> Finished results are deleted after {@code resultTtl}; the job row is
 * kept as {@code EXPIRED} (so clients get 410 Gone, not 404) for a week.
 */
@Component
public class JobWorker implements DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(JobWorker.class);

    private final JobRepository repository;
    private final JobFileStore store;
    private final ObjectMapper objectMapper;
    private final ThreadPoolTaskExecutor executor;
    private final PartnerApiProperties.Jobs config;
    private final Map<JobType, JobHandler> handlers = new EnumMap<>(JobType.class);
    private final Semaphore permits;
    private final WebhookPublisher webhooks;
    private final ObservationRegistry observations;
    private final PartnerApiMetrics metrics;
    private final JobService jobService;

    /**
     * @param repository   job persistence
     * @param store        files
     * @param objectMapper parameter parsing
     * @param properties   job settings
     * @param handlers     one per job type
     * @param webhooks     job.completed events
     * @param jobService   job representation for events
     * @param observations metrics + tracing
     * @param metrics      queue-wait timer
     */
    public JobWorker(JobRepository repository, JobFileStore store, ObjectMapper objectMapper,
                     PartnerApiProperties properties, List<JobHandler> handlers, WebhookPublisher webhooks,
                     JobService jobService, ObservationRegistry observations, PartnerApiMetrics metrics) {
        this.observations = observations;
        this.metrics = metrics;
        this.webhooks = webhooks;
        this.jobService = jobService;
        this.repository = repository;
        this.store = store;
        this.objectMapper = objectMapper;
        this.config = properties.jobs();
        this.executor = newExecutor(config.workerThreads());
        this.permits = new Semaphore(config.workerThreads());
        handlers.forEach(h -> this.handlers.put(h.type(), h));
    }

    /**
     * Private pool: jobs never run on request threads (a few big reports would exhaust Tomcat)
     * nor on the scheduler thread (one long job would stall polling). Deliberately not a bean,
     * so Spring Boot keeps its own {@code applicationTaskExecutor} for MVC async requests.
     */
    private static ThreadPoolTaskExecutor newExecutor(int threads) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(threads);
        executor.setMaxPoolSize(threads);
        executor.setQueueCapacity(threads);
        executor.setThreadNamePrefix("job-");
        // Running jobs get a short grace period; anything cut off is re-queued by heartbeat recovery.
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(20);
        executor.initialize();
        return executor;
    }

    @Override
    public void destroy() {
        executor.shutdown();
    }

    /** Scheduled poll: recover stale jobs, then start as many queued jobs as there are free threads. */
    @Scheduled(fixedDelayString = "${partner-api.jobs.poll-interval}")
    public void poll() {
        if (!config.pollerEnabled()) {
            return;
        }
        recoverStale();
        while (permits.tryAcquire()) {
            Optional<Job> job = claimNext();
            if (job.isEmpty()) {
                permits.release();
                return;
            }
            try {
                executor.execute(() -> {
                    try {
                        run(job.get());
                    } finally {
                        permits.release();
                    }
                });
            } catch (RuntimeException rejected) {        // pool shut down: heartbeat recovery re-queues it
                permits.release();
                log.warn("Could not start job {}: {}", job.get().getPublicId(), rejected.getMessage());
                return;
            }
        }
    }

    /** Hourly retention sweep. */
    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT10M")
    public void scheduledRetention() {
        if (config.pollerEnabled()) {
            expireResults();
        }
    }

    /**
     * Runs every queued job on the calling thread until the queue is empty. For tests and
     * operational tooling; production uses {@link #poll()}.
     *
     * @return jobs run
     */
    public int drain() {
        int n = 0;
        Optional<Job> job;
        while ((job = claimNext()).isPresent()) {
            run(job.get());
            n++;
        }
        return n;
    }

    /**
     * Re-queues (or fails) RUNNING jobs whose worker stopped heart-beating.
     *
     * @return jobs re-queued or failed
     */
    public int recoverStale() {
        Instant now = Instant.now();
        Instant staleBefore = now.minus(config.heartbeatTimeout());
        int failed = repository.failStale(staleBefore, config.maxAttempts(), ErrorCode.JOB_INTERRUPTED.code(),
                "The job was interrupted repeatedly; submit it again", now, now.plus(config.resultTtl()));
        int requeued = repository.requeueStale(staleBefore, config.maxAttempts());
        if (failed + requeued > 0) {
            log.warn("Recovered stale jobs: requeued={} failed={}", requeued, failed);
        }
        return failed + requeued;
    }

    /**
     * Deletes result files past retention, marks jobs EXPIRED, purges old EXPIRED rows.
     *
     * @return jobs expired
     */
    public int expireResults() {
        Instant now = Instant.now();
        int n = 0;
        for (Job job : repository.findExpired(now)) {
            store.delete(job.getResultFile());
            store.delete(JobFileStore.inputName(job.getPublicId()));
            n += repository.expire(job.getId());
        }
        repository.purgeExpired(now.minus(Duration.ofDays(7)));
        if (n > 0) {
            log.info("Expired {} job results", n);
        }
        return n;
    }

    private Optional<Job> claimNext() {
        for (Long id : repository.findQueuedIds(Limit.of(10))) {
            if (repository.claim(id, Instant.now().truncatedTo(ChronoUnit.MICROS)) == 1) {
                return repository.findById(id);
            }
        }
        return Optional.empty();
    }

    /**
     * Runs one job inside an observation: a {@code partner_api.job.run} timer tagged with type and
     * outcome, and (when tracing is on) a root span searchable by {@code job.id}, with the job's
     * SQL as child spans.
     */
    private void run(Job job) {
        if (job.getStartedAt() != null && job.getCreatedAt() != null) {
            metrics.jobQueueWait(job.getType(), Duration.between(job.getCreatedAt(), job.getStartedAt()));
        }
        Observation observation = Observation.createNotStarted("partner_api.job.run", observations)
                .contextualName("job " + job.getType().name().toLowerCase())
                .lowCardinalityKeyValue("type", job.getType().name())
                .highCardinalityKeyValue("job.id", job.getPublicId().toString())
                .start();
        String outcome = "crashed";
        try (Observation.Scope scope = observation.openScope()) {
            outcome = execute(job);
        } finally {
            observation.lowCardinalityKeyValue("outcome", outcome);
            observation.stop();
        }
    }

    /** @return succeeded, cancelled, failed or crashed */
    private String execute(Job job) {
        MDC.put("requestId", "job-" + job.getPublicId());
        Instant started = Instant.now();
        Long id = job.getId();
        try {
            JobHandler handler = handlers.get(job.getType());
            JobHandler.Outcome out = handler.run(new JobContext(job, repository, objectMapper));
            JobHandler.ResultFile f = out.file();
            Instant now = Instant.now();
            int updated = repository.succeed(id, out.resultJson(),
                    f == null ? null : f.storageName(), f == null ? null : f.size(), f == null ? null : f.digest(),
                    f == null ? null : f.contentType(), f == null ? null : f.filename(),
                    out.unitsDone(), now, now.plus(config.resultTtl()));
            if (updated == 0 && f != null) {
                store.delete(f.storageName());              // cancelled at the last moment
            }
            if (updated == 1) {
                announce(id);
            }
            log.info("Job {} {} finished in {} ms", job.getType(), job.getPublicId(),
                    Duration.between(started, Instant.now()).toMillis());
            return updated == 1 ? "succeeded" : "cancelled";
        } catch (JobContext.CancelledException e) {
            store.delete(JobFileStore.resultName(job.getPublicId()));
            log.info("Job {} {} cancelled", job.getType(), job.getPublicId());
            return "cancelled";
        } catch (ApiException e) {
            store.delete(JobFileStore.resultName(job.getPublicId()));
            failed(id, e.getErrorCode().code(), e.getMessage());
            log.info("Job {} {} failed: {} {}", job.getType(), job.getPublicId(), e.getErrorCode().code(), e.getMessage());
            return "failed";
        } catch (Exception e) {
            store.delete(JobFileStore.resultName(job.getPublicId()));
            failed(id, ErrorCode.INTERNAL_ERROR.code(), "The job failed unexpectedly; submit it again");
            log.error("Job {} {} crashed", job.getType(), job.getPublicId(), e);
            return "crashed";
        } finally {
            store.delete(JobFileStore.inputName(job.getPublicId()));
            MDC.remove("requestId");
        }
    }

    private void failed(Long id, String code, String detail) {
        Instant now = Instant.now();
        String safe = detail == null ? null : detail.substring(0, Math.min(detail.length(), 500));
        if (repository.fail(id, code, safe, now, now.plus(config.resultTtl())) == 1) {
            announce(id);
        }
    }

    /** {@code job.completed}: lets partners react to completion instead of polling. */
    private void announce(Long id) {
        try {
            repository.findById(id).ifPresent(j ->
                    webhooks.publish(j.getOwnerId(), WebhookEventType.JOB_COMPLETED, jobService.toResponse(j)));
        } catch (RuntimeException e) {
            log.warn("Could not record job.completed for job {}: {}", id, e.getMessage());   // the job itself is done
        }
    }
}

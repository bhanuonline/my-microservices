package com.example.partnerapi.observability;

import com.example.partnerapi.job.JobRepository;
import com.example.partnerapi.job.JobStatus;
import com.example.partnerapi.job.JobType;
import com.example.partnerapi.webhook.WebhookDeliveryRepository;
import com.example.partnerapi.webhook.WebhookEventType;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.binder.MeterBinder;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

/**
 * Business and background-work metrics: what HTTP metrics can't see. Jobs and webhooks run
 * outside any request, so a healthy request dashboard says nothing about a stuck queue.
 *
 * <pre>
 * partner_api_jobs_active{status}                       gauge   QUEUED / RUNNING jobs
 * partner_api_job_queue_wait_seconds{type}              timer   created → started
 * partner_api_job_run_seconds{type,outcome}             timer   (Observation, see JobWorker)
 * partner_api_webhook_pending                           gauge   deliveries waiting to be sent
 * partner_api_webhook_oldest_pending_age_seconds        gauge   age of the oldest one: the backlog alarm
 * partner_api_webhook_delivery_seconds{event,outcome,partner}   (Observation, see WebhookDispatcher)
 * partner_api_webhook_delivery_lag_seconds{event}       timer   event recorded → delivered (end to end)
 * partner_api_webhook_disabled_total{reason}            counter circuit breaker opened
 * partner_api_idempotency_replays_total{partner}        counter retries answered from the store
 * </pre>
 * Gauges read the database on each scrape (two indexed counts every 15 s).
 */
@Component
public class PartnerApiMetrics implements MeterBinder {

    private static final Duration[] LAG_BUCKETS = {
            Duration.ofSeconds(1), Duration.ofSeconds(10), Duration.ofMinutes(1), Duration.ofMinutes(5),
            Duration.ofMinutes(30), Duration.ofHours(2), Duration.ofHours(12)};
    private static final Duration[] WAIT_BUCKETS = {
            Duration.ofSeconds(1), Duration.ofSeconds(5), Duration.ofSeconds(30), Duration.ofMinutes(2), Duration.ofMinutes(10)};

    private final JobRepository jobs;
    private final WebhookDeliveryRepository deliveries;
    private MeterRegistry registry;

    /**
     * @param jobs       job counts
     * @param deliveries webhook backlog
     */
    public PartnerApiMetrics(JobRepository jobs, WebhookDeliveryRepository deliveries) {
        this.jobs = jobs;
        this.deliveries = deliveries;
    }

    @Override
    public void bindTo(MeterRegistry registry) {
        this.registry = registry;
        for (JobStatus s : new JobStatus[]{JobStatus.QUEUED, JobStatus.RUNNING}) {
            Gauge.builder("partner_api.jobs.active", jobs, r -> r.countByStatus(s))
                    .description("Jobs queued or running").tag("status", s.name()).strongReference(true).register(registry);
        }
        Gauge.builder("partner_api.webhook.pending", deliveries, WebhookDeliveryRepository::countPending)
                .description("Webhook deliveries waiting to be sent").strongReference(true).register(registry);
        Gauge.builder("partner_api.webhook.oldest_pending_age", deliveries, PartnerApiMetrics::oldestPendingAge)
                .description("Age of the oldest pending webhook delivery").baseUnit("seconds").strongReference(true).register(registry);
    }

    private static double oldestPendingAge(WebhookDeliveryRepository r) {
        Instant oldest = r.oldestPendingCreatedAt();
        return oldest == null ? 0 : Duration.between(oldest, Instant.now()).toMillis() / 1000.0;
    }

    /**
     * @param type job type
     * @param wait time between submission and start
     */
    public void jobQueueWait(JobType type, Duration wait) {
        if (registry != null) {
            Timer.builder("partner_api.job.queue.wait").description("Time a job waited in the queue")
                    .tag("type", type.name()).serviceLevelObjectives(WAIT_BUCKETS).register(registry).record(wait);
        }
    }

    /**
     * @param type event type
     * @param lag  time from the business change to a 2xx from the partner
     */
    public void webhookDelivered(WebhookEventType type, Duration lag) {
        if (registry != null) {
            Timer.builder("partner_api.webhook.delivery.lag").description("Event recorded → delivered")
                    .tag("event", type.wireName()).serviceLevelObjectives(LAG_BUCKETS).register(registry).record(lag);
        }
    }

    /** @param reason {@code gone} (410) or {@code failures} (streak) */
    public void webhookDisabled(String reason) {
        if (registry != null) {
            Counter.builder("partner_api.webhook.disabled").description("Webhook subscriptions auto-disabled")
                    .tag("reason", reason).register(registry).increment();
        }
    }

    /** @param partner who retried */
    public void idempotentReplay(String partner) {
        if (registry != null) {
            Counter.builder("partner_api.idempotency.replays").description("Requests answered from the idempotency store")
                    .tag("partner", partner).register(registry).increment();
        }
    }
}

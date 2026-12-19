package com.example.partnerapi.webhook;

import com.example.partnerapi.config.PartnerApiProperties;
import com.example.partnerapi.observability.PartnerApiMetrics;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Sends due webhook deliveries: the read side of the outbox.
 *
 * <ul>
 *   <li><b>At-least-once</b>: a delivery is only marked DELIVERED after a 2xx. If we crash
 *       between the 2xx and that update, the lease expires and the event is sent again;
 *       receivers de-duplicate on {@code webhook-id}.</li>
 *   <li><b>Exponential backoff with jitter</b> ({@code retrySchedule}, ±20%): a partner outage
 *       isn't hammered, and recovering endpoints don't get a synchronized thundering herd.</li>
 *   <li><b>Circuit breaker per subscription</b>: after {@code disableAfterFailures}
 *       consecutive failed attempts, or an explicit {@code 410 Gone}, the subscription is
 *       disabled; pending events wait until the partner re-enables it.</li>
 *   <li><b>Hardened HTTP</b>: no redirects (a 3xx could bounce us to an internal host), short
 *       connect / total timeouts, at most 500 response characters read, SSRF check before
 *       each send.</li>
 * </ul>
 */
@Component
public class WebhookDispatcher implements DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(WebhookDispatcher.class);
    private static final int EXCERPT = 500;

    private final WebhookDeliveryRepository deliveries;
    private final WebhookSubscriptionRepository subscriptions;
    private final WebhookAttemptRepository attempts;
    private final SecretCipher cipher;
    private final UrlGuard guard;
    private final PartnerApiProperties.Webhooks config;
    private final TransactionTemplate tx;
    private final HttpClient http;
    private final ThreadPoolTaskExecutor pool;
    private final Semaphore permits;
    private final ObservationRegistry observations;
    private final PartnerApiMetrics metrics;

    /**
     * @param deliveries    outbox
     * @param subscriptions subscriptions
     * @param attempts      attempt log
     * @param cipher        secret decryption
     * @param guard         SSRF policy
     * @param properties    timeouts, retry schedule, thresholds
     * @param txManager     transactions
     * @param observations  metrics + tracing
     * @param metrics       delivery lag, circuit-breaker trips
     */
    public WebhookDispatcher(WebhookDeliveryRepository deliveries, WebhookSubscriptionRepository subscriptions,
                             WebhookAttemptRepository attempts, SecretCipher cipher, UrlGuard guard,
                             PartnerApiProperties properties, PlatformTransactionManager txManager,
                             ObservationRegistry observations, PartnerApiMetrics metrics) {
        this.observations = observations;
        this.metrics = metrics;
        this.deliveries = deliveries;
        this.subscriptions = subscriptions;
        this.attempts = attempts;
        this.cipher = cipher;
        this.guard = guard;
        this.config = properties.webhooks();
        this.tx = new TransactionTemplate(txManager);
        this.http = HttpClient.newBuilder()
                .connectTimeout(config.connectTimeout())
                .followRedirects(HttpClient.Redirect.NEVER)
                .version(HttpClient.Version.HTTP_1_1)
                .build();
        this.pool = new ThreadPoolTaskExecutor();
        pool.setCorePoolSize(config.deliveryThreads());
        pool.setMaxPoolSize(config.deliveryThreads());
        pool.setQueueCapacity(config.deliveryThreads());
        pool.setThreadNamePrefix("webhook-");
        pool.initialize();
        this.permits = new Semaphore(config.deliveryThreads());
    }

    @Override
    public void destroy() {
        pool.shutdown();
    }

    /** Scheduled: recover expired leases, then send due deliveries on the pool. */
    @Scheduled(fixedDelayString = "${partner-api.webhooks.poll-interval}")
    public void poll() {
        if (!config.pollerEnabled()) {
            return;
        }
        deliveries.releaseExpiredLeases(Instant.now());
        while (permits.tryAcquire()) {
            Optional<Long> id = claimNext();
            if (id.isEmpty()) {
                permits.release();
                return;
            }
            try {
                pool.execute(() -> {
                    try {
                        deliver(id.get());
                    } finally {
                        permits.release();
                    }
                });
            } catch (RuntimeException rejected) {
                permits.release();                  // lease expiry brings it back
                return;
            }
        }
    }

    /** Daily retention of the delivery log. */
    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT15M")
    public void purge() {
        if (config.pollerEnabled()) {
            int n = deliveries.purgeFinished(Instant.now().minus(config.retention()));
            if (n > 0) {
                log.info("Purged {} old webhook deliveries", n);
            }
        }
    }

    /**
     * Sends every due delivery on the calling thread (tests and tooling).
     *
     * @return deliveries attempted
     */
    public int drain() {
        deliveries.releaseExpiredLeases(Instant.now());
        int n = 0;
        Optional<Long> id;
        while ((id = claimNext()).isPresent()) {
            deliver(id.get());
            n++;
        }
        return n;
    }

    private Optional<Long> claimNext() {
        Instant now = Instant.now();
        Instant lease = now.plus(config.connectTimeout()).plus(config.requestTimeout()).plusSeconds(30);
        for (Long id : deliveries.findDueIds(now, Limit.of(20))) {
            if (deliveries.claim(id, lease) == 1) {
                return Optional.of(id);
            }
        }
        return Optional.empty();
    }

    /** What one attempt needs, read in a short transaction. */
    private record Work(Long deliveryId, String eventId, String payload, int attemptNo, Long subscriptionId,
                        String url, List<String> secrets, WebhookEventType eventType, String ownerId, Instant createdAt) {
    }

    private record Result(Integer status, String error, String excerpt, long durationMs) {
        boolean success() {
            return status != null && status >= 200 && status < 300;
        }
    }

    private void deliver(Long deliveryId) {
        Work work = tx.execute(s -> {
            WebhookDelivery d = deliveries.findById(deliveryId).orElseThrow();
            WebhookSubscription sub = d.getSubscription();
            String ctx = sub.getPublicId().toString();
            List<String> secrets = new ArrayList<>();
            secrets.add(cipher.decrypt(sub.getSecretEnc(), ctx));
            if (sub.getPreviousSecretEnc() != null && sub.getPreviousSecretExpiresAt() != null
                    && sub.getPreviousSecretExpiresAt().isAfter(Instant.now())) {
                secrets.add(cipher.decrypt(sub.getPreviousSecretEnc(), ctx));
            }
            return new Work(d.getId(), d.getEventId().toString(), d.getPayload(), d.getAttemptCount() + 1,
                    sub.getId(), sub.getUrl(), secrets, d.getEventType(), sub.getOwnerId(), d.getCreatedAt());
        });
        // One observation per attempt: partner_api.webhook.delivery timer + a span (searchable by event id).
        Observation observation = Observation.createNotStarted("partner_api.webhook.delivery", observations)
                .contextualName("webhook delivery")
                .lowCardinalityKeyValue("event", work.eventType().wireName())
                .lowCardinalityKeyValue("partner", work.ownerId())
                .highCardinalityKeyValue("event.id", work.eventId())
                .highCardinalityKeyValue("attempt", String.valueOf(work.attemptNo()))
                .start();
        String outcome = "error";
        try (Observation.Scope scope = observation.openScope()) {
            Instant started = Instant.now();
            Result result = send(work);
            outcome = outcome(result);
            record(work, started, result);
        } finally {
            observation.lowCardinalityKeyValue("outcome", outcome);
            observation.stop();
        }
    }

    /** Bounded outcome tag: success, gone, redirect, client_error, server_error, network_error, blocked. */
    private static String outcome(Result r) {
        if (r.status() == null) {
            return r.error() != null && r.error().startsWith("Blocked by policy") ? "blocked" : "network_error";
        }
        int s = r.status();
        if (s >= 200 && s < 300) {
            return "success";
        }
        if (s == 410) {
            return "gone";
        }
        return s < 400 ? "redirect" : s < 500 ? "client_error" : "server_error";
    }

    private Result send(Work w) {
        long t0 = System.nanoTime();
        String blocked = guard.check(w.url());
        if (blocked != null) {
            return new Result(null, "Blocked by policy: URL " + blocked, null, 0);
        }
        long ts = Instant.now().getEpochSecond();
        HttpRequest request = HttpRequest.newBuilder(URI.create(w.url()))
                .timeout(config.requestTimeout())
                .header("Content-Type", "application/json")
                .header("User-Agent", "PartnerApi-Webhooks/1.0")
                .header(WebhookSignature.ID, w.eventId())
                .header(WebhookSignature.TIMESTAMP, String.valueOf(ts))
                .header(WebhookSignature.SIGNATURE, WebhookSignature.sign(w.secrets(), w.eventId(), ts, w.payload()))
                .POST(HttpRequest.BodyPublishers.ofString(w.payload(), StandardCharsets.UTF_8))
                .build();
        try {
            HttpResponse<InputStream> response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
            String excerpt;
            try (InputStream body = response.body()) {
                excerpt = new String(body.readNBytes(EXCERPT), StandardCharsets.UTF_8);
            }
            return new Result(response.statusCode(), null, excerpt.isEmpty() ? null : excerpt, millisSince(t0));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Result(null, "Interrupted", null, millisSince(t0));
        } catch (Exception e) {
            String msg = e.getClass().getSimpleName() + (e.getMessage() == null ? "" : ": " + e.getMessage());
            return new Result(null, msg.length() > 500 ? msg.substring(0, 500) : msg, null, millisSince(t0));
        }
    }

    private void record(Work w, Instant started, Result r) {
        tx.executeWithoutResult(s -> {
            attempts.save(new WebhookAttempt(deliveries.getReferenceById(w.deliveryId()), w.attemptNo(), started,
                    r.status(), r.durationMs(), r.error(), r.excerpt()));
            Instant now = Instant.now();
            if (r.success()) {
                deliveries.finishAttempt(w.deliveryId(), WebhookDelivery.Status.DELIVERED, w.attemptNo(), now,
                        r.status(), null, now);
                subscriptions.recordSuccess(w.subscriptionId());
                metrics.webhookDelivered(w.eventType(), Duration.between(w.createdAt(), now));
                return;
            }
            subscriptions.recordFailure(w.subscriptionId());
            if (r.status() != null && r.status() == 410) {
                if (subscriptions.disableIfFailing(w.subscriptionId(), 0, "Endpoint answered 410 Gone") > 0) {
                    metrics.webhookDisabled("gone");
                }
            } else if (subscriptions.disableIfFailing(w.subscriptionId(), config.disableAfterFailures(),
                    "Disabled after %d consecutive failed attempts".formatted(config.disableAfterFailures())) > 0) {
                metrics.webhookDisabled("failures");
            }
            List<Duration> schedule = config.retrySchedule();
            boolean exhausted = w.attemptNo() > schedule.size();
            Instant next = exhausted ? now : now.plus(jitter(schedule.get(w.attemptNo() - 1)));
            String error = r.error() != null ? r.error() : "HTTP " + r.status();
            deliveries.finishAttempt(w.deliveryId(), exhausted ? WebhookDelivery.Status.FAILED : WebhookDelivery.Status.PENDING,
                    w.attemptNo(), next.truncatedTo(ChronoUnit.MICROS), r.status(), error, null);
        });
        if (!r.success()) {
            log.info("Webhook delivery {} attempt {} failed: {}", w.deliveryId(), w.attemptNo(),
                    r.error() != null ? r.error() : "HTTP " + r.status());
        }
    }

    private static Duration jitter(Duration base) {
        double factor = 0.8 + ThreadLocalRandom.current().nextDouble() * 0.4;
        return Duration.ofMillis((long) (base.toMillis() * factor));
    }

    private static long millisSince(long t0) {
        return (System.nanoTime() - t0) / 1_000_000;
    }
}

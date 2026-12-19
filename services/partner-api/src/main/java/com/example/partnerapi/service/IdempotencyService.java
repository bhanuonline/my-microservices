package com.example.partnerapi.service;

import com.example.partnerapi.config.PartnerApiProperties;
import com.example.partnerapi.domain.IdempotencyRecord;
import com.example.partnerapi.error.ErrorCode;
import com.example.partnerapi.error.Exceptions.BadRequestException;
import com.example.partnerapi.error.Exceptions.BusinessRuleViolationException;
import com.example.partnerapi.error.Exceptions.RetryableConflictException;
import com.example.partnerapi.repository.IdempotencyRecordRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.example.partnerapi.observability.PartnerApiMetrics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * Makes non-idempotent operations ({@code POST}) safe to retry, following
 * <a href="https://datatracker.ietf.org/doc/draft-ietf-httpapi-idempotency-key-header/">draft-ietf-httpapi-idempotency-key-header</a>.
 *
 * <p>The problem: a partner sends {@code POST /v1/orders}, the network drops the response, and
 * the partner cannot know whether the order exists. Retrying blindly creates a duplicate order.
 * With an {@code Idempotency-Key}, the retry returns the <i>original</i> response instead.
 *
 * <h2>Protocol</h2>
 * <table>
 *   <caption>Outcomes for a request with key K</caption>
 *   <tr><th>Stored state for (partner, K)</th><th>Same request?</th><th>Result</th></tr>
 *   <tr><td>none / expired</td><td>–</td><td>claim K, execute, store response</td></tr>
 *   <tr><td>COMPLETED</td><td>yes</td><td>replay stored response + {@code Idempotent-Replayed: true}</td></tr>
 *   <tr><td>any</td><td>no (different body)</td><td>422 {@code GEN-422-002}: key misuse</td></tr>
 *   <tr><td>IN_PROGRESS, lock fresh</td><td>yes</td><td>409 {@code GEN-409-003} + {@code Retry-After}</td></tr>
 *   <tr><td>IN_PROGRESS, lock expired</td><td>yes</td><td>take over (the first request crashed), execute</td></tr>
 * </table>
 *
 * <h2>Why it is correct</h2>
 * <ol>
 *   <li><b>Claim in its own committed transaction.</b> The unique {@code (owner_id, idem_key)}
 *       row is the lock; a concurrent duplicate sees it and gets 409 rather than executing.</li>
 *   <li><b>Business write + "COMPLETED" in one transaction.</b> Either both commit (the replay is
 *       always consistent with the data) or neither does. There is no window where the order
 *       exists but the key looks unused.</li>
 *   <li><b>Failure releases the key.</b> Only successes are stored, so a request rejected for
 *       insufficient stock can be retried with the same key once stock is available.</li>
 *   <li><b>Takeover is optimistic.</b> The record is {@code @Version}ed: if a slow original
 *       request finishes after another request took over its expired lock, its completion
 *       fails and its business transaction rolls back, so the work is never done twice.</li>
 *   <li><b>Per-partner namespace + request fingerprint</b> (SHA-256 of operation + canonical
 *       JSON body) prevent collisions between partners and silent misuse of a key.</li>
 * </ol>
 */
@Service
public class IdempotencyService {

    /** Request header carrying the key. */
    public static final String HEADER = "Idempotency-Key";
    /** Response header set on replays. */
    public static final String REPLAYED_HEADER = "Idempotent-Replayed";

    private static final Logger log = LoggerFactory.getLogger(IdempotencyService.class);
    /** Visible ASCII, 1–255 chars (UUIDs recommended). */
    private static final Pattern VALID_KEY = Pattern.compile("[\\x21-\\x7E]{1,255}");

    private final PartnerApiMetrics metrics;
    private final IdempotencyRecordRepository repository;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate requiresNew;
    private final TransactionTemplate required;
    private final Duration ttl;
    private final Duration lockTimeout;

    /**
     * @param repository   key store
     * @param objectMapper serialises fingerprints and stored bodies
     * @param txManager    transaction manager
     * @param properties   TTL and lock timeout
     * @param metrics      replay counter
     */
    public IdempotencyService(IdempotencyRecordRepository repository, ObjectMapper objectMapper,
                              PlatformTransactionManager txManager, PartnerApiProperties properties,
                              PartnerApiMetrics metrics) {
        this.metrics = metrics;
        this.repository = repository;
        this.objectMapper = objectMapper;
        this.requiresNew = new TransactionTemplate(txManager);
        this.requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.required = new TransactionTemplate(txManager);
        this.ttl = properties.idempotency().ttl();
        this.lockTimeout = properties.idempotency().lockTimeout();
    }

    /**
     * Runs {@code action} at most once per (partner, key), replaying its response afterwards.
     *
     * @param ownerId   partner namespace
     * @param key       {@code Idempotency-Key} header value; required
     * @param operation logical operation, part of the fingerprint (e.g. {@code POST /v1/orders})
     * @param request   parsed request body, part of the fingerprint
     * @param bodyType  response body type, to deserialise replays
     * @param action    the work; runs inside the transaction that also stores its response
     * @param <T>       response body type
     * @return the fresh or replayed response
     */
    public <T> ResponseEntity<T> execute(String ownerId, String key, String operation, Object request,
                                         Class<T> bodyType, Supplier<ResponseEntity<T>> action) {
        validateKey(key);
        String hash = fingerprint(operation, request);
        Claim claim = claim(ownerId, key, hash);
        if (claim.replay() != null) {
            log.info("Idempotent replay partner={} key={}", ownerId, key);
            return replay(claim.replay(), bodyType);
        }
        try {
            return required.execute(tx -> {
                ResponseEntity<T> response = action.get();
                IdempotencyRecord record = repository.findById(claim.recordId()).orElseThrow();
                record.complete(response.getStatusCode().value(),
                        response.getHeaders().getFirst(HttpHeaders.LOCATION),
                        response.getHeaders().getETag(),
                        toJson(response.getBody()));
                repository.flush();     // version check now, inside the business transaction
                return response;
            });
        } catch (RuntimeException e) {
            release(claim.recordId());
            throw e;
        }
    }

    /** Hourly purge of expired keys. */
    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT5M")
    public void purgeExpired() {
        Integer deleted = requiresNew.execute(tx -> repository.deleteExpired(Instant.now()));
        if (deleted != null && deleted > 0) {
            log.info("Purged {} expired idempotency keys", deleted);
        }
    }

    // ------------------------------------------------------------------ internals

    private record Claim(Long recordId, IdempotencyRecord replay) {
    }

    private Claim claim(String ownerId, String key, String hash) {
        try {
            return requiresNew.execute(tx -> doClaim(ownerId, key, hash));
        } catch (DataIntegrityViolationException race) {
            // Another request inserted the same key between our read and our insert:
            // re-run, which now sees its row (→ 409 in progress, or replay).
            return requiresNew.execute(tx -> doClaim(ownerId, key, hash));
        }
    }

    private Claim doClaim(String ownerId, String key, String hash) {
        Instant now = Instant.now();
        Optional<IdempotencyRecord> existing = repository.findByOwnerIdAndKey(ownerId, key);
        if (existing.isPresent()) {
            IdempotencyRecord r = existing.get();
            if (r.getExpiresAt().isBefore(now)) {
                repository.delete(r);
                repository.flush();          // delete before re-insert (Hibernate flushes inserts first)
            } else {
                if (!r.getRequestHash().equals(hash)) {
                    throw new BusinessRuleViolationException(ErrorCode.IDEMPOTENCY_KEY_REUSED,
                            "This Idempotency-Key was already used for a different request; use a new key per operation");
                }
                if (r.getState() == IdempotencyRecord.State.COMPLETED) {
                    return new Claim(null, r);
                }
                if (r.getLockedUntil().isAfter(now)) {
                    long wait = Math.max(1, Duration.between(now, r.getLockedUntil()).toSeconds());
                    throw new RetryableConflictException(ErrorCode.IDEMPOTENCY_IN_PROGRESS,
                            "A request with this Idempotency-Key is still being processed; retry later",
                            (int) Math.min(wait, 5));
                }
                log.warn("Taking over abandoned idempotency key partner={} key={}", ownerId, key);
                r.relock(now.plus(lockTimeout));
                repository.saveAndFlush(r);      // @Version: only one taker wins
                return new Claim(r.getId(), null);
            }
        }
        IdempotencyRecord created = repository.saveAndFlush(
                new IdempotencyRecord(ownerId, key, hash, now.plus(lockTimeout), now.plus(ttl)));
        return new Claim(created.getId(), null);
    }

    private void release(Long recordId) {
        try {
            requiresNew.executeWithoutResult(tx -> repository.deleteById(recordId));
        } catch (RuntimeException e) {
            // The lock will expire on its own; never mask the original error.
            log.warn("Could not release idempotency key {}: {}", recordId, e.getMessage());
        }
    }

    private <T> ResponseEntity<T> replay(IdempotencyRecord r, Class<T> bodyType) {
        metrics.idempotentReplay(r.getOwnerId());
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(r.getResponseStatus())
                .header(REPLAYED_HEADER, "true");
        if (r.getResponseLocation() != null) {
            builder.header(HttpHeaders.LOCATION, r.getResponseLocation());
        }
        if (r.getResponseEtag() != null) {
            builder.header(HttpHeaders.ETAG, r.getResponseEtag());
        }
        try {
            return builder.body(r.getResponseBody() == null ? null : objectMapper.readValue(r.getResponseBody(), bodyType));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Stored idempotent response is unreadable", e);
        }
    }

    /**
     * @param key header value
     * @throws BadRequestException 400 {@code GEN-400-005} when missing, {@code GEN-400-006} when malformed
     */
    public static void validateKey(String key) {
        if (key == null || key.isEmpty()) {
            throw new BadRequestException(ErrorCode.IDEMPOTENCY_KEY_REQUIRED,
                    "This operation requires an Idempotency-Key header (a UUID per logical operation)");
        }
        if (!VALID_KEY.matcher(key).matches()) {
            throw new BadRequestException(ErrorCode.IDEMPOTENCY_KEY_INVALID, HEADER,
                    "must be 1-255 visible ASCII characters (a UUID is recommended)");
        }
    }

    private String fingerprint(String operation, Object request) {
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            sha.update(operation.getBytes(StandardCharsets.UTF_8));
            sha.update((byte) '\n');
            sha.update(objectMapper.writeValueAsBytes(request));   // canonical: parsed DTO, fixed member order
            return HexFormat.of().formatHex(sha.digest());
        } catch (NoSuchAlgorithmException | JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private String toJson(Object body) {
        try {
            return body == null ? null : objectMapper.writeValueAsString(body);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}

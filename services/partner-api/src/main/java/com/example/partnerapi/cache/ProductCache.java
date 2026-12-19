package com.example.partnerapi.cache;

import com.example.partnerapi.api.dto.ProductResponse;
import com.example.partnerapi.config.RedisSettings;
import com.example.partnerapi.redis.RedisGuard;
import com.example.partnerapi.service.Versioned;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Read-through cache for {@code GET /v1/products/{id}}, in Redis, shared by all instances.
 *
 * <h2>Correctness first</h2>
 * The classic cache-aside race: reader A misses, reads version 4 from the database; writer B
 * commits version 5 and deletes the entry; A then writes version 4 back, and the cache serves
 * a stale product until the TTL. Two rules prevent it:
 * <ol>
 *   <li><b>Invalidate after commit</b> with a <i>tombstone</i> ({@code t|5}) instead of a delete:
 *       it remembers the newest version.</li>
 *   <li><b>Version-guarded writes</b>: an atomic Lua script refuses to store a version older
 *       than what the key holds (entry or tombstone). A's version 4 is rejected; the next
 *       reader stores version 5.</li>
 * </ol>
 * Invalidation runs after commit (never before: a reader could re-cache the old row before the
 * commit) and is triggered by a JPA entity listener, so every write path is covered: product
 * API, stock changes from orders, imports. The TTL is a safety net if an invalidation is lost
 * (for example Redis was down at commit time).
 *
 * <h2>Entry</h2>
 * {@code v|<version>|<ownerId>|<json>}. The owner is checked on every hit: a partner never gets
 * another partner's product from the cache. Deleted products are never cached.
 *
 * <h2>Failure</h2>
 * Any Redis error is a miss (read from the database) and opens {@link RedisGuard}.
 */
@Component
public class ProductCache implements MeterBinder {

    private static final String GUARDED_SET = ProductCacheScripts.GUARDED_SET;
    private static final RedisScript<Long> SET_SCRIPT = RedisScript.of(GUARDED_SET, Long.class);

    private final StringRedisTemplate redis;
    private final ObjectMapper json;
    private final RedisGuard guard;
    private final String prefix;
    private final String ttlMillis;
    private final boolean enabled;
    private Counter hits;
    private Counter misses;

    /**
     * @param redis    connection (present when Redis is enabled)
     * @param json     serialisation of the response body
     * @param guard    circuit breaker
     * @param settings TTL, prefix, switches
     */
    public ProductCache(ObjectProvider<StringRedisTemplate> redis, ObjectMapper json, RedisGuard guard, RedisSettings settings) {
        this.redis = settings.enabled() && settings.productCache() ? redis.getIfAvailable() : null;
        this.enabled = this.redis != null;
        this.json = json;
        this.guard = guard;
        this.prefix = settings.keyPrefix() + "product:";
        this.ttlMillis = String.valueOf(settings.productCacheTtl().toMillis());
    }

    @Override
    public void bindTo(MeterRegistry registry) {
        hits = Counter.builder("partner_api.product_cache.requests").tag("result", "hit")
                .description("Product cache lookups").register(registry);
        misses = Counter.builder("partner_api.product_cache.requests").tag("result", "miss")
                .description("Product cache lookups").register(registry);
    }

    /**
     * @param partnerId caller
     * @param id        product id
     * @return the cached product if present, current as far as the cache knows, and owned by the caller
     */
    public Optional<Versioned<ProductResponse>> get(String partnerId, UUID id) {
        if (!enabled || !guard.available()) {
            return Optional.empty();
        }
        try {
            String raw = redis.opsForValue().get(prefix + id);
            guard.succeeded();
            Optional<Versioned<ProductResponse>> hit = decode(raw, partnerId);
            count(hit.isPresent());
            return hit;
        } catch (RuntimeException e) {
            guard.failed(RedisGuard.Op.CACHE, e);
            count(false);
            return Optional.empty();
        }
    }

    /**
     * Stores what was just read from the database, unless the cache already knows a newer version.
     *
     * @param ownerId owner of the product
     * @param product body and version
     */
    public void put(String ownerId, Versioned<ProductResponse> product) {
        if (!enabled || !guard.available()) {
            return;
        }
        try {
            String value = "v|" + product.version() + "|" + ownerId + "|" + json.writeValueAsString(product.body());
            redis.execute(SET_SCRIPT, List.of(prefix + product.body().id()), String.valueOf(product.version()), value, ttlMillis);
            guard.succeeded();
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        } catch (RuntimeException e) {
            guard.failed(RedisGuard.Op.CACHE, e);
        }
    }

    /**
     * Marks the product changed at {@code version}, after the current transaction commits (now if
     * there is none). Older versions can't be cached again.
     *
     * @param id      product id
     * @param version the version just written
     */
    public void invalidateAfterCommit(UUID id, long version) {
        afterCommit(() -> tombstone(id, version));
    }

    /**
     * Removes the entry after commit: for changes made outside JPA (a native update) whose
     * version isn't known here.
     *
     * @param id product id
     */
    public void evictAfterCommit(UUID id) {
        afterCommit(() -> {
            try {
                redis.delete(prefix + id);
            } catch (RuntimeException e) {
                guard.failed(RedisGuard.Op.CACHE, e);
            }
        });
    }

    private void tombstone(UUID id, long version) {
        try {
            redis.execute(SET_SCRIPT, List.of(prefix + id), String.valueOf(version), "t|" + version, ttlMillis);
        } catch (RuntimeException e) {
            // The TTL bounds the staleness; nothing else to do without Redis.
            guard.failed(RedisGuard.Op.CACHE, e);
        }
    }

    private void afterCommit(Runnable action) {
        if (!enabled) {
            return;
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }

    private Optional<Versioned<ProductResponse>> decode(String raw, String partnerId) {
        if (raw == null || !raw.startsWith("v|")) {
            return Optional.empty();                         // absent or tombstone
        }
        String[] parts = raw.split("\\|", 4);
        if (parts.length != 4 || !parts[2].equals(partnerId)) {
            return Optional.empty();                         // another partner's product: let the database say 404
        }
        try {
            return Optional.of(new Versioned<>(json.readValue(parts[3], ProductResponse.class), Long.parseLong(parts[1])));
        } catch (JsonProcessingException | NumberFormatException e) {
            return Optional.empty();
        }
    }

    private void count(boolean hit) {
        Counter c = hit ? hits : misses;
        if (c != null) {
            c.increment();
        }
    }
}

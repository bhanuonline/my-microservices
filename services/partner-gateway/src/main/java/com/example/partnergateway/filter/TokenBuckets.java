package com.example.partnergateway.filter;

import com.example.partnergateway.config.GatewaySettings.Limit;

import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * In-memory token buckets, one per key. Edge flood protection only: limits are per gateway
 * instance (N instances let through N×), which is fine for "stop a runaway client before it
 * reaches the backend". Exact, plan-based quotas shared by all instances are partner-api's job
 * (Redis-backed, Phase 9).
 */
final class TokenBuckets {

    private static final long IDLE_NANOS = Duration.ofMinutes(10).toNanos();
    private static final int SWEEP_EVERY = 10_000;

    private final Limit limit;
    private final Clock clock;
    private final ConcurrentHashMap<String, Bucket> buckets = new ConcurrentHashMap<>();
    private final AtomicLong calls = new AtomicLong();

    TokenBuckets(Limit limit, Clock clock) {
        this.limit = limit;
        this.clock = clock;
    }

    /**
     * @param key client IP or partner id
     * @return zero if allowed, else how long until a token is available
     */
    Duration take(String key) {
        long now = nanos();
        if (calls.incrementAndGet() % SWEEP_EVERY == 0) {
            buckets.values().removeIf(b -> b.idleSince(now) > IDLE_NANOS);   // bounded memory under many IPs
        }
        return buckets.computeIfAbsent(key, k -> new Bucket(limit.capacity(), now)).take(now, limit);
    }

    int size() {
        return buckets.size();
    }

    private long nanos() {
        java.time.Instant i = clock.instant();
        return i.getEpochSecond() * 1_000_000_000L + i.getNano();
    }

    private static final class Bucket {
        private double tokens;
        private long last;

        Bucket(double tokens, long now) {
            this.tokens = tokens;
            this.last = now;
        }

        synchronized Duration take(long now, Limit limit) {
            tokens = Math.min(limit.capacity(), tokens + (now - last) / 1e9 * limit.perSecond());
            last = now;
            if (tokens >= 1) {
                tokens -= 1;
                return Duration.ZERO;
            }
            return Duration.ofNanos((long) Math.ceil((1 - tokens) / limit.perSecond() * 1e9));
        }

        synchronized long idleSince(long now) {
            return now - last;
        }
    }
}

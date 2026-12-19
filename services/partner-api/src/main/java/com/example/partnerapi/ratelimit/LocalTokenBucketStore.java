package com.example.partnerapi.ratelimit;

import com.example.partnerapi.config.PartnerApiProperties;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Function;
import java.util.function.LongSupplier;

/**
 * Buckets in this JVM. Exact for one instance; with N instances each has its own buckets (N×
 * the limit). Used when Redis is off, and as the fallback while Redis is unavailable.
 */
public class LocalTokenBucketStore implements TokenBucketStore {

    private final ConcurrentMap<String, Bucket> buckets = new ConcurrentHashMap<>();
    private final LongSupplier nanoClock;

    /** @param nanoClock monotonic clock */
    public LocalTokenBucketStore(LongSupplier nanoClock) {
        this.nanoClock = nanoClock;
    }

    @Override
    public RateLimiter.Decision take(String partnerId, int cost, PartnerApiProperties.Plan plan) {
        long now = nanoClock.getAsLong();
        Bucket bucket = buckets.computeIfAbsent(partnerId, k -> new Bucket(plan.capacity(), now));
        return bucket.take(cost, plan, now);
    }

    /**
     * Drops buckets that have refilled completely: they hold no information.
     *
     * @param planFor plan lookup
     */
    public void evictIdle(Function<String, PartnerApiProperties.Plan> planFor) {
        long now = nanoClock.getAsLong();
        buckets.entrySet().removeIf(e -> e.getValue().isFull(planFor.apply(e.getKey()), now));
    }

    private static final class Bucket {
        private double tokens;
        private long lastRefill;

        Bucket(int capacity, long now) {
            this.tokens = capacity;
            this.lastRefill = now;
        }

        synchronized RateLimiter.Decision take(int cost, PartnerApiProperties.Plan plan, long now) {
            double perNano = plan.capacity() / (double) plan.window().toNanos();
            tokens = Math.min(plan.capacity(), tokens + (now - lastRefill) * perNano);
            lastRefill = now;
            boolean allowed = tokens >= cost;
            if (allowed) {
                tokens -= cost;
            }
            return TokenBucketStore.decision(allowed, tokens, cost, plan);
        }

        synchronized boolean isFull(PartnerApiProperties.Plan plan, long now) {
            double perNano = plan.capacity() / (double) plan.window().toNanos();
            return tokens + (now - lastRefill) * perNano >= plan.capacity();
        }
    }
}

package com.example.partnerapi.ratelimit;

import com.example.partnerapi.config.PartnerApiProperties;
import com.example.partnerapi.redis.RedisGuard;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.function.LongSupplier;

/**
 * Token-bucket rate limiter, one bucket per partner.
 *
 * <p>A bucket holds up to {@code capacity} tokens and refills continuously at
 * {@code capacity / window}. Each request takes {@code cost} tokens (1, or more for expensive
 * operations). Compared with fixed windows ("120 per clock minute") this allows short bursts
 * without the double-burst at window edges, and gives an exact {@code Retry-After}.
 *
 * <p><b>Where buckets live.</b> With {@code partner-api.redis.enabled=true}, in Redis
 * ({@link RedisTokenBucketStore}): every instance shares one bucket per partner, so the limit
 * holds behind a load balancer. Otherwise in memory ({@link LocalTokenBucketStore}): exact for
 * one instance only.
 *
 * <p><b>Redis down: fail open, locally.</b> Requests are then limited by the in-memory buckets
 * of each instance (looser, never unlimited), and {@link RedisGuard} skips Redis for a cooldown so
 * requests don't each wait for a timeout. Rejecting all traffic because the limiter's store is
 * down would turn a Redis incident into an API outage.
 */
@Component
public class RateLimiter {

    /**
     * Outcome of a request.
     *
     * @param allowed           whether the request may proceed
     * @param capacity          bucket size (the policy quota)
     * @param windowSeconds     policy window
     * @param remaining         whole tokens left after this request
     * @param resetSeconds      seconds until the bucket is full again
     * @param retryAfterSeconds when not allowed: seconds until {@code cost} tokens are available
     */
    public record Decision(boolean allowed, int capacity, long windowSeconds, int remaining,
                           long resetSeconds, long retryAfterSeconds) {
    }

    private final PartnerApiProperties.RateLimit config;
    private final LocalTokenBucketStore local;
    private final TokenBucketStore shared;
    private final RedisGuard guard;

    /**
     * @param properties plans
     * @param redisStore the shared store, present when Redis is enabled
     * @param guard      Redis circuit breaker
     */
    @Autowired
    public RateLimiter(PartnerApiProperties properties, ObjectProvider<RedisTokenBucketStore> redisStore, RedisGuard guard) {
        this(properties, redisStore.getIfAvailable(), guard, System::nanoTime);
    }

    /** In-memory only (unit tests). */
    RateLimiter(PartnerApiProperties properties, LongSupplier nanoClock) {
        this(properties, null, new RedisGuard(false, java.time.Duration.ZERO, nanoClock), nanoClock);
    }

    RateLimiter(PartnerApiProperties properties, TokenBucketStore shared, RedisGuard guard, LongSupplier nanoClock) {
        this.config = properties.rateLimit();
        this.local = new LocalTokenBucketStore(nanoClock);
        this.shared = shared;
        this.guard = guard;
    }

    /** @return whether limiting is switched on */
    public boolean enabled() {
        return config.enabled();
    }

    /** @return tokens taken by expensive operations */
    public int heavyCost() {
        return config.heavyCost();
    }

    /**
     * @param partnerId client id
     * @param cost      tokens this request needs (capped at the bucket size, so it can always pass eventually)
     * @return decision
     */
    public Decision tryConsume(String partnerId, int cost) {
        PartnerApiProperties.Plan plan = config.planFor(partnerId);
        int capped = Math.min(cost, plan.capacity());
        if (shared != null && guard.available()) {
            try {
                Decision d = shared.take(partnerId, capped, plan);
                guard.succeeded();
                return d;
            } catch (RuntimeException e) {
                guard.failed(RedisGuard.Op.RATELIMIT, e);
            }
        }
        return local.take(partnerId, capped, plan);
    }

    /** Drops in-memory buckets that have refilled completely: they hold no information. */
    @Scheduled(fixedDelayString = "PT10M")
    public void evictIdle() {
        local.evictIdle(config::planFor);
    }
}

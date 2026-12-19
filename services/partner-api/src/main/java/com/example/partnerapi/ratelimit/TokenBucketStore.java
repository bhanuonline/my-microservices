package com.example.partnerapi.ratelimit;

import com.example.partnerapi.config.PartnerApiProperties;

/** Where token buckets live: this JVM, or Redis (shared by all instances). */
public interface TokenBucketStore {

    /**
     * Refills the partner's bucket for the elapsed time, then takes {@code cost} tokens if available.
     *
     * @param partnerId client id
     * @param cost      tokens needed (already capped at the capacity)
     * @param plan      the partner's plan
     * @return the decision
     */
    RateLimiter.Decision take(String partnerId, int cost, PartnerApiProperties.Plan plan);

    /**
     * Converts a bucket state into a decision (shared so both stores answer identically).
     *
     * @param allowed  whether the tokens were taken
     * @param tokens   tokens left
     * @param cost     tokens requested
     * @param plan     plan
     * @return decision with remaining, reset and retry-after
     */
    static RateLimiter.Decision decision(boolean allowed, double tokens, int cost, PartnerApiProperties.Plan plan) {
        double perSecond = plan.capacity() / (plan.window().toNanos() / 1_000_000_000d);
        long reset = (long) Math.ceil((plan.capacity() - tokens) / perSecond);
        long retryAfter = allowed ? 0 : Math.max(1, (long) Math.ceil((cost - tokens) / perSecond));
        return new RateLimiter.Decision(allowed, plan.capacity(), plan.window().toSeconds(),
                (int) Math.floor(tokens), reset, retryAfter);
    }
}

package com.example.partnerapi.ratelimit;

import com.example.partnerapi.config.PartnerApiProperties;
import com.example.partnerapi.redis.RedisGuard;

/** Test access to {@link RateLimiter}'s package-private constructor from other packages. */
public final class RateLimiterProbe {

    private RateLimiterProbe() {
    }

    /**
     * @param props  plans
     * @param shared shared store
     * @param guard  circuit breaker
     * @return a limiter using the shared store
     */
    public static RateLimiter shared(PartnerApiProperties props, TokenBucketStore shared, RedisGuard guard) {
        return new RateLimiter(props, shared, guard, System::nanoTime);
    }
}

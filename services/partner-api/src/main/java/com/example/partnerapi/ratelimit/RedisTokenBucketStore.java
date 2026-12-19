package com.example.partnerapi.ratelimit;

import com.example.partnerapi.config.PartnerApiProperties;
import com.example.partnerapi.config.RedisSettings;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Buckets in Redis, shared by every instance: N instances enforce one limit.
 *
 * <p>One Lua script per request, so refill + take + write is <b>atomic</b> (no read-modify-write
 * race between instances) and costs one round trip. The script takes the time from Redis
 * ({@code TIME}), not from the caller, so clock skew between instances can't mint tokens.
 * Each bucket is a hash {@code {tokens, ts}} that expires once it would be full again: idle
 * partners cost no memory.
 *
 * <p>Errors propagate; {@link RateLimiter} decides the fallback.
 */
@Component
@ConditionalOnProperty(name = "partner-api.redis.enabled", havingValue = "true")
public class RedisTokenBucketStore implements TokenBucketStore {

    /** KEYS[1] bucket; ARGV capacity, window ms, cost. Returns {allowed (0/1), tokens left (string)}. */
    static final String SCRIPT = """
            local capacity = tonumber(ARGV[1])
            local window_ms = tonumber(ARGV[2])
            local cost = tonumber(ARGV[3])
            local t = redis.call('TIME')
            local now = tonumber(t[1]) * 1000 + math.floor(tonumber(t[2]) / 1000)
            local state = redis.call('HMGET', KEYS[1], 'tokens', 'ts')
            local tokens = tonumber(state[1])
            local ts = tonumber(state[2])
            if tokens == nil or ts == nil then
              tokens = capacity
              ts = now
            end
            local per_ms = capacity / window_ms
            local elapsed = now - ts
            if elapsed < 0 then elapsed = 0 end
            tokens = math.min(capacity, tokens + elapsed * per_ms)
            local allowed = 0
            if tokens >= cost then
              tokens = tokens - cost
              allowed = 1
            end
            redis.call('HSET', KEYS[1], 'tokens', tostring(tokens), 'ts', tostring(now))
            local ttl = math.ceil((capacity - tokens) / per_ms)
            if ttl < 1000 then ttl = 1000 end
            redis.call('PEXPIRE', KEYS[1], ttl)
            return {allowed, tostring(tokens)}
            """;

    @SuppressWarnings("rawtypes")
    private static final RedisScript<List> TAKE = RedisScript.of(SCRIPT, List.class);

    private final StringRedisTemplate redis;
    private final String prefix;

    /**
     * @param redis    connection
     * @param settings key prefix
     */
    public RedisTokenBucketStore(StringRedisTemplate redis, RedisSettings settings) {
        this.redis = redis;
        this.prefix = settings.keyPrefix() + "rl:";
    }

    @Override
    public RateLimiter.Decision take(String partnerId, int cost, PartnerApiProperties.Plan plan) {
        List<?> r = redis.execute(TAKE, List.of(prefix + partnerId),
                String.valueOf(plan.capacity()), String.valueOf(plan.window().toMillis()), String.valueOf(cost));
        if (r == null || r.size() != 2) {
            throw new IllegalStateException("Unexpected rate-limit script result: " + r);
        }
        boolean allowed = ((Number) r.get(0)).longValue() == 1;
        double tokens = Double.parseDouble(r.get(1).toString());
        return TokenBucketStore.decision(allowed, tokens, cost, plan);
    }
}

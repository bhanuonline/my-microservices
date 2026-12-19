package com.example.partnerapi.redis;

import com.example.partnerapi.config.RedisSettings;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * Circuit breaker for Redis: Redis is an optimisation and a coordination aid here, never a
 * dependency the API may go down with.
 * <p>
 * After an error, callers skip Redis for {@code fallbackCooldown} and use their local fallback
 * (in-memory buckets, or the database for reads). One request then probes Redis again. Without
 * this, every request would pay the command timeout while Redis is down.
 * <p>
 * Metrics: {@code partner_api_redis_degraded} (1 while on the fallback) and
 * {@code partner_api_redis_errors_total{op}}.
 */
@Component
public class RedisGuard implements MeterBinder {

    /** Operations that use Redis (bounded metric tag). */
    public enum Op { RATELIMIT, CACHE }

    private static final Logger log = LoggerFactory.getLogger(RedisGuard.class);

    private final boolean enabled;
    private final long cooldownNanos;
    private final LongSupplier nanoClock;
    private final Map<Op, Counter> errors = new ConcurrentHashMap<>();
    private volatile long openUntil;
    private volatile boolean open;

    /** @param settings Redis settings */
    @Autowired
    public RedisGuard(RedisSettings settings) {
        this(settings.enabled(), settings.fallbackCooldown(), System::nanoTime);
    }

    /**
     * @param enabled   whether Redis is used at all
     * @param cooldown  how long to stay on the fallback after an error
     * @param nanoClock clock (tests)
     */
    public RedisGuard(boolean enabled, Duration cooldown, LongSupplier nanoClock) {
        this.enabled = enabled;
        this.cooldownNanos = cooldown.toNanos();
        this.nanoClock = nanoClock;
    }

    /** @return whether to try Redis now (enabled, and not cooling down after an error) */
    public boolean available() {
        return enabled && (!open || nanoClock.getAsLong() - openUntil >= 0);
    }

    /** Records a successful call: closes the circuit. */
    public void succeeded() {
        if (open) {
            open = false;
            log.info("Redis is back: leaving the local fallback");
        }
    }

    /**
     * Records a failed call: open the circuit for the cooldown.
     *
     * @param op what was attempted
     * @param e  the error
     */
    public void failed(Op op, RuntimeException e) {
        Counter c = errors.get(op);
        if (c != null) {
            c.increment();
        }
        if (!open) {
            log.warn("Redis unavailable ({}): using the local fallback for {} ms: {}", op, cooldownNanos / 1_000_000, e.toString());
        }
        openUntil = nanoClock.getAsLong() + cooldownNanos;
        open = true;
    }

    /** @return true while callers use their fallback */
    public boolean degraded() {
        return enabled && open;
    }

    @Override
    public void bindTo(MeterRegistry registry) {
        Gauge.builder("partner_api.redis.degraded", this, g -> g.degraded() ? 1 : 0)
                .description("1 while Redis is unavailable and local fallbacks are used").register(registry);
        for (Op op : Op.values()) {
            errors.put(op, Counter.builder("partner_api.redis.errors").description("Failed Redis calls")
                    .tag("op", op.name().toLowerCase()).register(registry));
        }
    }
}

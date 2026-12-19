package com.example.partnerapi.ratelimit;

import com.example.partnerapi.config.PartnerApiProperties;
import com.example.partnerapi.config.RedisSettings;
import com.example.partnerapi.redis.RedisGuard;
import com.example.partnerapi.support.RedisTestServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The Redis token bucket: one limit across instances, atomic under concurrency, the same
 * headers as the in-memory store, and a local fallback while Redis is down.
 * Two {@link RateLimiter}s sharing one Redis stand in for two instances.
 */
class RedisTokenBucketStoreTest {

    static final String PARTNER = "partner-x";

    RedisTestServer redis;
    StringRedisTemplate template;
    final AtomicLong nanos = new AtomicLong();
    RedisGuard guard;

    @BeforeEach
    void start() {
        redis = new RedisTestServer().start();
        template = redis.template();
        guard = new RedisGuard(true, Duration.ofSeconds(10), nanos::get);
    }

    @AfterEach
    void stop() {
        redis.stop();
    }

    private PartnerApiProperties props(int capacity, Duration window) {
        PartnerApiProperties.Plan plan = new PartnerApiProperties.Plan(capacity, window);
        PartnerApiProperties.RateLimit rl = new PartnerApiProperties.RateLimit(true, plan, Map.of(), 5);
        return new PartnerApiProperties("https://x/", null, null, null, null, null, null, rl, null);
    }

    private RateLimiter instance(PartnerApiProperties props) {
        RedisSettings settings = new RedisSettings(true, "test:", Duration.ofSeconds(10), true, Duration.ofMinutes(5));
        return new RateLimiter(props, new RedisTokenBucketStore(template, settings), guard, nanos::get);
    }

    @Test
    @DisplayName("two instances share one budget (in memory, each would allow the full limit)")
    void oneLimitAcrossInstances() {
        PartnerApiProperties p = props(5, Duration.ofMinutes(1));
        RateLimiter a = instance(p);
        RateLimiter b = instance(p);
        assertThat(a.tryConsume(PARTNER, 1).allowed()).isTrue();
        assertThat(b.tryConsume(PARTNER, 1).allowed()).isTrue();
        assertThat(a.tryConsume(PARTNER, 1).allowed()).isTrue();
        assertThat(b.tryConsume(PARTNER, 2).remaining()).isZero();
        RateLimiter.Decision denied = a.tryConsume(PARTNER, 1);
        assertThat(denied.allowed()).isFalse();
        assertThat(denied.retryAfterSeconds()).isEqualTo(12);          // 1 token per 12 s
        assertThat(denied.resetSeconds()).isEqualTo(60);
        assertThat(b.tryConsume("partner-y", 1).allowed()).isTrue();    // buckets are per partner
    }

    @Test
    @DisplayName("refill follows Redis time, and gives the same numbers as the in-memory store")
    void refillAndParityWithLocal() {
        PartnerApiProperties p = props(10, Duration.ofSeconds(10));
        RateLimiter shared = instance(p);
        RateLimiter local = new RateLimiter(p, nanos::get);
        for (int i = 0; i < 10; i++) {
            assertThat(shared.tryConsume(PARTNER, 1)).isEqualTo(local.tryConsume(PARTNER, 1));
        }
        assertThat(shared.tryConsume(PARTNER, 1)).isEqualTo(local.tryConsume(PARTNER, 1)).extracting("allowed").isEqualTo(false);
        redis.clock().advance(Duration.ofSeconds(3));
        nanos.addAndGet(Duration.ofSeconds(3).toNanos());
        RateLimiter.Decision d = shared.tryConsume(PARTNER, 2);
        assertThat(d).isEqualTo(local.tryConsume(PARTNER, 2));
        assertThat(d.allowed()).isTrue();
        assertThat(d.remaining()).isEqualTo(1);
    }

    @Test
    @DisplayName("a bucket expires once it would be full again: idle partners cost no memory")
    void idleBucketsExpire() {
        instance(props(10, Duration.ofSeconds(10))).tryConsume(PARTNER, 4);
        Long ttl = template.getExpire("test:rl:" + PARTNER, java.util.concurrent.TimeUnit.MILLISECONDS);
        assertThat(ttl).isBetween(3_000L, 4_000L);      // 4 tokens at 1/s
    }

    @Test
    @DisplayName("atomic: 100 concurrent requests from 2 instances, capacity 20 → exactly 20 pass")
    void atomicUnderConcurrency() throws Exception {
        PartnerApiProperties p = props(20, Duration.ofHours(1));
        RateLimiter a = instance(p);
        RateLimiter b = instance(p);
        ExecutorService pool = Executors.newFixedThreadPool(16);
        try {
            List<Callable<Boolean>> calls = new ArrayList<>();
            for (int i = 0; i < 100; i++) {
                RateLimiter r = i % 2 == 0 ? a : b;
                calls.add(() -> r.tryConsume(PARTNER, 1).allowed());
            }
            long allowed = 0;
            for (Future<Boolean> f : pool.invokeAll(calls)) {
                allowed += f.get() ? 1 : 0;
            }
            assertThat(allowed).isEqualTo(20);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("Redis down: fail open to local buckets (still limited), skip Redis for the cooldown, then recover")
    void fallbackWhileRedisIsDown() {
        PartnerApiProperties p = props(3, Duration.ofHours(1));
        RateLimiter a = instance(p);
        a.tryConsume(PARTNER, 3);                            // the shared bucket is now empty
        redis.stop();

        assertThat(a.tryConsume(PARTNER, 1).allowed()).isTrue();     // local bucket: still served
        assertThat(guard.degraded()).isTrue();
        long start = System.nanoTime();
        a.tryConsume(PARTNER, 1);
        a.tryConsume(PARTNER, 1);
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofMillis(100));  // no timeouts: circuit open
        assertThat(a.tryConsume(PARTNER, 1).allowed()).isFalse();    // ...but never unlimited

        redis.restart();                                     // empty Redis, as after a restart
        nanos.addAndGet(Duration.ofSeconds(11).toNanos());   // cooldown over: probe Redis again
        assertThat(a.tryConsume(PARTNER, 1).allowed()).isTrue();
        assertThat(guard.degraded()).isFalse();
        assertThat(template.hasKey("test:rl:" + PARTNER)).isTrue();
    }
}

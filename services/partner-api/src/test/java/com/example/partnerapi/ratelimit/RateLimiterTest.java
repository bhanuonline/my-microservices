package com.example.partnerapi.ratelimit;

import com.example.partnerapi.config.PartnerApiProperties;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

class RateLimiterTest {

    private final AtomicLong clock = new AtomicLong();

    private RateLimiter limiter() {
        PartnerApiProperties.RateLimit rl = new PartnerApiProperties.RateLimit(true,
                new PartnerApiProperties.Plan(10, Duration.ofSeconds(10)),
                Map.of("gold", new PartnerApiProperties.Plan(100, Duration.ofSeconds(10))), 5);
        PartnerApiProperties props = new PartnerApiProperties("https://x/", null, null, null, null, null, null, rl, null);
        return new RateLimiter(props, clock::get);
    }

    @Test
    void burstThenRefillsContinuously() {
        RateLimiter l = limiter();
        for (int i = 0; i < 10; i++) {
            assertThat(l.tryConsume("p", 1).allowed()).isTrue();
        }
        RateLimiter.Decision denied = l.tryConsume("p", 1);
        assertThat(denied.allowed()).isFalse();
        assertThat(denied.retryAfterSeconds()).isEqualTo(1);           // 1 token per second
        assertThat(denied.resetSeconds()).isEqualTo(10);
        clock.addAndGet(Duration.ofMillis(2500).toNanos());
        assertThat(l.tryConsume("p", 1).remaining()).isEqualTo(1);       // 2.5 refilled, 1 taken
    }

    @Test
    void costIsWeightedAndCappedAtCapacity() {
        RateLimiter l = limiter();
        assertThat(l.tryConsume("p", 5).remaining()).isEqualTo(5);
        assertThat(l.tryConsume("p", 6).allowed()).isFalse();
        RateLimiter.Decision d = l.tryConsume("q", 50);                   // more than the bucket: capped
        assertThat(d.allowed()).isTrue();
        assertThat(d.remaining()).isZero();
    }

    @Test
    void plansArePerPartner() {
        RateLimiter l = limiter();
        assertThat(l.tryConsume("gold", 1).capacity()).isEqualTo(100);
        assertThat(l.tryConsume("other", 1).capacity()).isEqualTo(10);
    }
}

package com.example.partnerapi.redis;

import com.example.partnerapi.config.PartnerApiProperties;
import com.example.partnerapi.config.RedisSettings;
import com.example.partnerapi.ratelimit.RateLimiterProbe;
import com.example.partnerapi.ratelimit.RedisTokenBucketStore;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The Lua scripts against a real Redis 7 (the other Redis tests use an in-process server,
 * which is close to Redis but is not Redis). Skipped where Docker isn't available.
 */
@Testcontainers(disabledWithoutDocker = true)
class RealRedisIntegrationTest {

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7.2-alpine").withExposedPorts(6379);

    static StringRedisTemplate template;
    static final RedisSettings SETTINGS = new RedisSettings(true, "it:", Duration.ofSeconds(10), true, Duration.ofMinutes(5));

    @BeforeAll
    static void connect() {
        LettuceConnectionFactory f = new LettuceConnectionFactory(
                new RedisStandaloneConfiguration(REDIS.getHost(), REDIS.getMappedPort(6379)));
        f.afterPropertiesSet();
        f.start();
        template = new StringRedisTemplate(f);
    }

    @Test
    @DisplayName("token bucket script: shared budget, retry-after, TTL on the key")
    void tokenBucket() {
        PartnerApiProperties.Plan plan = new PartnerApiProperties.Plan(5, Duration.ofMinutes(1));
        PartnerApiProperties props = new PartnerApiProperties("https://x/", null, null, null, null, null, null,
                new PartnerApiProperties.RateLimit(true, plan, Map.of(), 5), null);
        RedisGuard guard = new RedisGuard(true, Duration.ofSeconds(10), System::nanoTime);
        var a = RateLimiterProbe.shared(props, new RedisTokenBucketStore(template, SETTINGS), guard);
        var b = RateLimiterProbe.shared(props, new RedisTokenBucketStore(template, SETTINGS), guard);
        assertThat(a.tryConsume("p", 3).allowed()).isTrue();
        assertThat(b.tryConsume("p", 2).allowed()).isTrue();
        var denied = a.tryConsume("p", 1);
        assertThat(denied.allowed()).isFalse();
        assertThat(denied.retryAfterSeconds()).isBetween(11L, 12L);
        assertThat(template.getExpire("it:rl:p", TimeUnit.MILLISECONDS)).isPositive();
        assertThat(guard.degraded()).isFalse();
    }

    @Test
    @DisplayName("cache guard script: older versions are refused, equal or newer are stored")
    void guardedSet() {
        var script = org.springframework.data.redis.core.script.RedisScript.of(
                com.example.partnerapi.cache.ProductCacheScripts.GUARDED_SET, Long.class);
        java.util.List<String> key = java.util.List.of("it:product:x");
        assertThat(template.execute(script, key, "5", "t|5", "60000")).isEqualTo(1L);
        assertThat(template.execute(script, key, "4", "v|4|p|{}", "60000")).isZero();
        assertThat(template.execute(script, key, "5", "v|5|p|{}", "60000")).isEqualTo(1L);
        assertThat(template.opsForValue().get("it:product:x")).isEqualTo("v|5|p|{}");
    }
}

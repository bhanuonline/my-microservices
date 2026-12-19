package com.example.partnerapi.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Redis usage ({@code partner-api.redis.*}). The connection itself is Spring's
 * {@code spring.data.redis.*}.
 *
 * @param enabled          use Redis for rate-limit buckets and the product cache. Off: in-memory
 *                         buckets (correct for one instance only) and no cache
 * @param keyPrefix        prefix of every key, so services can share one Redis
 * @param fallbackCooldown after a Redis error, how long to stay on the local fallback before
 *                         trying Redis again (avoids paying a timeout on every request)
 * @param productCache     cache {@code GET /v1/products/{id}}
 * @param productCacheTtl  safety net: an entry expires even if an invalidation was lost
 */
@ConfigurationProperties("partner-api.redis")
public record RedisSettings(@DefaultValue("false") boolean enabled,
                            @DefaultValue("partner-api:") String keyPrefix,
                            @DefaultValue("PT10S") Duration fallbackCooldown,
                            @DefaultValue("true") boolean productCache,
                            @DefaultValue("PT5M") Duration productCacheTtl) {
}

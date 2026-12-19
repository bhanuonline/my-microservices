package com.example.partnergateway.config;

import org.springframework.cloud.gateway.filter.factory.RetryGatewayFilterFactory.RetryConfig;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.GatewayFilterSpec;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.cloud.gateway.support.RouteMetadataUtils;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;

import java.time.Duration;

/**
 * The partner-facing surface. Anything not listed here has no route and gets 404, so
 * partner-api's {@code /internal/**} (operators, HTTP Basic) and {@code /actuator/**} are
 * unreachable from outside by construction, not by a deny rule someone could forget to update.
 * <p>
 * Every route goes through one circuit breaker ({@code partner-api}): when the backend is down
 * or hanging, partners get a fast {@code 503 GEN-503-001} instead of piling up waiting
 * connections. It counts transport failures and timeouts only; backend answers, 5xx included,
 * are passed through untouched (they carry partner-api's own problem codes).
 */
@Configuration
public class Routes {

    /** Circuit breaker instance shared by all routes (resilience4j settings in application.yml). */
    public static final String BREAKER = "partner-api";

    @Bean
    RouteLocator partnerRoutes(RouteLocatorBuilder routes, GatewaySettings settings) {
        String backend = settings.backendUri().toString();
        long standard = settings.timeouts().standard().toMillis();
        long transfer = settings.timeouts().transfer().toMillis();
        long connect = settings.timeouts().connect().toMillis();
        return routes.routes()
                // Published contracts: public, read-only.
                .route("openapi", r -> r.method(HttpMethod.GET).and().path("/v3/api-docs/public-v1", "/v3/api-docs/public-v2")
                        .filters(f -> resilient(f, true))
                        .metadata(RouteMetadataUtils.RESPONSE_TIMEOUT_ATTR, standard)
                        .metadata(RouteMetadataUtils.CONNECT_TIMEOUT_ATTR, connect)
                        .uri(backend))
                // Streams and files: long timeout, no automatic retry (a retried download restarts from zero).
                .route("transfer-download", r -> r.method(HttpMethod.GET)
                        .and().path("/v1/products/export", "/v1/reports/{id}/file", "/v1/products/imports/{id}/file")
                        .filters(f -> resilient(f, false))
                        .metadata(RouteMetadataUtils.RESPONSE_TIMEOUT_ATTR, transfer)
                        .metadata(RouteMetadataUtils.CONNECT_TIMEOUT_ATTR, connect)
                        .uri(backend))
                .route("transfer-upload", r -> r.method(HttpMethod.POST).and().path("/v1/products/imports")
                        .filters(f -> resilient(f, false))
                        .metadata(RouteMetadataUtils.RESPONSE_TIMEOUT_ATTR, transfer)
                        .metadata(RouteMetadataUtils.CONNECT_TIMEOUT_ATTR, connect)
                        .uri(backend))
                // The API itself (both major versions).
                .route("partner-api", r -> r.path("/v1", "/v1/**", "/v2", "/v2/**")
                        .filters(f -> resilient(f, true))
                        .metadata(RouteMetadataUtils.RESPONSE_TIMEOUT_ATTR, standard)
                        .metadata(RouteMetadataUtils.CONNECT_TIMEOUT_ATTR, connect)
                        .uri(backend))
                .build();
    }

    /**
     * @param retryReads retry GET/HEAD once on 502/503/504 or a connection failure. Writes are
     *                   never retried here: whether a POST may be repeated depends on its
     *                   Idempotency-Key, which the client owns, so retries of writes belong in the
     *                   client (the SDKs do it, reusing the key). A gateway retrying a write it
     *                   can't see the outcome of could create two orders.
     */
    private static GatewayFilterSpec resilient(GatewayFilterSpec f, boolean retryReads) {
        f.circuitBreaker(c -> c.setName(BREAKER));
        if (retryReads) {
            f.retry(c -> configureRetry(c));
        }
        return f;
    }

    private static void configureRetry(RetryConfig c) {
        c.setRetries(1);
        c.setMethods(HttpMethod.GET, HttpMethod.HEAD);
        c.setSeries();                                       // not "any 5xx": a 500 is a bug, not a blip
        c.setStatuses(HttpStatus.BAD_GATEWAY, HttpStatus.SERVICE_UNAVAILABLE, HttpStatus.GATEWAY_TIMEOUT);
        c.setBackoff(Duration.ofMillis(50), Duration.ofMillis(200), 2, true);
    }
}

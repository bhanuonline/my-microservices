package com.example.partnergateway.filter;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.gateway.route.Route;
import org.springframework.cloud.gateway.support.ServerWebExchangeUtils;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatusCode;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import static net.logstash.logback.argument.StructuredArguments.kv;

/**
 * One structured log line per request (logger {@code ACCESS}): request id, partner, route,
 * method, path (no query string: it may carry personal data), status, duration and client IP.
 * The request id joins it with partner-api's own logs for the same call.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 2)
public class AccessLog implements WebFilter {

    private static final Logger log = LoggerFactory.getLogger("ACCESS");

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        long start = System.nanoTime();
        return chain.filter(exchange)
                .then(Mono.defer(() -> exchange.getPrincipal()
                        .filter(JwtAuthenticationToken.class::isInstance)
                        .map(p -> EdgeRateLimits.partner((JwtAuthenticationToken) p))
                        .defaultIfEmpty("-")))
                .doOnNext(partner -> write(exchange, partner, start))
                .doOnError(e -> write(exchange, "-", start))
                .then();
    }

    private static void write(ServerWebExchange exchange, String partner, long start) {
        Route route = exchange.getAttribute(ServerWebExchangeUtils.GATEWAY_ROUTE_ATTR);
        HttpStatusCode status = exchange.getResponse().getStatusCode();
        log.info("{} {} {}", exchange.getRequest().getMethod(), exchange.getRequest().getPath().value(), status == null ? 0 : status.value(),
                kv("requestId", RequestIdFilter.requestId(exchange)),
                kv("partner", partner),
                kv("route", route == null ? "-" : route.getId()),
                kv("status", status == null ? 0 : status.value()),
                kv("durationMs", (System.nanoTime() - start) / 1_000_000),
                kv("clientIp", EdgeRateLimits.clientIp(exchange)));
    }
}

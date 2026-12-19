package com.example.partnergateway.error;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.web.reactive.error.ErrorWebExceptionHandler;
import org.springframework.core.annotation.Order;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.http.HttpStatusCode;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.net.ConnectException;
import java.time.Duration;
import java.util.concurrent.TimeoutException;

/**
 * Turns every error raised inside the gateway (no route, backend unreachable, timeout, open
 * circuit) into a problem+json, replacing Spring's default HTML/JSON error page. Responses that
 * come <i>from</i> partner-api never pass through here: they are relayed as they are.
 * Ordered before Boot's default handler (-1).
 */
@Component
@Order(-2)
public class EdgeErrorHandler implements ErrorWebExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(EdgeErrorHandler.class);
    /** Matches resilience4j's wait in open state: try again after the breaker half-opens. */
    static final Duration OPEN_CIRCUIT_RETRY = Duration.ofSeconds(10);

    private final Problems problems;

    public EdgeErrorHandler(Problems problems) {
        this.problems = problems;
    }

    @Override
    public Mono<Void> handle(ServerWebExchange exchange, Throwable ex) {
        if (exchange.getResponse().isCommitted()) {
            return Mono.error(ex);                                // mid-stream failure: nothing left to say
        }
        if (has(ex, AuthenticationServiceException.class)) {
            // Must come before the connection check: a JWKS fetch failure is also a ConnectException,
            // but it means "tokens can't be verified", not "the API is down".
            log.warn("Token verification unavailable: {}", ex.toString());
            return problems.write(exchange, EdgeError.AUTHENTICATION_UNAVAILABLE,
                    "Tokens can't be verified right now; retry shortly", Duration.ofSeconds(5));
        }
        if (has(ex, ConnectException.class)) {
            log.warn("Backend unreachable: {}", ex.toString());
            return problems.write(exchange, EdgeError.BAD_GATEWAY, "The API could not be reached; retry shortly", Duration.ofSeconds(1));
        }
        if (has(ex, TimeoutException.class)) {
            return timeout(exchange);
        }
        HttpStatusCode status = statusOf(ex);
        if (status != null) {
            return switch (status.value()) {
                case 404 -> problems.write(exchange, EdgeError.ROUTE_NOT_FOUND, "No such endpoint", null);
                case 413 -> problems.write(exchange, EdgeError.PAYLOAD_TOO_LARGE, "Request body too large", null);
                case 503 -> {
                    log.warn("Circuit open or backend unavailable: {}", ex.toString());
                    yield problems.write(exchange, EdgeError.SERVICE_UNAVAILABLE,
                            "The API is temporarily unavailable; retry after the indicated delay", OPEN_CIRCUIT_RETRY);
                }
                case 504 -> timeout(exchange);
                case 502 -> problems.write(exchange, EdgeError.BAD_GATEWAY, "The API returned an invalid response", Duration.ofSeconds(1));
                default -> unexpected(exchange, ex);
            };
        }
        return unexpected(exchange, ex);
    }

    private Mono<Void> timeout(ServerWebExchange exchange) {
        log.warn("Backend timeout on {} {}", exchange.getRequest().getMethod(), exchange.getRequest().getPath());
        return problems.write(exchange, EdgeError.GATEWAY_TIMEOUT,
                "The API did not answer in time. The request may still complete: check before repeating a write "
                        + "(or repeat it with the same Idempotency-Key)", null);
    }

    private Mono<Void> unexpected(ServerWebExchange exchange, Throwable ex) {
        log.error("Unexpected gateway error on {} {}", exchange.getRequest().getMethod(), exchange.getRequest().getPath(), ex);
        return problems.write(exchange, EdgeError.INTERNAL_ERROR, "Unexpected error", null);
    }

    /**
     * Status of a ResponseStatusException, or of an exception annotated with {@code @ResponseStatus}
     * (Spring Cloud Gateway's open-circuit {@code ServiceUnavailableException} is the latter).
     */
    private static HttpStatusCode statusOf(Throwable ex) {
        if (ex instanceof ResponseStatusException rse) {
            return rse.getStatusCode();
        }
        ResponseStatus annotation = AnnotatedElementUtils.findMergedAnnotation(ex.getClass(), ResponseStatus.class);
        return annotation == null ? null : annotation.code();
    }

    private static boolean has(Throwable ex, Class<? extends Throwable> type) {
        for (Throwable t = ex; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (type.isInstance(t)) {
                return true;
            }
        }
        return false;
    }
}

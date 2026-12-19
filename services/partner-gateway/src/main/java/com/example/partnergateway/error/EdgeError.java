package com.example.partnergateway.error;

import org.springframework.http.HttpStatus;

/**
 * Problems the gateway answers itself. Where the meaning is the same as a partner-api error, the
 * <b>same code</b> is used (a partner can't tell, and needn't care, which layer refused); the
 * 502/503/504 codes exist only at the edge. Documented in partner-api's docs/error-catalogue.md.
 */
public enum EdgeError {

    /** No route matches (includes /internal/** and /actuator/**, which are never exposed). */
    ROUTE_NOT_FOUND("GEN-404-001", HttpStatus.NOT_FOUND, "Not found", "route-not-found"),
    /** Declared body larger than the route allows. */
    PAYLOAD_TOO_LARGE("GEN-413-001", HttpStatus.PAYLOAD_TOO_LARGE, "Payload too large", "payload-too-large"),
    /** Edge flood protection (per IP or per partner); plan quotas are enforced by partner-api. */
    RATE_LIMITED("GEN-429-001", HttpStatus.TOO_MANY_REQUESTS, "Rate limit exceeded", "rate-limited"),
    /** No bearer token. */
    AUTHENTICATION_REQUIRED("SEC-401-001", HttpStatus.UNAUTHORIZED, "Authentication required", "authentication-required"),
    /** Token present but not valid (signature, issuer, audience, expiry). */
    INVALID_TOKEN("SEC-401-002", HttpStatus.UNAUTHORIZED, "Invalid token", "invalid-token"),
    /** The identity provider's keys can't be fetched: we can't verify, so we refuse (fail closed). */
    AUTHENTICATION_UNAVAILABLE("SEC-503-001", HttpStatus.SERVICE_UNAVAILABLE, "Authentication unavailable", "authentication-unavailable"),
    /** The backend could not be reached or answered with something unusable. */
    BAD_GATEWAY("GEN-502-001", HttpStatus.BAD_GATEWAY, "Bad gateway", "bad-gateway"),
    /** Circuit breaker open: the backend is failing, requests are refused without trying. */
    SERVICE_UNAVAILABLE("GEN-503-001", HttpStatus.SERVICE_UNAVAILABLE, "Service unavailable", "service-unavailable"),
    /** The backend did not answer within the route's timeout. */
    GATEWAY_TIMEOUT("GEN-504-001", HttpStatus.GATEWAY_TIMEOUT, "Gateway timeout", "gateway-timeout"),
    /** Anything unexpected inside the gateway. */
    INTERNAL_ERROR("GEN-500-001", HttpStatus.INTERNAL_SERVER_ERROR, "Internal error", "internal-error");

    private final String code;
    private final HttpStatus status;
    private final String title;
    private final String slug;

    EdgeError(String code, HttpStatus status, String title, String slug) {
        this.code = code;
        this.status = status;
        this.title = title;
        this.slug = slug;
    }

    /** @return catalogue code */
    public String code() { return code; }
    /** @return HTTP status */
    public HttpStatus status() { return status; }
    /** @return short title */
    public String title() { return title; }
    /** @return slug of the problem type URI */
    public String slug() { return slug; }
}

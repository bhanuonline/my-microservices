package com.example.partnerapi.error;

import org.springframework.http.HttpStatus;

/**
 * The public error-code catalogue of the Partner API.
 *
 * <p>Every error response carries exactly one of these codes in its {@code errorCode}
 * member. Codes are a <b>contract</b>: once published they are never renamed or reused,
 * because partner integrations branch on them. HTTP status alone is too coarse
 * (a 409 may be a duplicate SKU <i>or</i> a concurrent edit) and the human-readable
 * {@code detail} text may change at any time.
 *
 * <p>Format: {@code <DOMAIN>-<HTTP status>-<sequence>}, e.g. {@code PRD-409-001}.
 * {@code GEN} codes are cross-cutting, {@code SEC} codes come from authentication/authorization,
 * and domain prefixes ({@code PRD}, later {@code ORD} ...) belong to one resource.
 *
 * <p>The {@link #typeSlug()} is appended to the configured problem base URI to form the
 * RFC 9457 {@code type} member, which links to the catalogue entry in the API docs.
 */
public enum ErrorCode {

    // ---- generic / protocol level -------------------------------------------------
    MALFORMED_REQUEST("GEN-400-001", HttpStatus.BAD_REQUEST, "Malformed request body", "malformed-request"),
    UNKNOWN_FIELD("GEN-400-002", HttpStatus.BAD_REQUEST, "Unknown field in request body", "unknown-field"),
    INVALID_PARAMETER("GEN-400-003", HttpStatus.BAD_REQUEST, "Invalid request parameter", "invalid-parameter"),
    READ_ONLY_FIELD("GEN-400-004", HttpStatus.BAD_REQUEST, "Field is read-only", "read-only-field"),
    IDEMPOTENCY_KEY_REQUIRED("GEN-400-005", HttpStatus.BAD_REQUEST, "Idempotency-Key required", "idempotency-key-required"),
    IDEMPOTENCY_KEY_INVALID("GEN-400-006", HttpStatus.BAD_REQUEST, "Invalid Idempotency-Key", "idempotency-key-invalid"),
    INVALID_CURSOR("GEN-400-007", HttpStatus.BAD_REQUEST, "Invalid cursor", "invalid-cursor"),
    ROUTE_NOT_FOUND("GEN-404-001", HttpStatus.NOT_FOUND, "Resource path not found", "route-not-found"),
    METHOD_NOT_ALLOWED("GEN-405-001", HttpStatus.METHOD_NOT_ALLOWED, "Method not allowed", "method-not-allowed"),
    NOT_ACCEPTABLE("GEN-406-001", HttpStatus.NOT_ACCEPTABLE, "Not acceptable", "not-acceptable"),
    CONCURRENT_MODIFICATION("GEN-409-001", HttpStatus.CONFLICT, "Concurrent modification", "concurrent-modification"),
    DATA_CONFLICT("GEN-409-002", HttpStatus.CONFLICT, "Conflicts with existing data", "data-conflict"),
    IDEMPOTENCY_IN_PROGRESS("GEN-409-003", HttpStatus.CONFLICT, "Request with this key in progress", "idempotency-in-progress"),
    ENDPOINT_RETIRED("GEN-410-001", HttpStatus.GONE, "Endpoint retired", "endpoint-retired"),
    PAYLOAD_TOO_LARGE("GEN-413-001", HttpStatus.PAYLOAD_TOO_LARGE, "Payload too large", "payload-too-large"),
    PRECONDITION_FAILED("GEN-412-001", HttpStatus.PRECONDITION_FAILED, "Precondition failed", "precondition-failed"),
    UNSUPPORTED_MEDIA_TYPE("GEN-415-001", HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Unsupported media type", "unsupported-media-type"),
    VALIDATION_FAILED("GEN-422-001", HttpStatus.UNPROCESSABLE_ENTITY, "Validation failed", "validation-failed"),
    IDEMPOTENCY_KEY_REUSED("GEN-422-002", HttpStatus.UNPROCESSABLE_ENTITY, "Idempotency-Key reused with different request", "idempotency-key-reused"),
    RATE_LIMITED("GEN-429-001", HttpStatus.TOO_MANY_REQUESTS, "Rate limit exceeded", "rate-limited"),
    PRECONDITION_REQUIRED("GEN-428-001", HttpStatus.PRECONDITION_REQUIRED, "Precondition required", "precondition-required"),
    INTERNAL_ERROR("GEN-500-001", HttpStatus.INTERNAL_SERVER_ERROR, "Internal server error", "internal-error"),

    // ---- security (written by filters, before any controller runs) ----------------
    AUTHENTICATION_REQUIRED("SEC-401-001", HttpStatus.UNAUTHORIZED, "Authentication required", "authentication-required"),
    INVALID_TOKEN("SEC-401-002", HttpStatus.UNAUTHORIZED, "Invalid access token", "invalid-token"),
    INVALID_CREDENTIALS("SEC-401-003", HttpStatus.UNAUTHORIZED, "Invalid credentials", "invalid-credentials"),
    INSUFFICIENT_SCOPE("SEC-403-001", HttpStatus.FORBIDDEN, "Insufficient scope", "insufficient-scope"),
    ACCESS_DENIED("SEC-403-002", HttpStatus.FORBIDDEN, "Access denied", "access-denied"),
    AUTHENTICATION_UNAVAILABLE("SEC-503-001", HttpStatus.SERVICE_UNAVAILABLE, "Authentication temporarily unavailable", "authentication-unavailable"),

    // ---- products ----------------------------------------------------------------
    PRODUCT_NOT_FOUND("PRD-404-001", HttpStatus.NOT_FOUND, "Product not found", "product-not-found"),
    DUPLICATE_SKU("PRD-409-001", HttpStatus.CONFLICT, "Duplicate SKU", "duplicate-sku"),
    INVALID_STATUS_TRANSITION("PRD-422-001", HttpStatus.UNPROCESSABLE_ENTITY, "Invalid status transition", "invalid-status-transition"),
    ACTIVE_REQUIRES_STOCK("PRD-422-002", HttpStatus.UNPROCESSABLE_ENTITY, "Active product requires stock", "active-requires-stock"),

    // ---- orders ------------------------------------------------------------------
    ORDER_NOT_FOUND("ORD-404-001", HttpStatus.NOT_FOUND, "Order not found", "order-not-found"),
    INVALID_ORDER_STATE("ORD-409-001", HttpStatus.CONFLICT, "Action not allowed in current order state", "invalid-order-state"),
    INSUFFICIENT_STOCK("ORD-422-001", HttpStatus.UNPROCESSABLE_ENTITY, "Insufficient stock", "insufficient-stock"),
    PRODUCT_NOT_ORDERABLE("ORD-422-002", HttpStatus.UNPROCESSABLE_ENTITY, "Product not orderable", "product-not-orderable"),
    UNKNOWN_PRODUCT("ORD-422-003", HttpStatus.UNPROCESSABLE_ENTITY, "Unknown product", "unknown-product"),
    MIXED_CURRENCY("ORD-422-004", HttpStatus.UNPROCESSABLE_ENTITY, "Order lines use different currencies", "mixed-currency"),
    DUPLICATE_ORDER_LINE("ORD-422-005", HttpStatus.UNPROCESSABLE_ENTITY, "Product appears on more than one line", "duplicate-order-line"),

    // ---- JOB: asynchronous jobs (reports, imports)
    JOB_NOT_FOUND("JOB-404-001", HttpStatus.NOT_FOUND, "Job not found", "job-not-found"),
    JOB_RESULT_NOT_READY("JOB-409-001", HttpStatus.CONFLICT, "Job result not available", "job-result-not-ready"),
    JOB_RESULT_EXPIRED("JOB-410-001", HttpStatus.GONE, "Job result expired", "job-result-expired"),
    TOO_MANY_ACTIVE_JOBS("JOB-429-001", HttpStatus.TOO_MANY_REQUESTS, "Too many active jobs", "too-many-active-jobs"),
    JOB_INTERRUPTED("JOB-500-001", HttpStatus.INTERNAL_SERVER_ERROR, "Job interrupted", "job-interrupted"),
    INVALID_EXPORT_WINDOW("JOB-422-001", HttpStatus.UNPROCESSABLE_ENTITY, "Invalid export time window", "invalid-export-window"),

    // ---- IMP: file imports
    INVALID_CSV_HEADER("IMP-422-001", HttpStatus.UNPROCESSABLE_ENTITY, "Invalid CSV header", "invalid-csv-header"),
    INVALID_FILE("IMP-422-002", HttpStatus.UNPROCESSABLE_ENTITY, "Invalid file", "invalid-file"),
    TOO_MANY_ROWS("IMP-422-003", HttpStatus.UNPROCESSABLE_ENTITY, "Too many rows", "too-many-rows"),

    // ---- WHK: webhooks
    WEBHOOK_NOT_FOUND("WHK-404-001", HttpStatus.NOT_FOUND, "Webhook not found", "webhook-not-found"),
    DELIVERY_NOT_FOUND("WHK-404-002", HttpStatus.NOT_FOUND, "Webhook delivery not found", "delivery-not-found"),
    WEBHOOK_DISABLED("WHK-409-001", HttpStatus.CONFLICT, "Webhook is disabled", "webhook-disabled"),
    DELIVERY_IN_PROGRESS("WHK-409-002", HttpStatus.CONFLICT, "Delivery in progress", "delivery-in-progress"),
    INVALID_WEBHOOK_URL("WHK-422-001", HttpStatus.UNPROCESSABLE_ENTITY, "Invalid webhook URL", "invalid-webhook-url"),
    TOO_MANY_WEBHOOKS("WHK-422-002", HttpStatus.UNPROCESSABLE_ENTITY, "Too many webhooks", "too-many-webhooks");

    private final String code;
    private final HttpStatus status;
    private final String title;
    private final String typeSlug;

    ErrorCode(String code, HttpStatus status, String title, String typeSlug) {
        this.code = code;
        this.status = status;
        this.title = title;
        this.typeSlug = typeSlug;
    }

    /** @return the stable machine-readable code, e.g. {@code PRD-404-001} */
    public String code() {
        return code;
    }

    /** @return the HTTP status this error is always returned with */
    public HttpStatus status() {
        return status;
    }

    /** @return short, human-readable summary; constant for a given code (RFC 9457 {@code title}) */
    public String title() {
        return title;
    }

    /** @return the path segment appended to the problem base URI to form the {@code type} */
    public String typeSlug() {
        return typeSlug;
    }
}

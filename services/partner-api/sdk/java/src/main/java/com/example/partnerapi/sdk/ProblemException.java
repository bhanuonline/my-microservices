package com.example.partnerapi.sdk;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.http.HttpHeaders;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * An RFC 9457 problem returned by the API. Branch on {@link #errorCode()} (stable, catalogued),
 * never on {@link #detail()} text.
 * <pre>{@code
 * try {
 *     sdk.products().update(id, etag, patch);
 * } catch (ProblemException e) {
 *     if (e.is("GEN-412-001")) { ...reload and retry... }
 * }
 * }</pre>
 */
public class ProblemException extends PartnerApiException {

    /**
     * One invalid field.
     *
     * @param field   JSON path ({@code price.amountMinor})
     * @param message what is wrong
     */
    public record FieldError(String field, String message) {
    }

    private static final ObjectMapper JSON = new ObjectMapper();

    private final int status;
    private final String errorCode;
    private final String title;
    private final String detail;
    private final String traceId;
    private final List<FieldError> errors;
    private final Duration retryAfter;

    ProblemException(int status, String errorCode, String title, String detail, String traceId,
                     List<FieldError> errors, Duration retryAfter) {
        super("%d %s: %s%s".formatted(status, errorCode == null ? "" : errorCode, detail == null ? title : detail,
                traceId == null ? "" : " (traceId " + traceId + ")"));
        this.status = status;
        this.errorCode = errorCode;
        this.title = title;
        this.detail = detail;
        this.traceId = traceId;
        this.errors = List.copyOf(errors);
        this.retryAfter = retryAfter;
    }

    /**
     * Converts a generated client's exception, for code that calls the generated APIs directly.
     *
     * @param status  HTTP status
     * @param headers response headers (may be null)
     * @param body    response body (may be null or not a problem)
     * @return the problem
     */
    public static ProblemException of(int status, HttpHeaders headers, String body) {
        String code = null;
        String title = null;
        String detail = body;
        String traceId = null;
        List<FieldError> errors = new ArrayList<>();
        if (body != null && !body.isBlank()) {
            try {
                JsonNode p = JSON.readTree(body);
                code = text(p, "errorCode");
                title = text(p, "title");
                detail = text(p, "detail");
                traceId = text(p, "traceId");
                for (JsonNode e : p.path("errors")) {
                    errors.add(new FieldError(text(e, "field"), text(e, "message")));
                }
            } catch (Exception notJson) {
                // keep the raw body as detail
            }
        }
        Duration retryAfter = headers == null ? null
                : headers.firstValue("Retry-After").flatMap(SdkHttpClient::parseRetryAfter).orElse(null);
        return new ProblemException(status, code, title, detail, traceId, errors, retryAfter);
    }

    private static String text(JsonNode n, String field) {
        JsonNode v = n.get(field);
        return v == null || v.isNull() ? null : v.asText();
    }

    /** @return HTTP status */
    public int status() { return status; }
    /** @return catalogued error code, e.g. {@code PRD-404-001} */
    public String errorCode() { return errorCode; }
    /** @return short summary */
    public String title() { return title; }
    /** @return explanation of this occurrence (for humans, not for branching) */
    public String detail() { return detail; }
    /** @return id to quote to support (same as the request's {@code X-Request-Id}) */
    public String traceId() { return traceId; }
    /** @return field-level errors (400/422), possibly empty */
    public List<FieldError> errors() { return errors; }
    /** @return the server's {@code Retry-After}, if it sent one (429, 503) */
    public Optional<Duration> retryAfter() { return Optional.ofNullable(retryAfter); }

    /**
     * @param code error code
     * @return whether this problem has that code
     */
    public boolean is(String code) {
        return code.equals(errorCode);
    }
}

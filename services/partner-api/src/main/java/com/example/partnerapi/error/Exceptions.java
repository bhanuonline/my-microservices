package com.example.partnerapi.error;

import java.util.List;

/**
 * The concrete {@link ApiException} types, grouped by the HTTP semantics they map to.
 *
 * <p>Kept as nested classes of one holder so the whole hierarchy is visible at a glance;
 * import them individually, e.g. {@code import ...error.Exceptions.ResourceNotFoundException}.
 */
public final class Exceptions {

    private Exceptions() {
    }

    /** 404 – the addressed resource does not exist (or is soft-deleted, or not visible to the caller). */
    public static class ResourceNotFoundException extends ApiException {
        /**
         * @param code       domain-specific not-found code, e.g. {@link ErrorCode#PRODUCT_NOT_FOUND}
         * @param resource   resource type as clients know it, e.g. {@code Product}
         * @param identifier the identifier the client supplied
         */
        public ResourceNotFoundException(ErrorCode code, String resource, Object identifier) {
            super(code, "%s '%s' does not exist".formatted(resource, identifier));
        }
    }

    /** 409 – the request conflicts with the current state of the server (duplicates, races). */
    public static class ConflictException extends ApiException {
        /**
         * @param code   conflict code from the catalogue
         * @param detail client-facing explanation
         */
        public ConflictException(ErrorCode code, String detail) {
            super(code, detail);
        }
    }

    /**
     * 422 – the request is well-formed and valid field-by-field, but breaks a business rule
     * (for example an illegal state transition).
     */
    public static class BusinessRuleViolationException extends ApiException {
        /**
         * @param code   rule-specific code from the catalogue
         * @param detail client-facing explanation of the rule that was broken
         */
        public BusinessRuleViolationException(ErrorCode code, String detail) {
            super(code, detail);
        }
    }

    /**
     * 422 – field-level validation failed outside the normal {@code @Valid} path,
     * e.g. after applying a JSON Merge Patch to the current state.
     */
    public static class RequestValidationException extends ApiException {
        /** @param violations the failing fields */
        public RequestValidationException(List<FieldViolation> violations) {
            super(ErrorCode.VALIDATION_FAILED,
                    "%d field(s) failed validation".formatted(violations.size()), violations);
        }
    }

    /**
     * 422 – a business rule failed for specific input fields (e.g. one order line exceeds stock).
     * Carries the per-field details in {@code errors}.
     */
    public static class FieldRuleViolationException extends ApiException {
        /**
         * @param code       rule-specific code from the catalogue
         * @param detail     client-facing summary
         * @param violations the offending fields, e.g. {@code items[1].quantity}
         */
        public FieldRuleViolationException(ErrorCode code, String detail, List<FieldViolation> violations) {
            super(code, detail, violations);
        }
    }

    /**
     * Implemented by exceptions whose response carries a {@code Retry-After} header.
     */
    public interface RetryAfter {
        /** @return seconds the client should wait before retrying */
        int getRetryAfterSeconds();
    }

    /**
     * A per-partner quota is exhausted (429). Transient: retry after {@code Retry-After}.
     */
    public static class QuotaExceededException extends ApiException implements RetryAfter {
        private final int retryAfterSeconds;

        /**
         * @param code              catalogue entry (a 429)
         * @param detail            which quota, and the limit
         * @param retryAfterSeconds value for the {@code Retry-After} header
         */
        public QuotaExceededException(ErrorCode code, String detail, int retryAfterSeconds) {
            super(code, detail);
            this.retryAfterSeconds = retryAfterSeconds;
        }

        @Override
        public int getRetryAfterSeconds() {
            return retryAfterSeconds;
        }
    }

    /**
     * The request is valid but what it asks for is not available in the current state:
     * a job result that is not ready (409) or has expired (410).
     */
    public static class StateException extends ApiException {
        /**
         * @param code   catalogue entry
         * @param detail explanation
         */
        public StateException(ErrorCode code, String detail) {
            super(code, detail);
        }
    }

    /**
     * 409 with {@code Retry-After}: the conflict is transient and the same request can simply be
     * retried later (e.g. a concurrent request with the same Idempotency-Key is still running).
     */
    public static class RetryableConflictException extends ConflictException implements RetryAfter {
        private final int retryAfterSeconds;

        /**
         * @param code              conflict code
         * @param detail            client-facing explanation
         * @param retryAfterSeconds value for the {@code Retry-After} header
         */
        public RetryableConflictException(ErrorCode code, String detail, int retryAfterSeconds) {
            super(code, detail);
            this.retryAfterSeconds = retryAfterSeconds;
        }

        @Override
        public int getRetryAfterSeconds() {
            return retryAfterSeconds;
        }
    }

    /** 400 – a syntactically bad request: bad parameter, unknown/read-only field, wrong body shape. */
    public static class BadRequestException extends ApiException {
        /**
         * @param code   one of the {@code GEN-400-*} codes
         * @param detail client-facing explanation
         */
        public BadRequestException(ErrorCode code, String detail) {
            super(code, detail);
        }

        /**
         * @param code      one of the {@code GEN-400-*} codes
         * @param field     offending parameter / field
         * @param message   what is wrong with it
         */
        public BadRequestException(ErrorCode code, String field, String message) {
            super(code, "'%s' %s".formatted(field, message), List.of(new FieldViolation(field, message)));
        }
    }

    /** 413 – the request body is larger than the configured limit. */
    public static class PayloadTooLargeException extends ApiException {
        /** @param detail client-facing explanation, including the limit */
        public PayloadTooLargeException(String detail) {
            super(ErrorCode.PAYLOAD_TOO_LARGE, detail);
        }
    }

    /** 428 – a conditional header ({@code If-Match}) is mandatory for this operation but was not sent. */
    public static class PreconditionRequiredException extends ApiException {
        /** @param header the missing header name */
        public PreconditionRequiredException(String header) {
            super(ErrorCode.PRECONDITION_REQUIRED,
                    "This operation requires the %s header; GET the resource first and send its ETag".formatted(header));
        }
    }

    /** 412 – the client's {@code If-Match} ETag no longer matches: someone else changed the resource. */
    public static class PreconditionFailedException extends ApiException {
        /** @param currentEtag the resource's current ETag, so the client can re-fetch and retry */
        public PreconditionFailedException(String currentEtag) {
            super(ErrorCode.PRECONDITION_FAILED,
                    "The resource was modified since you read it (current ETag %s); re-fetch and retry".formatted(currentEtag));
        }
    }
}

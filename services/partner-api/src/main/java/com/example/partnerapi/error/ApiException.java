package com.example.partnerapi.error;

import java.util.List;
import java.util.Objects;

/**
 * Base type for every <i>expected</i> failure the API reports to a client.
 *
 * <p>Throw a subclass from any layer (service, web helper, validator); the
 * {@link GlobalExceptionHandler} turns it into an RFC 9457 problem response using the
 * carried {@link ErrorCode}. Anything that is <b>not</b> an {@code ApiException} (or a
 * known framework exception) is treated as a bug and returned as a generic 500 with no
 * internal details.
 *
 * <p>The {@linkplain #getMessage() message} becomes the problem's {@code detail}, so it is
 * client-facing: describe the problem in API terms (field names, ids the client sent),
 * never in terms of tables, classes or SQL.
 */
public abstract class ApiException extends RuntimeException {

    private final ErrorCode errorCode;
    private final transient List<FieldViolation> violations;

    /**
     * @param errorCode catalogue entry that determines status, title and type
     * @param detail    client-facing explanation of this occurrence
     */
    protected ApiException(ErrorCode errorCode, String detail) {
        this(errorCode, detail, List.of());
    }

    /**
     * @param errorCode  catalogue entry that determines status, title and type
     * @param detail     client-facing explanation of this occurrence
     * @param violations per-field problems, rendered as the {@code errors} array
     */
    protected ApiException(ErrorCode errorCode, String detail, List<FieldViolation> violations) {
        super(detail);
        this.errorCode = Objects.requireNonNull(errorCode, "errorCode");
        this.violations = List.copyOf(violations);
    }

    /** @return the catalogue entry describing this failure */
    public ErrorCode getErrorCode() {
        return errorCode;
    }

    /** @return field-level violations; empty when the error is not about specific fields */
    public List<FieldViolation> getViolations() {
        return violations;
    }
}

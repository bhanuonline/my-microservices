package com.example.partnerapi.observability;

/**
 * Request attributes that carry facts learned while handling a request to the point where the
 * HTTP metric is recorded (after the response is written, when the security context and the
 * problem body are already gone).
 */
public final class ObservabilityAttributes {

    /** The authenticated partner ({@code client_id}); set by {@code RateLimitFilter}. */
    public static final String PARTNER = ObservabilityAttributes.class.getName() + ".partner";
    /** The {@code errorCode} of the problem response, if any; set by {@code ProblemDetails}. */
    public static final String ERROR_CODE = ObservabilityAttributes.class.getName() + ".errorCode";

    private ObservabilityAttributes() {
    }
}

package com.example.partnerapi.observability;

import io.micrometer.common.KeyValue;
import io.micrometer.common.KeyValues;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.server.observation.DefaultServerRequestObservationConvention;
import org.springframework.http.server.observation.ServerRequestObservationContext;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerMapping;

/**
 * Adds four tags to {@code http.server.requests} (and to each request's span):
 * <ul>
 *   <li>{@code operation}: the OpenAPI {@code operationId} ({@code getProduct}). It is the same
 *       name as in the contract, the SDKs and the docs, and is more stable than the URI template.</li>
 *   <li>{@code partner}: the calling {@code client_id}, so "partner X says it's slow" is one
 *       query. Can be turned off ({@code partner-api.observability.partner-tag=false}) if the
 *       number of partners ever makes the series count a problem.</li>
 *   <li>{@code apiVersion}: {@code v1}, {@code v2}… operationIds repeat across versions
 *       ({@code getProduct} exists in both), and migration progress is a per-version query.</li>
 *   <li>{@code errorCode}: the problem code ({@code ORD-422-001}), so error dashboards show
 *       <i>which</i> error, not just "4xx".</li>
 * </ul>
 * All are bounded sets (operations, partners, catalogue codes), so they are safe as
 * low-cardinality tags. Ids, SKUs and paths with ids never become tags.
 */
public class PartnerRequestObservationConvention extends DefaultServerRequestObservationConvention {

    static final String NONE = "none";

    private final boolean partnerTag;

    /** @param partnerTag whether to tag by partner */
    public PartnerRequestObservationConvention(boolean partnerTag) {
        this.partnerTag = partnerTag;
    }

    @Override
    public KeyValues getLowCardinalityKeyValues(ServerRequestObservationContext context) {
        HttpServletRequest request = context.getCarrier();
        KeyValues values = super.getLowCardinalityKeyValues(context)
                .and(KeyValue.of("operation", operation(request)))
                .and(KeyValue.of("apiVersion", apiVersion(request)))
                .and(KeyValue.of("errorCode", attribute(request, ObservabilityAttributes.ERROR_CODE)));
        return partnerTag ? values.and(KeyValue.of("partner", attribute(request, ObservabilityAttributes.PARTNER))) : values;
    }

    private static String operation(HttpServletRequest request) {
        if (request != null && request.getAttribute(HandlerMapping.BEST_MATCHING_HANDLER_ATTRIBUTE) instanceof HandlerMethod hm) {
            Operation op = hm.getMethodAnnotation(Operation.class);
            if (op != null && !op.operationId().isBlank()) {
                return op.operationId();
            }
        }
        return NONE;
    }

    /** {@code v1}, {@code v2}, {@code internal}, or {@code none} (actuator, docs). */
    private static String apiVersion(HttpServletRequest request) {
        if (request == null) {
            return NONE;
        }
        String path = request.getRequestURI().substring(request.getContextPath().length());
        java.util.regex.Matcher m = VERSION.matcher(path);
        return m.lookingAt() ? m.group(1) : path.startsWith("/internal/") ? "internal" : NONE;
    }

    private static final java.util.regex.Pattern VERSION = java.util.regex.Pattern.compile("/(v[0-9]+)(?:/|$)");

    private static String attribute(HttpServletRequest request, String name) {
        Object v = request == null ? null : request.getAttribute(name);
        return v == null ? NONE : v.toString();
    }
}

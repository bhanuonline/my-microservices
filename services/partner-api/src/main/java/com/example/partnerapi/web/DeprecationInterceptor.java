package com.example.partnerapi.web;

import com.example.partnerapi.config.DeprecationSettings;
import com.example.partnerapi.error.ErrorCode;
import com.example.partnerapi.error.ProblemDetails;
import com.example.partnerapi.observability.ObservabilityAttributes;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.http.HttpHeaders;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

/**
 * Enforces the deprecation lifecycle of {@link ApiDeprecated} handlers:
 * <ol>
 *   <li><b>Deprecated</b> (from {@code since}): the response carries {@code Deprecation},
 *       {@code Sunset} and {@code Link} headers, and the call is counted per partner and
 *       operation ({@code partner_api_deprecated_requests_total}), so we know who still has
 *       to migrate.</li>
 *   <li><b>Brownout</b> (configured windows before the sunset): {@code 410 GEN-410-001} for
 *       the window, then normal service again.</li>
 *   <li><b>Retired</b> (from {@code sunset}): {@code 410 GEN-410-001}, permanently. The code
 *       can be removed in a later release; until then the handler never runs.</li>
 * </ol>
 * Runs after authentication, so anonymous callers learn nothing about retired endpoints.
 * Headers are set before the handler runs, so error responses carry them too.
 */
public class DeprecationInterceptor implements HandlerInterceptor {

    private final Clock clock;
    private final DeprecationSettings settings;
    private final ProblemDetails problems;
    private final MeterRegistry registry;

    /**
     * @param clock    time source (tests move it)
     * @param settings brownout windows
     * @param problems writes the 410 problem
     * @param registry usage counter
     */
    public DeprecationInterceptor(Clock clock, DeprecationSettings settings, ProblemDetails problems, MeterRegistry registry) {
        this.clock = clock;
        this.settings = settings;
        this.problems = problems;
        this.registry = registry;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws IOException {
        if (!(handler instanceof HandlerMethod hm)) {
            return true;
        }
        ApiDeprecated d = find(hm);
        if (d == null) {
            return true;
        }
        Instant sunset = LocalDate.parse(d.sunset()).atStartOfDay(ZoneOffset.UTC).toInstant();
        response.setHeader("Deprecation", "@" + LocalDate.parse(d.since()).atStartOfDay(ZoneOffset.UTC).toEpochSecond());
        response.setHeader("Sunset", DateTimeFormatter.RFC_1123_DATE_TIME.format(sunset.atZone(ZoneOffset.UTC)));
        response.addHeader(HttpHeaders.LINK, "<" + d.link() + ">; rel=\"deprecation\"; type=\"text/html\"");

        Instant now = clock.instant();
        String outcome;
        String detail = null;
        if (!now.isBefore(sunset)) {
            outcome = "retired";
            detail = "This endpoint was retired on %s. See %s for its replacement.".formatted(d.sunset(), d.link());
        } else {
            DeprecationSettings.Window brownout = settings.brownouts().stream().filter(w -> w.contains(now)).findFirst().orElse(null);
            if (brownout != null) {
                outcome = "brownout";
                detail = "Planned brownout until %s: this endpoint will be retired on %s. See %s."
                        .formatted(brownout.end(), d.sunset(), d.link());
            } else {
                outcome = "served";
            }
        }
        count(hm, request, outcome);
        if (detail == null) {
            return true;
        }
        problems.write(ErrorCode.ENDPOINT_RETIRED, detail, request, response);
        return false;
    }

    private void count(HandlerMethod hm, HttpServletRequest request, String outcome) {
        Operation op = hm.getMethodAnnotation(Operation.class);
        Object partner = request.getAttribute(ObservabilityAttributes.PARTNER);
        Counter.builder("partner_api.deprecated.requests")
                .description("Calls to deprecated endpoints: who still has to migrate")
                .tag("operation", op == null ? "none" : op.operationId())
                .tag("partner", partner == null ? "none" : partner.toString())
                .tag("outcome", outcome)
                .register(registry).increment();
    }

    /**
     * @param hm handler
     * @return the annotation on the method, else on its class, else null
     */
    public static ApiDeprecated find(HandlerMethod hm) {
        ApiDeprecated d = AnnotatedElementUtils.findMergedAnnotation(hm.getMethod(), ApiDeprecated.class);
        return d != null ? d : AnnotatedElementUtils.findMergedAnnotation(hm.getBeanType(), ApiDeprecated.class);
    }
}

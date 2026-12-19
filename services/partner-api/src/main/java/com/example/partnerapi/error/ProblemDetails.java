package com.example.partnerapi.error;

import com.example.partnerapi.config.PartnerApiProperties;
import com.example.partnerapi.web.RequestIdFilter;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.time.Instant;
import java.util.List;

/**
 * Builds (and, outside Spring MVC, writes) the API's RFC 9457 problem bodies.
 *
 * <p>Two callers need identical bodies:
 * <ul>
 *   <li>{@link GlobalExceptionHandler}, for errors raised inside controllers;</li>
 *   <li>the security entry points / access-denied handlers, for 401/403 raised by servlet
 *       <i>filters</i> before any controller runs, where {@code @RestControllerAdvice} cannot help.</li>
 * </ul>
 * Centralising construction here guarantees a client sees the same shape for a 401 as for a 422.
 */
@Component
public class ProblemDetails {

    private final String problemBaseUri;
    private final ObjectMapper objectMapper;

    /**
     * @param properties   supplies the problem {@code type} base URI
     * @param objectMapper Spring's mapper (knows how to serialise {@link ProblemDetail})
     */
    public ProblemDetails(PartnerApiProperties properties, ObjectMapper objectMapper) {
        this.problemBaseUri = properties.problemBaseUri();
        this.objectMapper = objectMapper;
    }

    /**
     * @param code    catalogue entry
     * @param status  HTTP status (normally {@code code.status()})
     * @param detail  client-facing explanation of this occurrence
     * @param errors  per-field problems; may be empty
     * @param request current request, for {@code instance}; may be {@code null}
     * @return a fully populated problem
     */
    public ProblemDetail create(ErrorCode code, HttpStatusCode status, String detail,
                                List<FieldViolation> errors, HttpServletRequest request) {
        ProblemDetail p = ProblemDetail.forStatusAndDetail(status, detail);
        p.setType(URI.create(problemBaseUri + code.typeSlug()));
        p.setTitle(code.title());
        if (request != null) {
            // Path only: query strings may hold values we don't want reflected back.
            p.setInstance(URI.create(request.getRequestURI()));
        }
        p.setProperty("errorCode", code.code());
        if (request != null) {
            request.setAttribute(com.example.partnerapi.observability.ObservabilityAttributes.ERROR_CODE, code.code());
        }
        p.setProperty("traceId", MDC.get(RequestIdFilter.MDC_KEY));
        p.setProperty("timestamp", Instant.now());
        if (errors != null && !errors.isEmpty()) {
            p.setProperty("errors", errors);
        }
        return p;
    }

    /**
     * Writes a problem straight to the servlet response. For use in filters only; inside MVC,
     * return a {@code ResponseEntity} instead.
     *
     * @param code     catalogue entry (its status is used)
     * @param detail   client-facing explanation
     * @param request  current request
     * @param response response to write to; must not be committed
     * @throws IOException if the body cannot be written
     */
    public void write(ErrorCode code, String detail, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        ProblemDetail problem = create(code, code.status(), detail, List.of(), request);
        response.setStatus(code.status().value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        objectMapper.writeValue(response.getOutputStream(), problem);
    }
}

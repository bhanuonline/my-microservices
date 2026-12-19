package com.example.partnerapi.error;

import com.fasterxml.jackson.core.JsonParseException;
import com.fasterxml.jackson.databind.exc.MismatchedInputException;
import com.fasterxml.jackson.databind.exc.UnrecognizedPropertyException;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Single place where every exception becomes an HTTP response.
 *
 * <p>All errors are rendered as <a href="https://www.rfc-editor.org/rfc/rfc9457">RFC 9457</a>
 * {@code application/problem+json} with these members:
 * <pre>{@code
 * {
 *   "type":      "https://api.example.com/problems/validation-failed",  // stable, documented
 *   "title":     "Validation failed",                                   // constant per type
 *   "status":    422,
 *   "detail":    "2 field(s) failed validation",                        // this occurrence
 *   "instance":  "/v1/products",                                        // path only, no query
 *   "errorCode": "GEN-422-001",                                         // see ErrorCode
 *   "traceId":   "8f1c...",                                             // correlate with logs
 *   "timestamp": "2026-12-16T10:15:30Z",
 *   "errors":    [{"field": "price.amount", "message": "must be ..."}]   // only when relevant
 * }
 * }</pre>
 *
 * <p>Three kinds of exception are handled:
 * <ol>
 *   <li><b>Spring MVC exceptions</b> (bad JSON, wrong method, unknown path ...) via the
 *       {@link ResponseEntityExceptionHandler} base class, re-mapped in
 *       {@link #handleExceptionInternal} so they carry our codes instead of Spring's defaults.</li>
 *   <li><b>{@link ApiException}s</b> raised deliberately by our own code.</li>
 *   <li><b>Everything else</b> is a bug: logged with its stack trace and returned as an opaque
 *       500. Exception messages, class names and SQL never reach the client.</li>
 * </ol>
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    private final ProblemDetails problems;

    /** @param problems shared problem-body factory (also used by the security filters) */
    public GlobalExceptionHandler(ProblemDetails problems) {
        this.problems = problems;
    }

    // ------------------------------------------------------------------ security

    /**
     * {@code @PreAuthorize} failures are thrown <i>inside</i> the MVC dispatch, where the
     * catch-all below would turn them into a 500. Re-throwing the same exception hands it
     * back to Spring Security's {@code ExceptionTranslationFilter}, which invokes the
     * filter chain's own entry point / access-denied handler. Bearer and Basic chains
     * therefore each keep their own {@code WWW-Authenticate} semantics.
     *
     * @param ex the security exception
     */
    @ExceptionHandler({AccessDeniedException.class, AuthenticationException.class})
    public void rethrowSecurityException(RuntimeException ex) {
        throw ex;
    }

    // ------------------------------------------------------------------ our own errors

    /**
     * Renders a deliberate, expected failure.
     *
     * @param ex      the failure
     * @param request current request
     * @return problem response with the exception's error code and status
     */
    @ExceptionHandler(ApiException.class)
    public ResponseEntity<Object> handleApiException(ApiException ex, NativeWebRequest request) {
        log.debug("API error {}: {}", ex.getErrorCode().code(), ex.getMessage());
        ResponseEntity<Object> response = respond(ex.getErrorCode(), ex.getMessage(), ex.getViolations(), request);
        if (ex instanceof Exceptions.RetryAfter retryable) {
            return ResponseEntity.status(response.getStatusCode())
                    .headers(response.getHeaders())
                    .header(HttpHeaders.RETRY_AFTER, String.valueOf(retryable.getRetryAfterSeconds()))
                    .body(response.getBody());
        }
        return response;
    }

    /**
     * Could not obtain a row lock in time (heavy contention on the same products). Transient:
     * the client retries the same request, safely, thanks to its Idempotency-Key.
     *
     * @param ex      lock acquisition failure
     * @param request current request
     * @return 409 problem with {@code Retry-After: 1}
     */
    @ExceptionHandler(PessimisticLockingFailureException.class)
    public ResponseEntity<Object> handleLockTimeout(PessimisticLockingFailureException ex, NativeWebRequest request) {
        log.warn("Lock contention: {}", ex.getMessage());
        ResponseEntity<Object> response = respond(ErrorCode.CONCURRENT_MODIFICATION,
                "The resource is busy; retry shortly with the same Idempotency-Key", List.of(), request);
        return ResponseEntity.status(response.getStatusCode()).headers(response.getHeaders())
                .header(HttpHeaders.RETRY_AFTER, "1").body(response.getBody());
    }

    /**
     * Two writers raced: the row's {@code @Version} changed between our read and our write.
     * The client should re-fetch and retry, exactly as for a 412.
     *
     * @param ex      optimistic-lock failure from JPA
     * @param request current request
     * @return 412 problem for a conditional ({@code If-Match}) request, else 409
     */
    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ResponseEntity<Object> handleOptimisticLock(OptimisticLockingFailureException ex, NativeWebRequest request) {
        log.info("Optimistic lock conflict: {}", ex.getMessage());
        if (request.getHeader(HttpHeaders.IF_MATCH) != null) {
            // A conditional write that passed the If-Match check, then lost the race at commit:
            // its precondition no longer holds. Answer exactly as if the check had failed
            // (RFC 9110 §13.1.1 treats check-and-write as one step), so clients see one outcome
            // (412: re-read, re-apply) whatever the timing. Found by the k6 `races` scenario.
            return respond(ErrorCode.PRECONDITION_FAILED,
                    "The resource was modified by another request; re-fetch it and retry with the new ETag", List.of(), request);
        }
        return respond(ErrorCode.CONCURRENT_MODIFICATION,
                "The resource was modified by another request; re-fetch and retry", List.of(), request);
    }

    /**
     * A database constraint fired that our own pre-checks did not catch (typically a race
     * between two creates). The SQL error is logged, never returned.
     *
     * @param ex      constraint violation from the database
     * @param request current request
     * @return 409 problem
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<Object> handleDataIntegrity(DataIntegrityViolationException ex, NativeWebRequest request) {
        log.warn("Data integrity violation: {}", ex.getMostSpecificCause().getMessage());
        return respond(ErrorCode.DATA_CONFLICT,
                "The request conflicts with existing data", List.of(), request);
    }

    /**
     * Last resort for anything unanticipated.
     *
     * @param ex      the unexpected exception
     * @param request current request
     * @return opaque 500 problem; the {@code traceId} lets support find the stack trace
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<Object> handleUnexpected(Exception ex, NativeWebRequest request) {
        log.error("Unhandled exception", ex);
        return respond(ErrorCode.INTERNAL_ERROR,
                "An unexpected error occurred; quote the traceId when contacting support", List.of(), request);
    }

    // ------------------------------------------------------------------ Spring MVC errors

    /**
     * Every MVC exception handled by the base class ends up here. We discard Spring's default
     * body and build ours from {@code classify(..)}.
     */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex, Object body, HttpHeaders headers,
                                                             HttpStatusCode statusCode, WebRequest request) {
        Classified c = classify(ex, statusCode);
        // The catalogue decides the status (e.g. an invalid @RequestBody is 422, not Spring's 400).
        HttpStatusCode status = c.code().status();
        if (status.is5xxServerError()) {
            log.error("MVC infrastructure error", ex);
        } else {
            log.debug("Client error {}: {}", c.code().code(), ex.getMessage());
        }
        // Keep headers the base class set (e.g. Allow on 405, Accept on 415).
        HttpHeaders out = new HttpHeaders();
        out.putAll(headers);
        out.setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        ProblemDetail problem = build(c.code(), status, c.detail(), c.errors(), request);
        return super.handleExceptionInternal(ex, problem, out, status, request);
    }

    /** Maps a framework exception to our catalogue + a client-safe detail and field list. */
    private Classified classify(Exception ex, HttpStatusCode statusCode) {
        if (ex instanceof MethodArgumentNotValidException manv) {
            List<FieldViolation> errors = new ArrayList<>();
            for (FieldError fe : manv.getBindingResult().getFieldErrors()) {
                errors.add(new FieldViolation(fe.getField(),
                        fe.isBindingFailure() ? "has an invalid value" : fe.getDefaultMessage()));
            }
            manv.getBindingResult().getGlobalErrors()
                    .forEach(ge -> errors.add(new FieldViolation(ge.getObjectName(), ge.getDefaultMessage())));
            // Body that fails validation = semantic problem (422). Query/path params = 400.
            boolean isBody = manv.getParameter().hasParameterAnnotation(RequestBody.class);
            return isBody
                    ? new Classified(ErrorCode.VALIDATION_FAILED, "%d field(s) failed validation".formatted(errors.size()), errors)
                    : new Classified(ErrorCode.INVALID_PARAMETER, "%d parameter(s) are invalid".formatted(errors.size()), errors);
        }
        if (ex instanceof HandlerMethodValidationException hmv) {
            List<FieldViolation> errors = hmv.getAllValidationResults().stream()
                    .flatMap(r -> r.getResolvableErrors().stream()
                            .map(e -> new FieldViolation(r.getMethodParameter().getParameterName(), e.getDefaultMessage())))
                    .toList();
            return new Classified(ErrorCode.INVALID_PARAMETER, "%d parameter(s) are invalid".formatted(errors.size()), errors);
        }
        if (ex instanceof HttpMessageNotReadableException hmnr) {
            return classifyUnreadable(hmnr);
        }
        if (ex instanceof MethodArgumentTypeMismatchException tm) {
            return single(ErrorCode.INVALID_PARAMETER, tm.getName(), "has an invalid value");
        }
        if (ex instanceof TypeMismatchException tm) {
            return single(ErrorCode.INVALID_PARAMETER, String.valueOf(tm.getPropertyName()), "has an invalid value");
        }
        if (ex instanceof MissingServletRequestParameterException mp) {
            return single(ErrorCode.INVALID_PARAMETER, mp.getParameterName(), "is required");
        }
        if (ex instanceof MissingRequestHeaderException mh) {
            return single(ErrorCode.INVALID_PARAMETER, mh.getHeaderName(), "header is required");
        }
        if (ex instanceof MissingServletRequestPartException mp) {
            return single(ErrorCode.INVALID_PARAMETER, mp.getRequestPartName(), "part is required");
        }
        if (ex instanceof MaxUploadSizeExceededException) {
            return new Classified(ErrorCode.PAYLOAD_TOO_LARGE, "The upload exceeds the maximum allowed size", List.of());
        }
        if (ex instanceof ServletRequestBindingException) {
            return new Classified(ErrorCode.INVALID_PARAMETER, "The request could not be bound", List.of());
        }
        if (ex instanceof NoResourceFoundException || ex instanceof NoHandlerFoundException) {
            return new Classified(ErrorCode.ROUTE_NOT_FOUND, "No endpoint exists at this path", List.of());
        }
        if (ex instanceof HttpRequestMethodNotSupportedException ms) {
            String allowed = ms.getSupportedHttpMethods() == null ? "" :
                    ms.getSupportedHttpMethods().stream().map(Object::toString).collect(Collectors.joining(", "));
            return new Classified(ErrorCode.METHOD_NOT_ALLOWED,
                    "Method %s is not supported here; allowed: %s".formatted(ms.getMethod(), allowed), List.of());
        }
        if (ex instanceof HttpMediaTypeNotSupportedException mt) {
            String supported = mt.getSupportedMediaTypes().stream().map(MediaType::toString).collect(Collectors.joining(", "));
            return new Classified(ErrorCode.UNSUPPORTED_MEDIA_TYPE,
                    "Content-Type %s is not supported; use one of: %s".formatted(mt.getContentType(), supported), List.of());
        }
        if (ex instanceof HttpMediaTypeNotAcceptableException) {
            return new Classified(ErrorCode.NOT_ACCEPTABLE,
                    "None of the media types in the Accept header can be produced; use application/json", List.of());
        }
        // Any other MVC exception: keep its status class, use the closest generic code.
        return statusCode.is4xxClientError()
                ? new Classified(ErrorCode.MALFORMED_REQUEST, "The request could not be processed", List.of())
                : new Classified(ErrorCode.INTERNAL_ERROR, "The request could not be processed", List.of());
    }

    /** Explains a body Jackson could not read, pointing at the offending JSON path. */
    private Classified classifyUnreadable(HttpMessageNotReadableException ex) {
        Throwable cause = ex.getCause();
        for (Throwable t = cause; t != null; t = t.getCause()) {
            if (t instanceof Exceptions.PayloadTooLargeException tooLarge) {     // chunked body over the limit
                return new Classified(ErrorCode.PAYLOAD_TOO_LARGE, tooLarge.getMessage(), List.of());
            }
            if (t instanceof com.fasterxml.jackson.core.exc.StreamConstraintsException) {
                // Nesting depth / string / number length beyond the parser limits (OWASP API4).
                // Bean deserialisation wraps it, so it can sit anywhere in the chain.
                return new Classified(ErrorCode.MALFORMED_REQUEST,
                        "Request body exceeds the JSON limits (nesting depth, string or number length)", List.of());
            }
        }
        if (cause instanceof UnrecognizedPropertyException upe) {
            return single(ErrorCode.UNKNOWN_FIELD, JsonPaths.of(upe), "is not a recognised field");
        }
        if (cause instanceof MismatchedInputException mie && !mie.getPath().isEmpty()) {
            return single(ErrorCode.MALFORMED_REQUEST, JsonPaths.of(mie), "has an invalid value or type");
        }
        if (cause instanceof JsonParseException) {
            return new Classified(ErrorCode.MALFORMED_REQUEST, "Request body is not valid JSON", List.of());
        }
        return new Classified(ErrorCode.MALFORMED_REQUEST, "Request body is missing or unreadable", List.of());
    }

    // ------------------------------------------------------------------ building responses

    private ResponseEntity<Object> respond(ErrorCode code, String detail, List<FieldViolation> errors,
                                           NativeWebRequest request) {
        ProblemDetail problem = build(code, code.status(), detail, errors, request);
        return ResponseEntity.status(code.status())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem);
    }

    private ProblemDetail build(ErrorCode code, HttpStatusCode status, String detail,
                                List<FieldViolation> errors, WebRequest request) {
        HttpServletRequest servlet = ((NativeWebRequest) request).getNativeRequest(HttpServletRequest.class);
        return problems.create(code, status, detail, errors, servlet);
    }

    private static Classified single(ErrorCode code, String field, String message) {
        return new Classified(code, "'%s' %s".formatted(field, message), List.of(new FieldViolation(field, message)));
    }

    private record Classified(ErrorCode code, String detail, List<FieldViolation> errors) {
    }
}

package com.example.partnerapi.security;

import com.example.partnerapi.error.ErrorCode;
import com.example.partnerapi.error.ProblemDetails;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;

/**
 * 401 / 403 responses for both filter chains, as RFC 9457 problems with the right
 * {@code WWW-Authenticate} challenge.
 *
 * <table>
 *   <caption>Responses</caption>
 *   <tr><th>Chain</th><th>Situation</th><th>Status</th><th>errorCode</th><th>WWW-Authenticate</th></tr>
 *   <tr><td>Bearer</td><td>no token</td><td>401</td><td>SEC-401-001</td><td>{@code Bearer realm="partner-api"}</td></tr>
 *   <tr><td>Bearer</td><td>bad/expired/wrong-audience token</td><td>401</td><td>SEC-401-002</td><td>{@code Bearer ..., error="invalid_token"}</td></tr>
 *   <tr><td>Bearer</td><td>keys cannot be fetched (auth-server down)</td><td>503</td><td>SEC-503-001</td><td>– ({@code Retry-After: 5})</td></tr>
 *   <tr><td>Bearer</td><td>valid token, scope missing</td><td>403</td><td>SEC-403-001</td><td>{@code Bearer ..., error="insufficient_scope"}</td></tr>
 *   <tr><td>Basic</td><td>no / wrong credentials</td><td>401</td><td>SEC-401-001 / SEC-401-003</td><td>{@code Basic realm="partner-api-internal"}</td></tr>
 *   <tr><td>Basic</td><td>role missing</td><td>403</td><td>SEC-403-002</td><td>–</td></tr>
 * </table>
 *
 * <p>Details of <i>why</i> a token was rejected (bad signature, wrong audience, expired ...) are
 * logged server-side with the request id but not returned in full: a precise oracle helps
 * attackers forge tokens. RFC 6750 error codes are returned so well-behaved clients know to
 * fetch a new token.
 */
@Component
public class ProblemSecurityHandlers {

    private static final Logger log = LoggerFactory.getLogger(ProblemSecurityHandlers.class);
    static final String BEARER_REALM = "partner-api";
    static final String BASIC_REALM = "partner-api-internal";

    private final ProblemDetails problems;

    /** @param problems shared problem-body factory */
    public ProblemSecurityHandlers(ProblemDetails problems) {
        this.problems = problems;
    }

    /** @return entry point for the OAuth2 bearer chain */
    public AuthenticationEntryPoint bearerEntryPoint() {
        return (request, response, ex) -> {
            if (ex instanceof OAuth2AuthenticationException) {   // malformed, expired, bad signature, wrong aud ...
                log.warn("Rejected bearer token on {} {}: {}", request.getMethod(), request.getRequestURI(), ex.getMessage());
                response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer realm=\"" + BEARER_REALM
                        + "\", error=\"invalid_token\", error_description=\"The access token is invalid, expired or not issued for this API\"");
                problems.write(ErrorCode.INVALID_TOKEN,
                        "The access token is invalid, expired or not issued for this API; obtain a new one", request, response);
            } else {
                // RFC 6750 §3.1: no error code when the request carried no credentials at all.
                response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer realm=\"" + BEARER_REALM + "\"");
                problems.write(ErrorCode.AUTHENTICATION_REQUIRED,
                        "Send an OAuth2 access token: Authorization: Bearer <token>", request, response);
            }
        };
    }

    /**
     * Failure handler for the bearer-token filter.
     *
     * <p>Distinguishes "your token is bad" (401) from "we could not check your token": the
     * auth-server's key endpoint is unreachable or broken. The latter is our outage, not the
     * client's fault, so it is a 503 with {@code Retry-After}: clients back off and retry
     * instead of discarding a perfectly good token. Spring's default would rethrow and
     * produce an unformatted 500.
     *
     * @return the failure handler
     */
    public AuthenticationFailureHandler bearerFailureHandler() {
        AuthenticationEntryPoint entryPoint = bearerEntryPoint();
        return (request, response, ex) -> {
            if (ex instanceof AuthenticationServiceException) {
                log.error("Cannot validate bearer tokens (key source unavailable?): {}", ex.getMessage());
                response.setHeader(HttpHeaders.RETRY_AFTER, "5");
                problems.write(ErrorCode.AUTHENTICATION_UNAVAILABLE,
                        "Access tokens cannot be validated right now; retry shortly", request, response);
            } else {
                entryPoint.commence(request, response, ex);
            }
        };
    }

    /** @return access-denied handler for the OAuth2 bearer chain */
    public AccessDeniedHandler bearerAccessDenied() {
        return (request, response, ex) -> {
            log.info("Insufficient scope on {} {}", request.getMethod(), request.getRequestURI());
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer realm=\"" + BEARER_REALM
                    + "\", error=\"insufficient_scope\", error_description=\"The token lacks the scope required for this operation\"");
            problems.write(ErrorCode.INSUFFICIENT_SCOPE,
                    "The access token lacks the scope required for this operation (see the API docs)", request, response);
        };
    }

    /** @return entry point for the HTTP Basic chain */
    public AuthenticationEntryPoint basicEntryPoint() {
        return (request, response, ex) -> {
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Basic realm=\"" + BASIC_REALM + "\", charset=\"UTF-8\"");
            if (ex instanceof BadCredentialsException) {
                log.warn("Failed Basic login on {} {}", request.getMethod(), request.getRequestURI());
                // Same message for unknown user and wrong password: no username enumeration.
                problems.write(ErrorCode.INVALID_CREDENTIALS, "Invalid username or password", request, response);
            } else {
                problems.write(ErrorCode.AUTHENTICATION_REQUIRED, "Send HTTP Basic credentials", request, response);
            }
        };
    }

    /**
     * For paths outside every API chain: answer 404 whether or not the caller is authenticated,
     * so probing reveals nothing about which non-public paths exist.
     *
     * @return entry point answering 404
     */
    public AuthenticationEntryPoint notFoundEntryPoint() {
        return (request, response, ex) -> problems.write(ErrorCode.ROUTE_NOT_FOUND,
                "No endpoint exists at this path", request, response);
    }

    /** @return access-denied handler answering 404, see {@link #notFoundEntryPoint()} */
    public AccessDeniedHandler notFoundAccessDenied() {
        return (request, response, ex) -> problems.write(ErrorCode.ROUTE_NOT_FOUND,
                "No endpoint exists at this path", request, response);
    }

    /** @return access-denied handler for the HTTP Basic chain */
    public AccessDeniedHandler basicAccessDenied() {
        return (request, response, ex) -> {
            log.info("Role check failed for {} on {} {}",
                    request.getUserPrincipal() == null ? "?" : request.getUserPrincipal().getName(),
                    request.getMethod(), request.getRequestURI());
            problems.write(ErrorCode.ACCESS_DENIED, "Your account is not allowed to perform this operation", request, response);
        };
    }
}

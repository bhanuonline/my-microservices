package com.example.partnerapi.ratelimit;

import com.example.partnerapi.error.ErrorCode;
import com.example.partnerapi.error.ProblemDetails;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import com.example.partnerapi.observability.ObservabilityAttributes;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.regex.Pattern;

/**
 * Applies {@link RateLimiter} to authenticated partner requests and reports the quota with the
 * IETF <a href="https://datatracker.ietf.org/doc/draft-ietf-httpapi-ratelimit-headers/">RateLimit
 * header fields</a> draft:
 * <pre>
 * RateLimit-Policy: "partner";q=120;w=60     quota of 120 units per 60 s
 * RateLimit: "partner";r=87;t=17             87 units left, full again in 17 s
 * </pre>
 * Rejections are {@code 429} problems ({@code GEN-429-001}) with {@code Retry-After}.
 *
 * <p>Placed in the {@code /v1} chain <i>after</i> bearer authentication: limits are keyed on
 * the verified partner id, never on a client-supplied header or IP (shared NATs would
 * throttle unrelated partners). Requests without a valid token never reach it, so they cost
 * the partner nothing; pre-auth abuse is the gateway's / WAF's job.
 *
 * <p>Not a Spring bean on purpose: Boot would also register it as a global servlet filter.
 */
public class RateLimitFilter extends OncePerRequestFilter {

    /** Expensive operations: they cost {@link RateLimiter#heavyCost()} tokens. */
    private static final Pattern HEAVY = Pattern.compile(
            "POST /v1/reports|POST /v1/products/imports|POST /v1/orders/batch|GET /v1/orders/export");

    private final RateLimiter limiter;
    private final ProblemDetails problems;

    /**
     * @param limiter  buckets
     * @param problems problem writer
     */
    public RateLimitFilter(RateLimiter limiter, ProblemDetails problems) {
        this.limiter = limiter;
        this.problems = problems;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth instanceof JwtAuthenticationToken) {
            // client_id == sub (validated): the partner tag of the request metric and span.
            request.setAttribute(ObservabilityAttributes.PARTNER, auth.getName());
        }
        if (!limiter.enabled() || !(auth instanceof JwtAuthenticationToken)) {
            chain.doFilter(request, response);
            return;
        }
        String route = request.getMethod() + " " + request.getRequestURI().substring(request.getContextPath().length());
        int cost = HEAVY.matcher(route).matches() ? limiter.heavyCost() : 1;
        RateLimiter.Decision d = limiter.tryConsume(auth.getName(), cost);

        response.setHeader("RateLimit-Policy", "\"partner\";q=%d;w=%d".formatted(d.capacity(), d.windowSeconds()));
        response.setHeader("RateLimit", "\"partner\";r=%d;t=%d".formatted(d.remaining(), d.resetSeconds()));
        if (d.allowed()) {
            chain.doFilter(request, response);
            return;
        }
        response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(d.retryAfterSeconds()));
        problems.write(ErrorCode.RATE_LIMITED, "Rate limit of %d units per %d s exceeded (this request costs %d); retry after %d s"
                .formatted(d.capacity(), d.windowSeconds(), cost, d.retryAfterSeconds()), request, response);
    }
}

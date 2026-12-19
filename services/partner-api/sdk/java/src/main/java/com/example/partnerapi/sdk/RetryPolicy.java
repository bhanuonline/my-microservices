package com.example.partnerapi.sdk;

import java.time.Duration;

/**
 * When to send a request again.
 * <p>
 * Retried: {@code 429}, {@code 502}, {@code 503}, {@code 504} and connection failures, but only
 * for requests that are safe to repeat: {@code GET}/{@code HEAD}/{@code DELETE}, conditional
 * writes ({@code If-Match}: a duplicate fails with 412 instead of applying twice), and any request
 * with an {@code Idempotency-Key}. A plain {@code POST} is never retried: it could create twice.
 * <p>
 * Wait: the server's {@code Retry-After} if present (capped at {@code maxDelay}), otherwise
 * exponential backoff with full jitter.
 *
 * @param maxAttempts total attempts including the first (1 = no retry)
 * @param baseDelay   first backoff step
 * @param maxDelay    longest single wait
 */
public record RetryPolicy(int maxAttempts, Duration baseDelay, Duration maxDelay) {

    /** 3 attempts, 200 ms base, 10 s cap. */
    public static final RetryPolicy DEFAULT = new RetryPolicy(3, Duration.ofMillis(200), Duration.ofSeconds(10));
    /** Never retry. */
    public static final RetryPolicy NONE = new RetryPolicy(1, Duration.ZERO, Duration.ZERO);

    /** Validates. */
    public RetryPolicy {
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("maxAttempts must be >= 1");
        }
    }
}

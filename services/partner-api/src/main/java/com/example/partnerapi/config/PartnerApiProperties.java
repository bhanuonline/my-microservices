package com.example.partnerapi.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;
import java.util.List;

/**
 * Typed configuration under the {@code partner-api.*} prefix.
 *
 * <p>Validated at startup: a misconfigured service (e.g. no JWT audience) fails to boot rather
 * than running with weakened security.
 *
 * @param problemBaseUri absolute URI, ending in {@code /}, that problem {@code type} slugs are
 *                       appended to; should resolve to the public error catalogue
 * @param security       authentication settings
 * @param idempotency    Idempotency-Key storage settings
 * @param cursor         cursor-pagination settings
 * @param jobs           asynchronous job execution and result retention
 * @param imports        file-upload limits
 * @param webhooks       outbound event delivery
 * @param rateLimit      per-partner request quotas
 * @param limits         request size and JSON parser limits
 */
@Validated
@ConfigurationProperties(prefix = "partner-api")
public record PartnerApiProperties(
        @NotBlank @Pattern(regexp = "https?://.+/") String problemBaseUri,
        @NotNull @Valid Security security,
        @NotNull @Valid Idempotency idempotency,
        @NotNull @Valid Cursor cursor,
        @NotNull @Valid Jobs jobs,
        @NotNull @Valid Imports imports,
        @NotNull @Valid Webhooks webhooks,
        @NotNull @Valid RateLimit rateLimit,
        @NotNull @Valid Limits limits) {

    /**
     * Resource-consumption limits (OWASP API4) that apply before any business logic.
     *
     * @param maxBodySize         largest non-multipart request body; larger → 413
     * @param maxJsonDepth        deepest object/array nesting accepted
     * @param maxJsonStringLength longest JSON string value accepted
     */
    public record Limits(@NotNull org.springframework.util.unit.DataSize maxBodySize,
                         @jakarta.validation.constraints.Min(4) int maxJsonDepth,
                         @jakarta.validation.constraints.Min(256) int maxJsonStringLength) {
    }

    /**
     * @param pollerEnabled        whether this instance delivers webhooks (false in tests: they drain by hand)
     * @param pollInterval         how often due deliveries are looked up (ISO-8601)
     * @param deliveryThreads      concurrent outbound requests
     * @param encryptionKey        base64 AES-256 key encrypting signing secrets at rest
     * @param allowPrivateTargets  allow http:// and private / loopback addresses (dev and tests only: SSRF)
     * @param connectTimeout       TCP connect timeout of a delivery
     * @param requestTimeout       total time a partner endpoint gets to answer
     * @param retrySchedule        delay before retry n (attempt n+1); its length + 1 = max attempts
     * @param disableAfterFailures consecutive failed attempts after which a subscription is disabled
     * @param maxPerPartner        subscriptions per partner
     * @param secretOverlap        how long the previous secret keeps signing after a rotation
     * @param retention            how long deliveries (the delivery log) are kept
     */
    public record Webhooks(
            boolean pollerEnabled,
            @NotNull Duration pollInterval,
            @jakarta.validation.constraints.Min(1) int deliveryThreads,
            @NotBlank String encryptionKey,
            boolean allowPrivateTargets,
            @NotNull Duration connectTimeout,
            @NotNull Duration requestTimeout,
            @NotEmpty List<@NotNull Duration> retrySchedule,
            @jakarta.validation.constraints.Min(1) int disableAfterFailures,
            @jakarta.validation.constraints.Min(1) int maxPerPartner,
            @NotNull Duration secretOverlap,
            @NotNull Duration retention) {
    }

    /**
     * Token-bucket limits, per partner.
     *
     * @param enabled  master switch
     * @param defaults plan for partners without an entry in {@code plans}
     * @param plans    per-partner plans (client_id → plan), e.g. a higher tier for a large partner
     * @param heavyCost tokens consumed by expensive operations (reports, imports, batches, exports)
     */
    public record RateLimit(boolean enabled, @NotNull @Valid Plan defaults,
                            java.util.Map<String, @Valid Plan> plans,
                            @jakarta.validation.constraints.Min(1) int heavyCost) {

        /**
         * @param partnerId client id
         * @return the partner's plan
         */
        public Plan planFor(String partnerId) {
            return plans == null ? defaults : plans.getOrDefault(partnerId, defaults);
        }
    }

    /**
     * @param capacity tokens in a full bucket (= burst size, and requests per window)
     * @param window   time to refill an empty bucket
     */
    public record Plan(@jakarta.validation.constraints.Min(1) int capacity, @NotNull Duration window) {
    }

    /**
     * @param storageDir          where job inputs and results are written (never derived from user input)
     * @param pollerEnabled       whether this instance runs jobs; false in tests that drive the worker by hand
     * @param pollInterval        how often the queue is polled
     * @param workerThreads       jobs run concurrently on this instance
     * @param maxActivePerPartner queued + running jobs allowed per partner (fairness)
     * @param resultTtl           how long finished results are downloadable
     * @param heartbeatTimeout    a RUNNING job silent for this long is considered crashed
     * @param maxAttempts         runs before a repeatedly crashing job is failed
     */
    public record Jobs(
            @NotBlank String storageDir,
            boolean pollerEnabled,
            @NotNull Duration pollInterval,
            @jakarta.validation.constraints.Min(1) int workerThreads,
            @jakarta.validation.constraints.Min(1) int maxActivePerPartner,
            @NotNull Duration resultTtl,
            @NotNull Duration heartbeatTimeout,
            @jakarta.validation.constraints.Min(1) int maxAttempts) {
    }

    /**
     * @param maxFileSize largest accepted upload (checked by the app as well as the servlet container)
     * @param maxRows     data rows accepted per file
     */
    public record Imports(@NotNull org.springframework.util.unit.DataSize maxFileSize,
                          @jakarta.validation.constraints.Min(1) int maxRows) {
    }

    /**
     * @param ttl         how long a completed response is kept for replay (the draft suggests ≥ 24h)
     * @param lockTimeout how long an IN_PROGRESS key blocks retries before it is considered
     *                    abandoned (crashed request) and may be taken over
     */
    public record Idempotency(@NotNull Duration ttl, @NotNull Duration lockTimeout) {
    }

    /**
     * @param secret HMAC key signing pagination cursors, so clients cannot forge or alter them
     */
    public record Cursor(@NotBlank @jakarta.validation.constraints.Size(min = 32) String secret) {
    }

    /**
     * @param jwt        bearer-token validation for {@code /v1/**}
     * @param basicUsers operator accounts for HTTP Basic on {@code /internal/**}
     */
    public record Security(@NotNull @Valid Jwt jwt, @NotEmpty List<@Valid BasicUser> basicUsers) {
    }

    /**
     * @param issuer    expected {@code iss} claim: the authorization server's issuer URL
     * @param jwkSetUri where signing keys are fetched (lazily, on the first token, then cached)
     * @param audience  value that must appear in {@code aud}; stops tokens minted for another
     *                  service from being replayed here
     * @param clockSkew tolerance applied to {@code exp}/{@code nbf} for clock drift
     * @param tokenUrl  token endpoint advertised in the OpenAPI document
     */
    public record Jwt(
            @NotBlank String issuer,
            @NotBlank String jwkSetUri,
            @NotBlank String audience,
            @NotNull Duration clockSkew,
            @NotBlank String tokenUrl) {
    }

    /**
     * An operator account. The password is stored <b>only as a hash</b> with a
     * {@code {bcrypt}} prefix (Spring's {@code DelegatingPasswordEncoder} format); plaintext
     * ({@code {noop}}) is rejected at startup.
     *
     * @param username login name
     * @param password encoded password, e.g. {@code {bcrypt}$2a$10$...}
     * @param roles    roles without the {@code ROLE_} prefix, e.g. {@code OPS}
     */
    public record BasicUser(
            @NotBlank String username,
            @NotBlank @Pattern(regexp = "\\{(bcrypt|argon2|pbkdf2|scrypt)}.+",
                    message = "must be a hashed password with an algorithm prefix, e.g. {bcrypt}...") String password,
            @NotEmpty List<@NotBlank String> roles) {

        /** Keeps the hash out of logs and actuator output. */
        @Override
        public String toString() {
            return "BasicUser[username=" + username + ", roles=" + roles + "]";
        }
    }
}

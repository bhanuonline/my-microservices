package com.example.partnergateway.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;

import java.net.URI;
import java.time.Duration;
import java.util.List;

/**
 * Everything the edge needs, under {@code partner-gateway.*}.
 *
 * @param backendUri      partner-api base URI (only the gateway may reach it in production)
 * @param problemBaseUri  base of problem {@code type} URIs (same as partner-api's)
 * @param timeouts        response timeouts per route class
 * @param body            declared body size limits
 * @param ipLimit         flood protection per client IP, applied before authentication; keep it
 *                        above {@code partnerLimit} (partners often share one egress IP)
 * @param partnerLimit    flood protection per partner, applied after authentication
 * @param trustedProxies  IPs of load balancers in front of us whose X-Forwarded-* we keep;
 *                        from anyone else those headers are removed (they could be forged)
 * @param corsOrigins     browser origins allowed to call the API cross-origin (the developer
 *                        portal's "Try it" console). Exact origins only, no wildcards; empty
 *                        (the default) means no CORS: browsers block cross-origin calls
 * @param security        token validation settings
 */
@ConfigurationProperties("partner-gateway")
public record GatewaySettings(
        @DefaultValue("http://localhost:8110") URI backendUri,
        @DefaultValue("https://api.example.com/problems/") String problemBaseUri,
        @DefaultValue Timeouts timeouts,
        @DefaultValue Body body,
        @DefaultValue({"2000", "1000"}) Limit ipLimit,
        @DefaultValue({"400", "200"}) Limit partnerLimit,
        @DefaultValue List<String> trustedProxies,
        @DefaultValue List<String> corsOrigins,
        Security security) {

    public GatewaySettings {
        for (String origin : corsOrigins) {
            // A wildcard would let any web page use a partner's pasted token against the API.
            if (origin.contains("*") || !origin.matches("https?://[^/\\s]+")) {
                throw new IllegalArgumentException("partner-gateway.cors-origins: exact origin (scheme://host[:port]) expected, got " + origin);
            }
        }
    }

    /**
     * @param standard  ordinary API calls
     * @param transfer  file downloads, exports and uploads (streams can take a while)
     * @param connect   TCP connect to the backend
     */
    public record Timeouts(@DefaultValue("10s") Duration standard,
                           @DefaultValue("120s") Duration transfer,
                           @DefaultValue("2s") Duration connect) {
    }

    /**
     * @param max     default request body limit (partner-api's own limit is 1 MB)
     * @param upload  limit for multipart uploads (product imports: 5 MB file + form overhead)
     */
    public record Body(@DefaultValue("1MB") DataSize max, @DefaultValue("6MB") DataSize upload) {
    }

    /**
     * Token bucket.
     *
     * @param capacity  burst size
     * @param perSecond refill rate
     */
    public record Limit(int capacity, int perSecond) {
    }

    /**
     * @param issuer     expected {@code iss}
     * @param jwkSetUri  where the signing keys are published
     * @param audience   expected {@code aud}
     * @param clockSkew  tolerated clock difference for {@code exp}/{@code nbf}
     */
    public record Security(String issuer, String jwkSetUri, @DefaultValue("partner-api") String audience,
                           @DefaultValue("30s") Duration clockSkew) {
    }
}

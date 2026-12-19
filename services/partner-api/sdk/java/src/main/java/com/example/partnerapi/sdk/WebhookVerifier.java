package com.example.partnerapi.sdk;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;

/**
 * Verifies webhook deliveries (Standard Webhooks: {@code webhook-id}, {@code webhook-timestamp},
 * {@code webhook-signature}). Call it on the <b>raw</b> body, before parsing: re-serialised JSON
 * would not match. During secret rotation the signature header carries several {@code v1,...}
 * values and any one matching is enough.
 * <pre>{@code
 * WebhookVerifier verifier = new WebhookVerifier(System.getenv("PARTNER_WEBHOOK_SECRET"));
 * verifier.verify(h("webhook-id"), h("webhook-timestamp"), h("webhook-signature"), rawBody);
 * // then deduplicate on webhook-id: deliveries are at-least-once
 * }</pre>
 */
public final class WebhookVerifier {

    /** Thrown when a delivery is not authentic or not fresh: answer 400/401, don't process. */
    public static final class InvalidSignatureException extends PartnerApiException {
        InvalidSignatureException(String message) {
            super(message);
        }
    }

    private final byte[] key;
    private final Duration tolerance;
    private final Clock clock;

    /** @param secret the endpoint secret ({@code whsec_...}) shown when the webhook was created */
    public WebhookVerifier(String secret) {
        this(secret, Duration.ofMinutes(5), Clock.systemUTC());
    }

    /**
     * @param secret    endpoint secret
     * @param tolerance accepted clock difference (replay window)
     * @param clock     clock
     */
    public WebhookVerifier(String secret, Duration tolerance, Clock clock) {
        this.key = Base64.getDecoder().decode(secret.startsWith("whsec_") ? secret.substring(6) : secret);
        this.tolerance = tolerance;
        this.clock = clock;
    }

    /**
     * @param id        {@code webhook-id}
     * @param timestamp {@code webhook-timestamp} (epoch seconds)
     * @param signature {@code webhook-signature}
     * @param body      raw body
     * @throws InvalidSignatureException if missing, stale, or not signed with this secret
     */
    public void verify(String id, String timestamp, String signature, String body) {
        if (id == null || timestamp == null || signature == null || body == null) {
            throw new InvalidSignatureException("Missing webhook headers");
        }
        long ts;
        try {
            ts = Long.parseLong(timestamp.trim());
        } catch (NumberFormatException e) {
            throw new InvalidSignatureException("Malformed webhook-timestamp");
        }
        if (Math.abs(clock.instant().getEpochSecond() - ts) > tolerance.toSeconds()) {
            throw new InvalidSignatureException("Timestamp outside the tolerance (replay?)");
        }
        byte[] expected = sign(id + "." + ts + "." + body);
        for (String candidate : signature.trim().split(" +")) {
            int comma = candidate.indexOf(',');
            if (comma < 0 || !candidate.substring(0, comma).equals("v1")) {
                continue;                                  // unknown scheme: ignore, others may match
            }
            byte[] given;
            try {
                given = Base64.getDecoder().decode(candidate.substring(comma + 1));
            } catch (IllegalArgumentException e) {
                continue;
            }
            if (MessageDigest.isEqual(expected, given)) {  // constant time
                return;
            }
        }
        throw new InvalidSignatureException("No matching signature");
    }

    private byte[] sign(String content) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(content.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}

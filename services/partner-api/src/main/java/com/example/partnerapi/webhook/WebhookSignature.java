package com.example.partnerapi.webhook;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Signs and verifies webhook requests per the <a href="https://www.standardwebhooks.com/">Standard
 * Webhooks</a> specification, so partners can use its off-the-shelf libraries.
 *
 * <pre>
 * webhook-id:        evt id (stable across retries: the receiver's de-duplication key)
 * webhook-timestamp: unix seconds of this attempt
 * webhook-signature: v1,base64(HMAC-SHA256(key, id + "." + timestamp + "." + body)) [v1,... ]
 * </pre>
 * The secret is {@code whsec_} + base64(32 random bytes); the HMAC key is the decoded bytes.
 * During a secret rotation several space-separated signatures are sent; a receiver accepts
 * the request if <i>any</i> matches. Verification also bounds the timestamp, so a captured
 * request cannot be replayed later.
 *
 * <p>{@link #verify} is the reference implementation for receivers.
 */
public final class WebhookSignature {

    /** Message id header. */
    public static final String ID = "webhook-id";
    /** Timestamp header. */
    public static final String TIMESTAMP = "webhook-timestamp";
    /** Signature header. */
    public static final String SIGNATURE = "webhook-signature";
    /** Secret prefix. */
    public static final String SECRET_PREFIX = "whsec_";

    private static final SecureRandom RANDOM = new SecureRandom();

    private WebhookSignature() {
    }

    /** @return a new random secret ({@code whsec_...}) */
    public static String newSecret() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return SECRET_PREFIX + Base64.getEncoder().encodeToString(bytes);
    }

    /**
     * @param secrets   current secret first, then any still-valid previous one
     * @param msgId     {@code webhook-id}
     * @param timestamp {@code webhook-timestamp}
     * @param body      exact body bytes as text
     * @return {@code webhook-signature} header value
     */
    public static String sign(List<String> secrets, String msgId, long timestamp, String body) {
        return secrets.stream().map(s -> "v1," + hmac(s, msgId, timestamp, body)).collect(Collectors.joining(" "));
    }

    /**
     * Receiver-side verification.
     *
     * @param secret    the endpoint's secret
     * @param msgId     {@code webhook-id} header
     * @param timestamp {@code webhook-timestamp} header
     * @param signature {@code webhook-signature} header
     * @param body      raw request body (verify <b>before</b> parsing; re-serialised JSON differs)
     * @param tolerance accepted clock difference, e.g. 5 minutes
     * @param now       current time
     * @return whether the request is authentic and fresh
     */
    public static boolean verify(String secret, String msgId, String timestamp, String signature, String body,
                                 Duration tolerance, Instant now) {
        long ts;
        try {
            ts = Long.parseLong(timestamp);
        } catch (NumberFormatException e) {
            return false;
        }
        if (Math.abs(now.getEpochSecond() - ts) > tolerance.toSeconds()) {
            return false;                                       // stale or future: replay protection
        }
        byte[] expected = ("v1," + hmac(secret, msgId, ts, body)).getBytes(StandardCharsets.UTF_8);
        for (String candidate : signature.split(" ")) {
            if (MessageDigest.isEqual(expected, candidate.getBytes(StandardCharsets.UTF_8))) {   // constant time
                return true;
            }
        }
        return false;
    }

    private static String hmac(String secret, String msgId, long timestamp, String body) {
        try {
            byte[] key = Base64.getDecoder().decode(secret.startsWith(SECRET_PREFIX) ? secret.substring(SECRET_PREFIX.length()) : secret);
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            byte[] sig = mac.doFinal((msgId + "." + timestamp + "." + body).getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(sig);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}

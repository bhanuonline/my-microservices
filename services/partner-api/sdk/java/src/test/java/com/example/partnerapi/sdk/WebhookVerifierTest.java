package com.example.partnerapi.sdk;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Uses the Standard Webhooks published test vector. The service's {@code WebhookSignature.sign}
 * produces exactly this signature for these inputs (checked when this test was written), so the
 * SDK and the server agree.
 */
class WebhookVerifierTest {

    static final String SECRET = "whsec_MfKQ9r8GKYqrTwjUPD8ILPZIo2LaLaSw";
    static final String ID = "msg_p5jXN8AQM9LWM0D4loKWxJek";
    static final String TS = "1614265330";
    static final String BODY = "{\"test\": 2432232314}";
    static final String SIG = "v1,g0hM9SsE+OTPJTGt/tmIKtSyZlE3uFJELVlNIOLJ1OE=";

    static WebhookVerifier at(long epochSecond) {
        return new WebhookVerifier(SECRET, Duration.ofMinutes(5), Clock.fixed(Instant.ofEpochSecond(epochSecond), ZoneOffset.UTC));
    }

    @Test
    void acceptsTheReferenceVector() {
        assertThatCode(() -> at(1614265330).verify(ID, TS, SIG, BODY)).doesNotThrowAnyException();
    }

    @Test
    void acceptsAnyOfSeveralSignaturesDuringRotation() {
        assertThatCode(() -> at(1614265330).verify(ID, TS, "v1,AAAA v2,zzz " + SIG, BODY)).doesNotThrowAnyException();
    }

    @Test
    void rejectsATamperedBodyIdOrSignature() {
        var v = at(1614265330);
        assertThatThrownBy(() -> v.verify(ID, TS, SIG, BODY.replace("2432", "2433"))).isInstanceOf(WebhookVerifier.InvalidSignatureException.class);
        assertThatThrownBy(() -> v.verify(ID + "x", TS, SIG, BODY)).isInstanceOf(WebhookVerifier.InvalidSignatureException.class);
        assertThatThrownBy(() -> v.verify(ID, TS, "v1,not-base64!", BODY)).isInstanceOf(WebhookVerifier.InvalidSignatureException.class);
        assertThatThrownBy(() -> new WebhookVerifier("whsec_" + "A".repeat(32), Duration.ofMinutes(5),
                Clock.fixed(Instant.ofEpochSecond(1614265330), ZoneOffset.UTC)).verify(ID, TS, SIG, BODY))
                .isInstanceOf(WebhookVerifier.InvalidSignatureException.class);
    }

    @Test
    void rejectsStaleFutureMalformedAndMissing() {
        assertThatThrownBy(() -> at(1614265330 + 301).verify(ID, TS, SIG, BODY)).hasMessageContaining("tolerance");
        assertThatThrownBy(() -> at(1614265330 - 301).verify(ID, TS, SIG, BODY)).hasMessageContaining("tolerance");
        assertThatThrownBy(() -> at(1614265330).verify(ID, "soon", SIG, BODY)).hasMessageContaining("Malformed");
        assertThatThrownBy(() -> at(1614265330).verify(ID, null, SIG, BODY)).hasMessageContaining("Missing");
    }
}

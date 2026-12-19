package com.example.partnerapi.webhook;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class WebhookUnitTest {

    private static final Duration FIVE_MIN = Duration.ofMinutes(5);

    @Test
    void matchesTheStandardWebhooksTestVector() {
        String secret = "whsec_MfKQ9r8GKYqrTwjUPD8ILPZIo2LaLaSw";
        String sig = WebhookSignature.sign(List.of(secret), "msg_p5jXN8AQM9LWM0D4loKWxJek", 1614265330L, "{\"test\": 2432232314}");
        assertThat(sig).isEqualTo("v1,g0hM9SsE+OTPJTGt/tmIKtSyZlE3uFJELVlNIOLJ1OE=");
    }

    @Test
    void verifyRejectsTamperingWrongSecretAndStaleTimestamps() {
        String secret = WebhookSignature.newSecret();
        Instant now = Instant.now();
        String ts = String.valueOf(now.getEpochSecond());
        String sig = WebhookSignature.sign(List.of(secret), "id1", now.getEpochSecond(), "{\"a\":1}");
        assertThat(WebhookSignature.verify(secret, "id1", ts, sig, "{\"a\":1}", FIVE_MIN, now)).isTrue();
        assertThat(WebhookSignature.verify(secret, "id1", ts, sig, "{\"a\":2}", FIVE_MIN, now)).isFalse();
        assertThat(WebhookSignature.verify(secret, "id2", ts, sig, "{\"a\":1}", FIVE_MIN, now)).isFalse();
        assertThat(WebhookSignature.verify(WebhookSignature.newSecret(), "id1", ts, sig, "{\"a\":1}", FIVE_MIN, now)).isFalse();
        assertThat(WebhookSignature.verify(secret, "id1", ts, sig, "{\"a\":1}", FIVE_MIN, now.plusSeconds(301))).isFalse();
        assertThat(WebhookSignature.verify(secret, "id1", "not-a-number", sig, "{\"a\":1}", FIVE_MIN, now)).isFalse();
    }

    @Test
    void anyOfSeveralSignaturesIsAccepted() {
        String oldSecret = WebhookSignature.newSecret();
        String newSecret = WebhookSignature.newSecret();
        long ts = Instant.now().getEpochSecond();
        String header = WebhookSignature.sign(List.of(newSecret, oldSecret), "id", ts, "x");
        assertThat(header.split(" ")).hasSize(2);
        assertThat(WebhookSignature.verify(oldSecret, "id", String.valueOf(ts), header, "x", FIVE_MIN, Instant.now())).isTrue();
        assertThat(WebhookSignature.verify(newSecret, "id", String.valueOf(ts), header, "x", FIVE_MIN, Instant.now())).isTrue();
    }

    @Test
    void urlGuardBlocksSsrfTargets() {
        UrlGuard strict = new UrlGuard(false);
        assertThat(strict.check("https://93.184.216.34/hook")).isNull();
        assertThat(strict.check("http://93.184.216.34/hook")).isEqualTo("must use https");
        assertThat(strict.check("https://user:pw@93.184.216.34/")).contains("credentials");
        assertThat(strict.check("https://93.184.216.34/#x")).contains("fragment");
        assertThat(strict.check("not a url")).isNotNull();
        for (String internal : List.of("https://127.0.0.1/", "https://localhost/", "https://10.1.2.3/", "https://172.16.0.1/",
                "https://192.168.1.1/", "https://169.254.169.254/latest/meta-data/", "https://100.64.0.1/",
                "https://0.0.0.0/", "https://[::1]/", "https://[fd00::1]/", "https://[fe80::1]/", "https://[::ffff:127.0.0.1]/")) {
            assertThat(strict.check(internal)).as(internal).contains("private");
        }
        UrlGuard dev = new UrlGuard(true);
        assertThat(dev.check("http://127.0.0.1:8080/hook")).isNull();
        assertThat(dev.check("ftp://127.0.0.1/")).isEqualTo("must use https");
    }
}

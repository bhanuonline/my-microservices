package com.example.partnergateway;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

import static org.assertj.core.api.Assertions.assertThat;

/** Edge flood protection: per IP before authentication, per partner after. */
class EdgeRateLimitTest {

    static final TestBackend backend;

    static {
        try {
            backend = new TestBackend();
        } catch (Exception e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    @AfterAll
    static void stop() {
        backend.close();
    }

    static void common(DynamicPropertyRegistry r) {
        r.add("partner-gateway.backend-uri", backend::url);
        r.add("partner-gateway.security.issuer", () -> TestBackend.ISSUER);
        r.add("partner-gateway.security.jwk-set-uri", () -> backend.url() + "/oauth2/jwks");
    }

    @Nested
    @SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
            "management.server.port=0", "partner-gateway.ip-limit.capacity=3", "partner-gateway.ip-limit.per-second=1"})
    class PerIp {

        @DynamicPropertySource
        static void props(DynamicPropertyRegistry r) {
            common(r);
        }

        @Autowired WebTestClient http;

        @Test
        void aFloodFromOneAddressIsStoppedBeforeTokensAreEvenChecked() {
            int before = backend.seen.size();
            for (int i = 0; i < 3; i++) {
                http.get().uri("/v2/products").header(HttpHeaders.AUTHORIZATION, "Bearer junk").exchange().expectStatus().isUnauthorized();
            }
            http.get().uri("/v2/products").header(HttpHeaders.AUTHORIZATION, "Bearer junk").exchange()
                    .expectStatus().isEqualTo(429)
                    .expectHeader().valueEquals(HttpHeaders.RETRY_AFTER, "1")
                    .expectBody()
                    .jsonPath("$.errorCode").isEqualTo("GEN-429-001")
                    .jsonPath("$.detail").isEqualTo("Too many requests from this address");
            assertThat(backend.seen).hasSize(before);
        }
    }

    @Nested
    @SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
            "management.server.port=0", "partner-gateway.partner-limit.capacity=2", "partner-gateway.partner-limit.per-second=1"})
    class PerPartner {

        @DynamicPropertySource
        static void props(DynamicPropertyRegistry r) {
            common(r);
        }

        @Autowired WebTestClient http;

        @Test
        void oneRunawayPartnerDoesNotThrottleAnother() {
            String busy = "Bearer " + backend.token("partner-busy");
            for (int i = 0; i < 2; i++) {
                http.get().uri("/v2/products").header(HttpHeaders.AUTHORIZATION, busy).exchange().expectStatus().isOk();
            }
            http.get().uri("/v2/products").header(HttpHeaders.AUTHORIZATION, busy).exchange()
                    .expectStatus().isEqualTo(429)
                    .expectBody().jsonPath("$.detail").isEqualTo("Too many requests for this partner");
            http.get().uri("/v2/products").header(HttpHeaders.AUTHORIZATION, "Bearer " + backend.token("partner-calm")).exchange()
                    .expectStatus().isOk();
        }
    }
}

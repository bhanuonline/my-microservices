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

import java.io.IOException;
import java.net.ServerSocket;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/** What partners see when something behind the gateway is down. */
class FailureModesTest {

    static final TestBackend auth;
    static final int deadPort;

    static {
        try {
            auth = new TestBackend();
            try (ServerSocket s = new ServerSocket(0)) {
                deadPort = s.getLocalPort();                 // free, then closed: connection refused
            }
        } catch (Exception e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    @AfterAll
    static void stop() {
        auth.close();
    }

    /** partner-api unreachable: 502 first, then the breaker opens and answers 503 without trying. */
    @Nested
    @SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
            "management.server.port=0",
            "resilience4j.circuitbreaker.instances.partner-api.sliding-window-size=4",
            "resilience4j.circuitbreaker.instances.partner-api.minimum-number-of-calls=4",
    })
    class BackendDown {

        @DynamicPropertySource
        static void props(DynamicPropertyRegistry r) {
            r.add("partner-gateway.backend-uri", () -> "http://127.0.0.1:" + deadPort);
            r.add("partner-gateway.security.issuer", () -> TestBackend.ISSUER);
            r.add("partner-gateway.security.jwk-set-uri", () -> auth.url() + "/oauth2/jwks");
        }

        @Autowired WebTestClient http;

        @Test
        void unreachableIs502ThenTheCircuitOpensWith503AndRetryAfter() {
            String token = "Bearer " + auth.token("partner-acme");
            for (int i = 0; i < 4; i++) {
                http.post().uri("/v1/orders").header(HttpHeaders.AUTHORIZATION, token).bodyValue("{}").exchange()
                        .expectStatus().isEqualTo(502)
                        .expectHeader().valueEquals(HttpHeaders.RETRY_AFTER, "1")
                        .expectBody().jsonPath("$.errorCode").isEqualTo("GEN-502-001");
            }
            long start = System.nanoTime();
            http.get().uri("/v2/products").header(HttpHeaders.AUTHORIZATION, token).exchange()
                    .expectStatus().isEqualTo(503)
                    .expectHeader().valueEquals(HttpHeaders.RETRY_AFTER, "10")
                    .expectBody().jsonPath("$.errorCode").isEqualTo("GEN-503-001");
            assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofMillis(500));   // refused, not attempted
        }
    }

    /** The identity provider's keys can't be fetched: no token can be verified, so nothing passes. */
    @Nested
    @SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "management.server.port=0")
    class JwksUnreachable {

        @DynamicPropertySource
        static void props(DynamicPropertyRegistry r) {
            r.add("partner-gateway.backend-uri", auth::url);
            r.add("partner-gateway.security.issuer", () -> TestBackend.ISSUER);
            r.add("partner-gateway.security.jwk-set-uri", () -> "http://127.0.0.1:" + deadPort + "/oauth2/jwks");
        }

        @Autowired WebTestClient http;

        @Test
        void failsClosedWith503() {
            http.get().uri("/v2/products").header(HttpHeaders.AUTHORIZATION, "Bearer " + auth.token("partner-acme")).exchange()
                    .expectStatus().isEqualTo(503)
                    .expectHeader().exists(HttpHeaders.RETRY_AFTER)
                    .expectBody().jsonPath("$.errorCode").isEqualTo("SEC-503-001");
            assertThat(auth.seen("/v2/products")).isEmpty();
        }
    }
}

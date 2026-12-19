package com.example.partnergateway;

import com.example.partnergateway.TestBackend.Reply;
import com.example.partnergateway.config.GatewaySettings;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.net.URI;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * CORS for the developer portal's "Try it" console: only the configured origin, no credentials,
 * preflights answered at the edge without a token, and the headers partners need readable.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "management.server.port=0",
        "partner-gateway.cors-origins=https://developers.example.com",
})
class CorsTest {

    static final String PORTAL = "https://developers.example.com";
    static final TestBackend backend;

    static {
        try {
            backend = new TestBackend();
        } catch (Exception e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        r.add("partner-gateway.backend-uri", backend::url);
        r.add("partner-gateway.security.issuer", () -> TestBackend.ISSUER);
        r.add("partner-gateway.security.jwk-set-uri", () -> backend.url() + "/oauth2/jwks");
    }

    @AfterAll
    static void stop() {
        backend.close();
    }

    @Autowired WebTestClient http;

    @BeforeEach
    void reset() {
        backend.seen.clear();
        backend.script.clear();
    }

    @Test
    void preflightFromThePortalIsAnsweredAtTheEdgeWithoutAToken() {
        http.options().uri("/v2/products/p1")
                .header(HttpHeaders.ORIGIN, PORTAL)
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "PATCH")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "authorization, content-type, if-match")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, PORTAL)
                .expectHeader().value(HttpHeaders.ACCESS_CONTROL_ALLOW_METHODS, m -> assertThat(m).contains("PATCH"))
                .expectHeader().value(HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS, h -> assertThat(h.toLowerCase()).contains("if-match"))
                .expectHeader().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS);
        assertThat(backend.seen).isEmpty();
    }

    @Test
    void responsesToThePortalExposeTheHeadersPartnersNeed() {
        backend.script.put("/v2/products/p1", n -> new Reply(200, "{\"id\":\"p1\"}",
                Map.of("Content-Type", "application/json", "ETag", "\"3\""), java.time.Duration.ZERO));
        http.get().uri("/v2/products/p1")
                .header(HttpHeaders.ORIGIN, PORTAL)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + backend.token("partner-acme"))
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, PORTAL)
                .expectHeader().value(HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS,
                        h -> assertThat(h).contains("ETag", "X-Request-Id", "Location", "RateLimit", "Deprecation"))
                .expectHeader().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS);
    }

    @Test
    void edgeErrorsAreReadableByThePortalToo() {
        // Without CORS headers on a 401 the console could only say "network error".
        http.get().uri("/v2/products").header(HttpHeaders.ORIGIN, PORTAL).exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, PORTAL);
    }

    @Test
    void otherOriginsAreRefused() {
        http.options().uri("/v2/products")
                .header(HttpHeaders.ORIGIN, "https://evil.example")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                .exchange()
                .expectStatus().isForbidden()
                .expectHeader().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN);
        http.method(HttpMethod.GET).uri("/v2").header(HttpHeaders.ORIGIN, "https://evil.example").exchange()
                .expectHeader().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN);
        assertThat(backend.seen).isEmpty();
    }

    @Test
    void wildcardsAndPathsAreRejectedAtStartup() {
        for (String bad : List.of("*", "https://*.example.com", "https://developers.example.com/portal")) {
            assertThatThrownBy(() -> new GatewaySettings(URI.create("http://b"), "p", null, null, null, null,
                    List.of(), List.of(bad), null))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("cors-origins");
        }
    }
}

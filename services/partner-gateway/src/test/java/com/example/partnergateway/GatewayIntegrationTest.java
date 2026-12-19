package com.example.partnergateway;

import com.example.partnergateway.TestBackend.Reply;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The gateway end to end: real Netty server, real routing, real JWT validation against a JWKS,
 * and a stub backend that records what reached it. "Backend not called" is asserted wherever the
 * edge is supposed to answer by itself.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "management.server.port=0",
        "partner-gateway.timeouts.standard=800ms",
        "partner-gateway.body.max=1KB",
        "partner-gateway.body.upload=4KB",
        "resilience4j.circuitbreaker.instances.partner-api.minimum-number-of-calls=1000",
})
class GatewayIntegrationTest {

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

    String acme;

    @BeforeEach
    void reset() {
        backend.seen.clear();
        backend.script.clear();
        acme = "Bearer " + backend.token("partner-acme");
        http = http.mutate().responseTimeout(Duration.ofSeconds(10)).build();
    }

    // ----------------------------------------------------------------------------- relay

    @Test
    void authenticatedCallsAreRelayedWithTrustedForwardingHeaders() {
        backend.script.put("/v2/products/p1", n -> new Reply(200, "{\"id\":\"p1\"}",
                Map.of("Content-Type", "application/json", "ETag", "\"3\"", "Deprecation", "@1"), Duration.ZERO));

        http.get().uri("/v2/products/p1")
                .header(HttpHeaders.AUTHORIZATION, acme)
                .header("X-Forwarded-Host", "evil.example")        // forged by the client
                .header("X-Forwarded-For", "6.6.6.6")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals(HttpHeaders.ETAG, "\"3\"")
                .expectHeader().valueEquals("Deprecation", "@1")
                .expectHeader().exists("X-Request-Id")
                .expectBody().jsonPath("$.id").isEqualTo("p1");

        var seen = backend.seen("/v2/products/p1").get(0);
        assertThat(seen.header("Authorization")).isEqualTo(acme);      // token relayed: backend re-validates
        assertThat(seen.header("X-Forwarded-Host")).doesNotContain("evil.example");
        assertThat(seen.header("X-Forwarded-For")).doesNotContain("6.6.6.6").contains("127.0.0.1");
        assertThat(seen.header("X-Forwarded-Proto")).isEqualTo("http");
        assertThat(seen.header("X-Request-Id")).isNotBlank();
    }

    @Test
    void aSafeRequestIdIsKeptAndAnUnsafeOneReplaced() {
        http.get().uri("/v2/products").header(HttpHeaders.AUTHORIZATION, acme).header("X-Request-Id", "partner-req-0001")
                .exchange().expectHeader().valueEquals("X-Request-Id", "partner-req-0001");
        assertThat(backend.seen("/v2/products").get(0).header("X-Request-Id")).isEqualTo("partner-req-0001");

        String returned = http.get().uri("/v2/products").header(HttpHeaders.AUTHORIZATION, acme)
                .header("X-Request-Id", "bad id <script>\"x\"").exchange()
                .returnResult(String.class).getResponseHeaders().getFirst("X-Request-Id");
        assertThat(returned).matches("[0-9a-f-]{36}");
        assertThat(backend.seen("/v2/products").get(1).header("X-Request-Id")).isEqualTo(returned);
    }

    @Test
    void backendErrorsArePassedThroughUntouched() {
        backend.script.put("/v2/products/missing", n -> Reply.json(404, "{\"errorCode\":\"PRD-404-001\"}"));
        http.get().uri("/v2/products/missing").header(HttpHeaders.AUTHORIZATION, acme).exchange()
                .expectStatus().isNotFound()
                .expectBody().jsonPath("$.errorCode").isEqualTo("PRD-404-001");
    }

    @Test
    void publicEndpointsNeedNoToken() {
        http.get().uri("/v2").exchange().expectStatus().isOk();
        http.get().uri("/v3/api-docs/public-v2").exchange().expectStatus().isOk();
        assertThat(backend.seen).extracting(TestBackend.Seen::path).containsExactly("/v2", "/v3/api-docs/public-v2");
    }

    @Test
    void withNoOriginsConfiguredThereIsNoCors() {
        http.get().uri("/v2").header(HttpHeaders.ORIGIN, "https://developers.example.com").exchange()
                .expectStatus().isOk()
                .expectHeader().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN);
    }

    // ----------------------------------------------------------------------------- authentication

    @Test
    void noTokenIs401AtTheEdge() {
        http.get().uri("/v2/products").exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .expectHeader().valueEquals(HttpHeaders.WWW_AUTHENTICATE, "Bearer")
                .expectBody()
                .jsonPath("$.errorCode").isEqualTo("SEC-401-001")
                .jsonPath("$.traceId").isNotEmpty()
                .jsonPath("$.instance").isEqualTo("/v2/products");
        assertThat(backend.seen).isEmpty();
    }

    @Test
    void invalidTokensAre401AtTheEdge() throws Exception {
        var other = new RSAKeyGenerator(2048).keyID("test").generate();         // same kid, wrong key
        Map<String, String> tokens = Map.of(
                "expired", backend.token("partner-acme", TestBackend.ISSUER, "partner-api", Instant.now().minusSeconds(120), backend.key()),
                "unknown issuer", backend.token("partner-acme", "http://evil", "partner-api", Instant.now().plusSeconds(300), backend.key()),
                "audience", backend.token("partner-acme", TestBackend.ISSUER, "orders-service", Instant.now().plusSeconds(300), backend.key()),
                "forged signature", backend.token("partner-acme", TestBackend.ISSUER, "partner-api", Instant.now().plusSeconds(300), other),
                "garbage", "not.a.jwt");
        Map<String, String> details = Map.of(
                "expired", "The token has expired",
                "unknown issuer", "The token was issued by an unknown issuer",
                "audience", "The token is not meant for this API (audience)",
                "forged signature", "The bearer token is not valid",
                "garbage", "The bearer token is not valid");
        tokens.forEach((why, token) -> http.get().uri("/v2/products").header(HttpHeaders.AUTHORIZATION, "Bearer " + token).exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().valueEquals(HttpHeaders.WWW_AUTHENTICATE, "Bearer error=\"invalid_token\"")
                .expectBody()
                .jsonPath("$.errorCode").isEqualTo("SEC-401-002")
                .jsonPath("$.detail").isEqualTo(details.get(why)));
        assertThat(backend.seen).isEmpty();
    }

    // ----------------------------------------------------------------------------- surface

    @Test
    void unexposedAndUnknownPathsAre404EvenWithAToken() {
        for (String path : new String[]{"/internal/v1/products/deleted", "/actuator/health", "/actuator/prometheus", "/v3/api-docs", "/nope"}) {
            http.get().uri(path).header(HttpHeaders.AUTHORIZATION, acme).exchange()
                    .expectStatus().isNotFound()
                    .expectBody().jsonPath("$.errorCode").isEqualTo("GEN-404-001");
            http.get().uri(path).exchange().expectStatus().isNotFound();          // and anonymously: 404, not 401
        }
        assertThat(backend.seen).isEmpty();
    }

    @Test
    void oversizedBodiesAre413BeforeAuthenticationAndUploadsGetMore() {
        byte[] twoKb = new byte[2048];
        http.post().uri("/v1/orders").contentType(MediaType.APPLICATION_JSON).bodyValue(twoKb).exchange()
                .expectStatus().isEqualTo(413)
                .expectBody().jsonPath("$.errorCode").isEqualTo("GEN-413-001");
        http.post().uri("/v1/products/imports").header(HttpHeaders.AUTHORIZATION, acme)
                .contentType(MediaType.APPLICATION_OCTET_STREAM).bodyValue(twoKb).exchange()
                .expectStatus().isOk();
        http.post().uri("/v1/products/imports").header(HttpHeaders.AUTHORIZATION, acme)
                .contentType(MediaType.APPLICATION_OCTET_STREAM).bodyValue(new byte[5000]).exchange()
                .expectStatus().isEqualTo(413);
        assertThat(backend.seen).extracting(TestBackend.Seen::path).containsExactly("/v1/products/imports");
    }

    // ----------------------------------------------------------------------------- resilience

    @Test
    void readsAreRetriedOnceOn503() {
        backend.script.put("/v2/products/flaky", n -> n == 1 ? Reply.json(503, "{\"errorCode\":\"X\"}") : Reply.json(200, "{\"ok\":true}"));
        http.get().uri("/v2/products/flaky").header(HttpHeaders.AUTHORIZATION, acme).exchange().expectStatus().isOk();
        assertThat(backend.seen("/v2/products/flaky")).hasSize(2);
    }

    @Test
    void writesAreNeverRetriedByTheGateway() {
        backend.script.put("/v1/orders", n -> Reply.json(503, "{\"errorCode\":\"SEC-503-001\"}"));
        http.post().uri("/v1/orders").header(HttpHeaders.AUTHORIZATION, acme).header("Idempotency-Key", "k-12345678")
                .contentType(MediaType.APPLICATION_JSON).bodyValue("{}").exchange()
                .expectStatus().isEqualTo(503)
                .expectBody().jsonPath("$.errorCode").isEqualTo("SEC-503-001");         // the backend's own problem
        assertThat(backend.seen("/v1/orders")).hasSize(1);
    }

    @Test
    void a500IsNotRetried() {
        backend.script.put("/v2/products/bug", n -> Reply.json(500, "{\"errorCode\":\"GEN-500-001\"}"));
        http.get().uri("/v2/products/bug").header(HttpHeaders.AUTHORIZATION, acme).exchange().expectStatus().isEqualTo(500);
        assertThat(backend.seen("/v2/products/bug")).hasSize(1);
    }

    @Test
    void aSlowBackendIs504() {
        backend.script.put("/v1/orders/slow", n -> new Reply(200, "{}", Map.of("Content-Type", "application/json"), Duration.ofSeconds(3)));
        http.get().uri("/v1/orders/slow").header(HttpHeaders.AUTHORIZATION, acme).exchange()
                .expectStatus().isEqualTo(504)
                .expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .expectBody().jsonPath("$.errorCode").isEqualTo("GEN-504-001");
    }
}

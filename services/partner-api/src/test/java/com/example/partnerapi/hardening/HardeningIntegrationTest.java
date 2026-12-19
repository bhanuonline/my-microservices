package com.example.partnerapi.hardening;

import com.example.partnerapi.support.TestTokens;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * OWASP API Top 10 controls verified against a <b>real Tomcat</b> (not MockMvc), because several
 * of them (TRACE, header size, chunked bodies) live in the connector, below Spring MVC.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestTokens.class)
class HardeningIntegrationTest {

    @LocalServerPort int port;

    private final HttpClient http = HttpClient.newHttpClient();

    private HttpRequest.Builder req(String path) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
    }

    private HttpResponse<String> send(HttpRequest r) throws Exception {
        return http.send(r, HttpResponse.BodyHandlers.ofString());
    }

    private static String token(String scopes) {
        return "Bearer " + TestTokens.partner(TestTokens.ACME, scopes);
    }

    @Test
    void apiResponsesCarrySecurityHeaders() throws Exception {
        HttpResponse<String> r = send(req("/v1/products").header("Authorization", token("products.read")).GET().build());
        assertThat(r.statusCode()).isEqualTo(200);
        var h = r.headers();
        assertThat(h.firstValue("Content-Security-Policy")).hasValue("default-src 'none'; frame-ancestors 'none'");
        assertThat(h.firstValue("X-Content-Type-Options")).hasValue("nosniff");
        assertThat(h.firstValue("X-Frame-Options")).hasValue("DENY");
        assertThat(h.firstValue("Referrer-Policy")).hasValue("no-referrer");
        assertThat(h.firstValue("Cross-Origin-Resource-Policy")).hasValue("same-origin");
        assertThat(h.firstValue("Server")).isEmpty();                  // no product/version banner
        assertThat(h.firstValue("X-Powered-By")).isEmpty();
    }

    @Test
    void errorResponsesAreNotCacheable() throws Exception {
        HttpResponse<String> r = send(req("/v1/products").GET().build());
        assertThat(r.statusCode()).isEqualTo(401);
        assertThat(r.headers().firstValue("Cache-Control").orElse("")).contains("no-store");
        assertThat(r.body()).doesNotContain("Exception").doesNotContain("at com.");
    }

    @Test
    void traceIsDisabled() throws Exception {
        HttpResponse<String> r = send(req("/v1").header("Authorization", token("products.read"))
                .method("TRACE", HttpRequest.BodyPublishers.noBody()).build());
        // Tomcat refuses TRACE in the connector (400 + Allow without TRACE) before any filter runs.
        assertThat(r.statusCode()).isIn(400, 405);
        assertThat(r.headers().firstValue("Allow").orElse("")).doesNotContain("TRACE");
        assertThat(r.body()).doesNotContain("Bearer");                // no echo of credentials (XST)
    }

    @Test
    void oversizedDeclaredBodyIsRefusedBeforeAuthentication() throws Exception {
        byte[] body = new byte[1024 * 1024 + 1];
        HttpResponse<String> r = send(req("/v1/products").header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofByteArray(body)).build());          // no token at all
        assertThat(r.statusCode()).isEqualTo(413);
        assertThat(r.headers().firstValue("Content-Type")).hasValue("application/problem+json");
        assertThat(r.body()).contains("GEN-413-001");
    }

    @Test
    void oversizedChunkedBodyIsCutOffWhileReading() throws Exception {
        // Many small strings: under every per-value parser limit, over the 1 MB body limit.
        String chunk = "\"" + "A".repeat(1000) + "\",";
        String big = "{\"name\":[" + chunk.repeat(1100) + "\"end\"]}";
        HttpResponse<String> r = send(req("/v1/products/" + java.util.UUID.randomUUID())
                .header("Authorization", token("products.write"))
                .header("Content-Type", "application/merge-patch+json").header("If-Match", "\"0\"")
                .method("PATCH",
                        HttpRequest.BodyPublishers.ofInputStream(                // no Content-Length → chunked
                        () -> new ByteArrayInputStream(big.getBytes(StandardCharsets.UTF_8)))).build());
        assertThat(r.statusCode()).isEqualTo(413);
        assertThat(r.body()).contains("GEN-413-001");
    }

    @Test
    void deeplyNestedJsonIsRejected() throws Exception {
        // A merge patch is parsed as a free-form tree, so the depth limit is what stops it.
        String deep = "{\"name\":" + "[".repeat(200) + "]".repeat(200) + "}";
        HttpResponse<String> r = send(req("/v1/products/" + java.util.UUID.randomUUID())
                .header("Authorization", token("products.write")).header("If-Match", "\"0\"")
                .header("Content-Type", "application/merge-patch+json")
                .method("PATCH", HttpRequest.BodyPublishers.ofString(deep)).build());
        assertThat(r.statusCode()).isEqualTo(400);
        assertThat(r.body()).contains("GEN-400-001").contains("nesting depth");
    }

    @Test
    void longJsonStringsAreRejected() throws Exception {
        String body = "{\"sku\":\"" + "A".repeat(200_000) + "\"}";
        HttpResponse<String> r = send(req("/v1/products").header("Authorization", token("products.write"))
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body)).build());
        assertThat(r.statusCode()).isEqualTo(400);
        assertThat(r.body()).contains("JSON limits");
    }

    @Test
    void tokensAreNeverAcceptedInTheQueryString() throws Exception {
        String jwt = token("products.read").substring("Bearer ".length());
        HttpResponse<String> r = send(req("/v1/products?access_token=" + jwt).GET().build());
        assertThat(r.statusCode()).isIn(400, 401);   // URLs end up in logs, proxies and browser history
    }

    @Test
    void hugeHeadersAreRejectedByTheConnector() throws Exception {
        HttpResponse<String> r = send(req("/v1").header("X-Junk", "x".repeat(20_000)).GET().build());
        assertThat(r.statusCode()).isEqualTo(400);
    }

    @Test
    void crossOriginBrowserCallsGetNoCorsGrant() throws Exception {
        HttpResponse<String> r = send(req("/v1/products").header("Origin", "https://evil.example")
                .header("Access-Control-Request-Method", "GET")
                .method("OPTIONS", HttpRequest.BodyPublishers.noBody()).build());
        assertThat(r.headers().firstValue("Access-Control-Allow-Origin")).isEmpty();
    }
}

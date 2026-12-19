package com.example.partnerapi.api.v1;

import com.example.partnerapi.job.JobWorker;
import com.example.partnerapi.support.TestTokens;
import com.example.partnerapi.webhook.WebhookDispatcher;
import com.example.partnerapi.webhook.WebhookSignature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Webhooks end to end: subscription API, transactional outbox, signed delivery to a real local
 * HTTP receiver, retries, circuit breaking, secret rotation and the delivery log. Each test uses
 * its own partner so subscriptions and quotas don't interfere.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestTokens.class)
class WebhooksApiIntegrationTest {

    /** A request the receiver got. */
    record Received(Map<String, List<String>> headers, String body) {
        String header(String name) {
            return headers.entrySet().stream().filter(e -> e.getKey().equalsIgnoreCase(name))
                    .map(e -> e.getValue().get(0)).findFirst().orElse(null);
        }

        JsonNode json(ObjectMapper m) throws Exception {
            return m.readTree(body);
        }
    }

    static HttpServer receiver;
    static final List<Received> received = new CopyOnWriteArrayList<>();
    static final ConcurrentLinkedDeque<Integer> replies = new ConcurrentLinkedDeque<>();
    static String hookUrl;

    @BeforeAll
    static void startReceiver() throws Exception {
        receiver = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        receiver.createContext("/hook", ex -> {
            received.add(new Received(Map.copyOf(ex.getRequestHeaders()),
                    new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
            Integer code = replies.poll();
            byte[] out = ("{\"ok\":" + (code == null || code < 300) + "}").getBytes();
            ex.sendResponseHeaders(code == null ? 200 : code, out.length);
            ex.getResponseBody().write(out);
            ex.close();
        });
        receiver.start();
        hookUrl = "http://127.0.0.1:" + receiver.getAddress().getPort() + "/hook";
    }

    @AfterAll
    static void stopReceiver() {
        receiver.stop(0);
    }

    @BeforeEach
    void reset() {
        received.clear();
        replies.clear();
        dispatcher.drain();      // flush anything left by an earlier test
        received.clear();
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired WebhookDispatcher dispatcher;
    @Autowired JobWorker jobs;
    @Autowired JdbcTemplate jdbc;

    // ------------------------------------------------------------------ helpers

    /** A fresh partner with every scope. */
    private static String partner() {
        return "Bearer " + TestTokens.partner("wh-" + UUID.randomUUID().toString().substring(0, 8),
                "products.read products.write orders.read orders.write webhooks.manage");
    }

    private ResultActions as(String token, MockHttpServletRequestBuilder req) throws Exception {
        return mvc.perform(req.header(HttpHeaders.AUTHORIZATION, token));
    }

    private JsonNode body(MvcResult r) throws Exception {
        return json.readTree(r.getResponse().getContentAsString());
    }

    private JsonNode subscribe(String token, String... events) throws Exception {
        String list = String.join(",", java.util.Arrays.stream(events).map(e -> "\"" + e + "\"").toList());
        return body(as(token, post("/v1/webhooks").contentType(MediaType.APPLICATION_JSON)
                .content("{\"url\":\"%s\",\"events\":[%s],\"description\":\"test\"}".formatted(hookUrl, list)))
                .andExpect(status().isCreated()).andReturn());
    }

    private String product(String token, int stock) throws Exception {
        return body(as(token, post("/v1/products").contentType(MediaType.APPLICATION_JSON).content("""
                {"sku":"W-%s","name":"Hooked","category":"TOOLS","price":{"amount":"5.00","currency":"INR"},
                 "stockQuantity":%d,"status":"ACTIVE"}""".formatted(UUID.randomUUID().toString().substring(0, 8).toUpperCase(), stock)))
                .andExpect(status().isCreated()).andReturn()).get("id").asText();
    }

    private ResultActions placeOrder(String token, String productId, int qty) throws Exception {
        return as(token, post("/v1/orders").header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"shippingAddress":{"recipient":"A","line1":"B","city":"C","postalCode":"560001","country":"IN"},
                         "items":[{"productId":"%s","quantity":%d}]}""".formatted(productId, qty)));
    }

    private JsonNode deliveries(String token, JsonNode hook) throws Exception {
        return body(as(token, get("/v1/webhooks/" + hook.get("id").asText() + "/deliveries"))
                .andExpect(status().isOk()).andReturn()).get("data");
    }

    private void makeDue(JsonNode hook) {
        jdbc.update("""
                update webhook_delivery set next_attempt_at = ? where subscription_id =
                  (select id from webhook_subscription where public_id = ?)""",
                java.sql.Timestamp.from(Instant.now().minusSeconds(1)), hook.get("id").asText());
    }

    // ------------------------------------------------------------------ tests

    @Test
    void secretIsReturnedOnceAndStoredEncrypted() throws Exception {
        String token = partner();
        MvcResult r = as(token, post("/v1/webhooks").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"%s\",\"events\":[\"order.placed\"]}".formatted(hookUrl)))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.LOCATION, startsWith("http://localhost/v1/webhooks/")))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.secret").value(startsWith("whsec_")))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.events[0]").value("order.placed"))
                .andReturn();
        JsonNode hook = body(r);
        as(token, get("/v1/webhooks/" + hook.get("id").asText()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.secret").doesNotExist())
                .andExpect(header().string(HttpHeaders.ETAG, "\"0\""));
        String stored = jdbc.queryForObject("select secret_enc from webhook_subscription where public_id = ?",
                String.class, hook.get("id").asText());
        assertThat(stored).startsWith("v1:").doesNotContain(hook.get("secret").asText().substring(6));
    }

    @Test
    void registrationIsValidated() throws Exception {
        String token = partner();
        as(token, post("/v1/webhooks").contentType(MediaType.APPLICATION_JSON)
                .content("{\"url\":\"ftp://example.com/x\",\"events\":[\"order.placed\"]}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("WHK-422-001"))
                .andExpect(jsonPath("$.errors[0].field").value("url"));
        as(token, post("/v1/webhooks").contentType(MediaType.APPLICATION_JSON)
                .content("{\"url\":\"%s\",\"events\":[\"order.exploded\"]}".formatted(hookUrl)))
                .andExpect(status().isBadRequest());
        as(token, post("/v1/webhooks").contentType(MediaType.APPLICATION_JSON)
                .content("{\"url\":\"%s\",\"events\":[\"webhook.ping\"]}".formatted(hookUrl)))
                .andExpect(status().isUnprocessableEntity());
        as(token, post("/v1/webhooks").contentType(MediaType.APPLICATION_JSON)
                .content("{\"url\":\"%s\",\"events\":[]}".formatted(hookUrl)))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void orderEventsAreSignedDeliveredAndLogged() throws Exception {
        String token = partner();
        JsonNode hook = subscribe(token, "order.placed", "order.shipped");
        String secret = hook.get("secret").asText();
        String orderId = body(placeOrder(token, product(token, 5), 1).andExpect(status().isCreated()).andReturn()).get("id").asText();

        assertThat(dispatcher.drain()).isEqualTo(1);
        Received got = received.get(0);
        JsonNode event = got.json(json);
        assertThat(event.get("type").asText()).isEqualTo("order.placed");
        assertThat(event.get("apiVersion").asText()).isEqualTo("v1");
        assertThat(event.at("/data/object/id").asText()).isEqualTo(orderId);
        assertThat(got.header("webhook-id")).isEqualTo(event.get("id").asText());
        assertThat(got.header("Content-Type")).isEqualTo("application/json");
        assertThat(WebhookSignature.verify(secret, got.header("webhook-id"), got.header("webhook-timestamp"),
                got.header("webhook-signature"), got.body(), Duration.ofMinutes(5), Instant.now())).isTrue();

        JsonNode log = deliveries(token, hook);
        assertThat(log.get(0).get("status").asText()).isEqualTo("DELIVERED");
        assertThat(log.get(0).at("/attempts/0/statusCode").asInt()).isEqualTo(200);
        assertThat(log.get(0).at("/attempts/0/responseExcerpt").asText()).isEqualTo("{\"ok\":true}");

        as(token, post("/v1/orders/" + orderId + "/ship").contentType(MediaType.APPLICATION_JSON)
                .content("{\"carrier\":\"X\",\"trackingNumber\":\"TRACK1234\"}")).andExpect(status().isOk());
        as(token, post("/v1/orders/" + orderId + "/deliver")).andExpect(status().isOk());   // not subscribed
        dispatcher.drain();
        assertThat(received).hasSize(2);
        assertThat(received.get(1).json(json).get("type").asText()).isEqualTo("order.shipped");
    }

    @Test
    void rolledBackChangesEmitNothing() throws Exception {
        String token = partner();
        JsonNode hook = subscribe(token, "order.placed");
        placeOrder(token, product(token, 1), 5).andExpect(status().isUnprocessableEntity());   // insufficient stock
        assertThat(dispatcher.drain()).isZero();
        assertThat(deliveries(token, hook)).isEmpty();
    }

    @Test
    void failuresAreRetriedWithBackoffUnderTheSameEventId() throws Exception {
        String token = partner();
        JsonNode hook = subscribe(token, "order.placed");
        placeOrder(token, product(token, 5), 1).andExpect(status().isCreated());
        replies.add(500);
        dispatcher.drain();
        JsonNode d = deliveries(token, hook).get(0);
        assertThat(d.get("status").asText()).isEqualTo("PENDING");
        assertThat(d.get("attemptCount").asInt()).isEqualTo(1);
        assertThat(d.get("lastStatusCode").asInt()).isEqualTo(500);
        assertThat(Instant.parse(d.get("nextAttemptAt").asText())).isAfter(Instant.now().plusSeconds(5));  // 10 s ±20%

        assertThat(dispatcher.drain()).isZero();            // not due yet
        makeDue(hook);
        dispatcher.drain();
        d = deliveries(token, hook).get(0);
        assertThat(d.get("status").asText()).isEqualTo("DELIVERED");
        assertThat(d.get("attemptCount").asInt()).isEqualTo(2);
        assertThat(received).hasSize(2);
        assertThat(received.get(0).header("webhook-id")).isEqualTo(received.get(1).header("webhook-id"));
        assertThat(received.get(0).header("webhook-timestamp")).isNotNull();
    }

    @Test
    void exhaustedDeliveriesFailAndCanBeRedelivered() throws Exception {
        String token = partner();
        JsonNode hook = subscribe(token, "order.placed");
        placeOrder(token, product(token, 5), 1).andExpect(status().isCreated());
        jdbc.update("update webhook_delivery set attempt_count = 8 where subscription_id = (select id from webhook_subscription where public_id = ?)",
                hook.get("id").asText());
        replies.add(503);
        dispatcher.drain();
        JsonNode d = deliveries(token, hook).get(0);
        assertThat(d.get("status").asText()).isEqualTo("FAILED");
        assertThat(d.get("attemptCount").asInt()).isEqualTo(9);

        String path = "/v1/webhooks/" + hook.get("id").asText() + "/deliveries/" + d.get("id").asText();
        as(token, post(path + "/redeliver"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.attemptCount").value(0));
        dispatcher.drain();
        as(token, get(path))
                .andExpect(jsonPath("$.status").value("DELIVERED"))
                .andExpect(jsonPath("$.payload.type").value("order.placed"))
                .andExpect(jsonPath("$.attempts.length()").value(2));
    }

    @Test
    void goneEndpointDisablesTheWebhookUntilReEnabled() throws Exception {
        String token = partner();
        JsonNode hook = subscribe(token, "order.placed");
        String self = "/v1/webhooks/" + hook.get("id").asText();
        placeOrder(token, product(token, 5), 1).andExpect(status().isCreated());
        replies.add(410);
        dispatcher.drain();
        MvcResult r = as(token, get(self))
                .andExpect(jsonPath("$.status").value("DISABLED"))
                .andExpect(jsonPath("$.disabledReason").value("Endpoint answered 410 Gone"))
                .andReturn();
        as(token, post(self + "/ping")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("WHK-409-001"));

        makeDue(hook);
        assertThat(dispatcher.drain()).isZero();            // paused while disabled
        as(token, patch(self).header(HttpHeaders.IF_MATCH, r.getResponse().getHeader(HttpHeaders.ETAG))
                        .contentType("application/merge-patch+json").content("{\"enabled\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"));
        assertThat(dispatcher.drain()).isEqualTo(1);        // the pending event resumes
        assertThat(deliveries(token, hook).get(0).get("status").asText()).isEqualTo("DELIVERED");
    }

    @Test
    void failureStreakTripsTheCircuitBreaker() throws Exception {
        String token = partner();
        JsonNode hook = subscribe(token, "order.placed");
        jdbc.update("update webhook_subscription set consecutive_failures = 49 where public_id = ?", hook.get("id").asText());
        placeOrder(token, product(token, 5), 1).andExpect(status().isCreated());
        replies.add(500);
        dispatcher.drain();
        as(token, get("/v1/webhooks/" + hook.get("id").asText()))
                .andExpect(jsonPath("$.status").value("DISABLED"))
                .andExpect(jsonPath("$.disabledReason").value("Disabled after 50 consecutive failed attempts"));
    }

    @Test
    void rotationSignsWithBothSecretsDuringOverlap() throws Exception {
        String token = partner();
        JsonNode hook = subscribe(token, "order.placed");
        String oldSecret = hook.get("secret").asText();
        String self = "/v1/webhooks/" + hook.get("id").asText();
        JsonNode rotated = body(as(token, post(self + "/rotate-secret"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.previousSecretExpiresAt").exists())
                .andReturn());
        String newSecret = rotated.get("secret").asText();
        assertThat(newSecret).isNotEqualTo(oldSecret);

        as(token, post(self + "/ping")).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.eventType").value("webhook.ping"));
        dispatcher.drain();
        Received got = received.get(0);
        assertThat(got.header("webhook-signature").split(" ")).hasSize(2);
        for (String s : List.of(oldSecret, newSecret)) {
            assertThat(WebhookSignature.verify(s, got.header("webhook-id"), got.header("webhook-timestamp"),
                    got.header("webhook-signature"), got.body(), Duration.ofMinutes(5), Instant.now())).isTrue();
        }
    }

    @Test
    void patchAndDeleteFollowTheConcurrencyRules() throws Exception {
        String token = partner();
        JsonNode hook = subscribe(token, "order.placed");
        String self = "/v1/webhooks/" + hook.get("id").asText();
        as(token, patch(self).contentType("application/merge-patch+json").content("{\"description\":\"x\"}"))
                .andExpect(status().isPreconditionRequired());
        as(token, patch(self).header(HttpHeaders.IF_MATCH, "\"0\"").contentType("application/merge-patch+json")
                        .content("{\"secret\":\"mine\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("GEN-400-002"));
        as(token, patch(self).header(HttpHeaders.IF_MATCH, "\"0\"").contentType("application/merge-patch+json")
                        .content("{\"events\":[\"order.cancelled\",\"job.completed\"],\"description\":null}"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ETAG, "\"1\""))
                .andExpect(jsonPath("$.events.length()").value(2))
                .andExpect(jsonPath("$.description").doesNotExist());
        as(token, delete(self).header(HttpHeaders.IF_MATCH, "\"0\"")).andExpect(status().isPreconditionFailed());
        as(token, delete(self).header(HttpHeaders.IF_MATCH, "\"1\"")).andExpect(status().isNoContent());
        as(token, get(self + "/deliveries")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("WHK-404-001"));
    }

    @Test
    void jobCompletionIsPushed() throws Exception {
        String token = partner();
        subscribe(token, "job.completed");
        String csv = "sku,name,category,price_amount,price_currency,stock_quantity\nJC-1,Pushed,TOOLS,1.00,INR,1\n";
        as(token, multipart("/v1/products/imports")
                .file(new MockMultipartFile("file", "p.csv", "text/csv", csv.getBytes(StandardCharsets.UTF_8))))
                .andExpect(status().isAccepted());
        jobs.drain();
        dispatcher.drain();
        JsonNode event = received.stream().map(r -> {
            try {
                return r.json(json);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }).filter(e -> e.get("type").asText().equals("job.completed")).findFirst().orElseThrow();
        assertThat(event.at("/data/object/status").asText()).isEqualTo("SUCCEEDED");
        assertThat(event.at("/data/object/result/created").asInt()).isEqualTo(1);
    }

    @Test
    void webhooksAreScopedAndLimitedPerPartner() throws Exception {
        String token = partner();
        JsonNode hook = subscribe(token, "order.placed");
        as(partner(), get("/v1/webhooks/" + hook.get("id").asText())).andExpect(status().isNotFound());
        for (int i = 1; i < 10; i++) {
            subscribe(token, "order.placed");
        }
        as(token, get("/v1/webhooks")).andExpect(jsonPath("$.data.length()").value(10));
        as(token, post("/v1/webhooks").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"%s\",\"events\":[\"order.placed\"]}".formatted(hookUrl)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("WHK-422-002"));
        as("Bearer " + TestTokens.partner(TestTokens.ACME, "orders.read"), get("/v1/webhooks"))
                .andExpect(status().isForbidden());
    }
}

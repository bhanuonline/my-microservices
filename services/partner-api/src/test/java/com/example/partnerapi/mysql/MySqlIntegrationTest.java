package com.example.partnerapi.mysql;

import com.example.partnerapi.job.JobWorker;
import com.example.partnerapi.support.TestTokens;
import com.example.partnerapi.webhook.WebhookDispatcher;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The same application against <b>real MySQL 8</b> (Testcontainers), for what H2's MySQL mode
 * cannot prove:
 * <ul>
 *   <li>every Flyway migration runs on MySQL and Hibernate's {@code validate} accepts the result;</li>
 *   <li>{@code SELECT … FOR UPDATE} on InnoDB really serialises stock reservation;</li>
 *   <li>{@code DATETIME(6)} keeps the microseconds that keyset cursors compare;</li>
 *   <li>LONGTEXT columns (idempotency replay, webhook payloads) round-trip;</li>
 *   <li>the compare-and-set claims of the job queue and webhook outbox work under MySQL's
 *       isolation level (REPEATABLE READ).</li>
 * </ul>
 * Skipped automatically when no Docker daemon is available.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestTokens.class)
@Testcontainers(disabledWithoutDocker = true)
class MySqlIntegrationTest {

    @Container
    @ServiceConnection
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0")
            .withDatabaseName("partnerdb")
            .withCommand("--character-set-server=utf8mb4", "--collation-server=utf8mb4_0900_ai_ci");

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired JobWorker jobs;
    @Autowired WebhookDispatcher webhooks;

    private static final String TOKEN = "Bearer " + TestTokens.partner("partner-mysql",
            "products.read products.write orders.read orders.write reports.read webhooks.manage");

    private ResultActions call(MockHttpServletRequestBuilder req) throws Exception {
        return mvc.perform(req.header("Authorization", TOKEN));
    }

    private JsonNode body(MvcResult r) throws Exception {
        return json.readTree(r.getResponse().getContentAsString());
    }

    private String product(int stock) throws Exception {
        return body(call(post("/v1/products").contentType(MediaType.APPLICATION_JSON).content("""
                {"sku":"M-%s","name":"Größe ✓ 日本","category":"TOOLS","price":{"amount":"9.99","currency":"INR"},
                 "stockQuantity":%d,"status":"ACTIVE"}""".formatted(UUID.randomUUID().toString().substring(0, 8).toUpperCase(), stock)))
                .andExpect(status().isCreated()).andReturn()).get("id").asText();
    }

    private MockHttpServletRequestBuilder order(String productId, String key) {
        return post("/v1/orders").header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content("""
                {"shippingAddress":{"recipient":"A","line1":"B","city":"C","postalCode":"560001","country":"IN"},
                 "items":[{"productId":"%s","quantity":1}]}""".formatted(productId));
    }

    @Test
    void migrationsApplyAndSchemaValidates() {
        Integer applied = jdbc.queryForObject("select count(*) from flyway_schema_history where success = 1", Integer.class);
        assertThat(applied).isGreaterThanOrEqualTo(7);
        assertThat(jdbc.queryForObject("select version()", String.class)).startsWith("8.");
    }

    @Test
    void unicodeSurvivesTheRoundTrip() throws Exception {
        String id = product(1);
        call(get("/v1/products/" + id)).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                .jsonPath("$.name").value("Größe ✓ 日本"));
    }

    @Test
    void rowLocksPreventOversellingUnderConcurrency() throws Exception {
        String productId = product(5);
        int threads = 12;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            results.add(pool.submit(() -> {
                start.await();
                return call(order(productId, UUID.randomUUID().toString())).andReturn().getResponse().getStatus();
            }));
        }
        start.countDown();
        List<Integer> codes = new ArrayList<>();
        for (Future<Integer> f : results) {
            codes.add(f.get());
        }
        pool.shutdown();
        assertThat(codes).filteredOn(c -> c == 201).hasSize(5);
        assertThat(codes).filteredOn(c -> c == 422).hasSize(threads - 5);
        call(get("/v1/products/" + productId))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.stockQuantity").value(0));
    }

    @Test
    void idempotentReplayReturnsTheStoredResponse() throws Exception {
        String productId = product(3);
        String key = UUID.randomUUID().toString();
        String first = call(order(productId, key)).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        call(order(productId, key))
                .andExpect(status().isCreated())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(r -> assertThat(r.getResponse().getContentAsString()).isEqualTo(first));
    }

    @Test
    void cursorPagingKeepsMicrosecondOrdering() throws Exception {
        String productId = product(10);
        for (int i = 0; i < 5; i++) {
            call(order(productId, UUID.randomUUID().toString())).andExpect(status().isCreated());
        }
        List<String> seen = new ArrayList<>();
        String next = "/v1/orders?limit=2";
        while (next != null) {
            JsonNode page = body(call(get(next)).andExpect(status().isOk()).andReturn());
            page.get("data").forEach(o -> seen.add(o.get("id").asText()));
            JsonNode cursor = page.at("/page/nextCursor");
            next = cursor.isMissingNode() || cursor.isNull() ? null : "/v1/orders?limit=2&cursor=" + cursor.asText();
        }
        assertThat(seen).hasSize(5).doesNotHaveDuplicates();
    }

    @Test
    void jobQueueAndOutboxWorkOnInnoDb() throws Exception {
        call(post("/v1/webhooks").contentType(MediaType.APPLICATION_JSON)
                .content("{\"url\":\"http://127.0.0.1:9/unreachable\",\"events\":[\"job.completed\"]}"))
                .andExpect(status().isCreated());
        String body = "{\"createdFrom\":\"%s\",\"createdTo\":\"%s\"}".formatted(Instant.now().minusSeconds(3600), Instant.now());
        String location = call(post("/v1/reports").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isAccepted()).andReturn().getResponse().getHeader("Location");
        jobs.drain();
        call(get(location)).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                .jsonPath("$.status").value("SUCCEEDED"));
        webhooks.drain();                                   // connection refused → retry scheduled
        Integer pending = jdbc.queryForObject("""
                select count(*) from webhook_delivery where event_type = 'JOB_COMPLETED'
                   and status = 'PENDING' and attempt_count = 1 and length(payload) > 100""", Integer.class);
        assertThat(pending).isEqualTo(1);
    }
}

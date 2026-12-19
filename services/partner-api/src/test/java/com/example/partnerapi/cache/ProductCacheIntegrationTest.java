package com.example.partnerapi.cache;

import com.example.partnerapi.api.dto.ProductResponse;
import com.example.partnerapi.redis.RedisGuard;
import com.example.partnerapi.service.Versioned;
import com.example.partnerapi.support.RedisTestServer;
import com.example.partnerapi.support.TestTokens;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.Base64;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The product cache through the real API, with Redis on (in-process server).
 * <p>
 * To prove a response came <i>from the cache</i>, some tests change the row behind the
 * application's back (plain JDBC, no entity listener): a cached read still shows the old value.
 * Every change made through the application must be visible immediately.
 */
@SpringBootTest(properties = "partner-api.redis.enabled=true")
@AutoConfigureMockMvc
@Import(TestTokens.class)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class ProductCacheIntegrationTest {

    static final RedisTestServer REDIS = new RedisTestServer().start();
    static final String PARTNER = "cache-" + UUID.randomUUID().toString().substring(0, 8);
    static final String OTHER = "cache-other-" + UUID.randomUUID().toString().substring(0, 6);

    @DynamicPropertySource
    static void redis(DynamicPropertyRegistry r) {
        r.add("spring.data.redis.host", () -> "127.0.0.1");
        r.add("spring.data.redis.port", REDIS::port);
    }

    @AfterAll
    static void stopRedis() {
        if (REDIS.isRunning()) {
            REDIS.stop();
        }
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired StringRedisTemplate redis;
    @Autowired ProductCache cache;
    @Autowired RedisGuard guard;

    private static String token(String partner) {
        return "Bearer " + TestTokens.partner(partner, "products.read products.write orders.read orders.write");
    }

    private MvcResult as(String partner, MockHttpServletRequestBuilder req, int expected) throws Exception {
        return mvc.perform(req.header(HttpHeaders.AUTHORIZATION, token(partner))).andExpect(status().is(expected)).andReturn();
    }

    private String create(int stock) throws Exception {
        MvcResult r = as(PARTNER, post("/v1/products").contentType(MediaType.APPLICATION_JSON).content("""
                {"sku":"C-%s","name":"Cached","category":"TOOLS","price":{"amount":"9.90","currency":"INR"},
                 "stockQuantity":%d,"status":"ACTIVE"}""".formatted(UUID.randomUUID().toString().substring(0, 8).toUpperCase(), stock)), 201);
        return json.readTree(r.getResponse().getContentAsString()).get("id").asText();
    }

    private MvcResult read(String id) throws Exception {
        return as(PARTNER, get("/v1/products/" + id), 200);
    }

    private JsonNode body(MvcResult r) throws Exception {
        return json.readTree(r.getResponse().getContentAsString());
    }

    private String entry(String id) {
        return redis.opsForValue().get("partner-api:product:" + id);
    }

    /** Changes the row without the application knowing: only a cache miss would see it. */
    private void renameBehindTheBack(String id, String name) {
        jdbc.update("update product set name = ? where public_id = ?", name, id);
    }

    @Test
    @Order(1)
    @DisplayName("second read is served from Redis, byte-identical, same ETag; conditional GET still works")
    void readThrough() throws Exception {
        String id = create(5);
        MvcResult first = read(id);
        assertThat(entry(id)).startsWith("v|0|" + PARTNER + "|");
        renameBehindTheBack(id, "Changed in DB only");
        MvcResult second = read(id);
        assertThat(second.getResponse().getContentAsString()).isEqualTo(first.getResponse().getContentAsString());
        assertThat(second.getResponse().getHeader(HttpHeaders.ETAG)).isEqualTo("\"0\"");
        mvc.perform(get("/v1/products/" + id).header(HttpHeaders.AUTHORIZATION, token(PARTNER))
                .header(HttpHeaders.IF_NONE_MATCH, "\"0\"")).andExpect(status().isNotModified());
    }

    @Test
    @Order(2)
    @DisplayName("writes through the API are visible at once (tombstone after commit, then re-cached)")
    void apiWritesInvalidate() throws Exception {
        String id = create(5);
        read(id);
        as(PARTNER, patch("/v1/products/" + id).contentType("application/merge-patch+json")
                .header(HttpHeaders.IF_MATCH, "\"0\"").content("{\"name\":\"Renamed\"}"), 200);
        assertThat(entry(id)).isEqualTo("t|1");
        mvc.perform(get("/v1/products/" + id).header(HttpHeaders.AUTHORIZATION, token(PARTNER)))
                .andExpect(jsonPath("$.name").value("Renamed")).andExpect(header().string(HttpHeaders.ETAG, "\"1\""));
        assertThat(entry(id)).startsWith("v|1|");
    }

    @Test
    @Order(3)
    @DisplayName("stock changes made by orders invalidate the product (entity listener covers every write path)")
    void orderStockChangesInvalidate() throws Exception {
        String id = create(5);
        assertThat(body(read(id)).get("stockQuantity").asInt()).isEqualTo(5);
        as(PARTNER, post("/v1/orders").header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"shippingAddress":{"recipient":"A","line1":"B","city":"C","postalCode":"560001","country":"IN"},
                         "items":[{"productId":"%s","quantity":2}]}""".formatted(id)), 201);
        assertThat(body(read(id)).get("stockQuantity").asInt()).isEqualTo(3);
    }

    @Test
    @Order(4)
    @DisplayName("ownership holds on a hit: another partner gets 404, not the cached product")
    void ownershipOnHit() throws Exception {
        String id = create(5);
        read(id);
        as(OTHER, get("/v1/products/" + id), 404);
    }

    @Test
    @Order(5)
    @DisplayName("delete → 404 at once; ops restore (a native update) → visible at once")
    void deleteAndRestore() throws Exception {
        String id = create(5);
        read(id);
        as(PARTNER, delete("/v1/products/" + id).header(HttpHeaders.IF_MATCH, "\"0\""), 204);
        as(PARTNER, get("/v1/products/" + id), 404);
        mvc.perform(post("/internal/v1/products/" + id + "/restore").header(HttpHeaders.AUTHORIZATION,
                "Basic " + Base64.getEncoder().encodeToString("ops-admin:ops-admin-password".getBytes())))
                .andExpect(status().isNoContent());
        mvc.perform(get("/v1/products/" + id).header(HttpHeaders.AUTHORIZATION, token(PARTNER)))
                .andExpect(status().isOk()).andExpect(header().string(HttpHeaders.ETAG, "\"2\""));
    }

    @Test
    @Order(6)
    @DisplayName("race guard: a slow reader can't put an older version back after a newer write")
    void staleWriteBackIsRejected() throws Exception {
        String id = create(5);
        ProductResponse body = json.readValue(read(id).getResponse().getContentAsString(), ProductResponse.class);
        redis.delete("partner-api:product:" + id);
        cache.invalidateAfterCommit(UUID.fromString(id), 1);     // a writer committed version 1
        cache.put(PARTNER, new Versioned<>(body, 0));            // a reader that loaded version 0 before it
        assertThat(entry(id)).isEqualTo("t|1");
        cache.put(PARTNER, new Versioned<>(body, 1));            // a reader of version 1 may store
        assertThat(entry(id)).startsWith("v|1|");
    }

    @Test
    @Order(7)
    @DisplayName("rate limits run on Redis in this context (buckets shared by instances)")
    void rateLimitUsesRedis() throws Exception {
        read(create(1));
        assertThat(redis.hasKey("partner-api:rl:" + PARTNER)).isTrue();
    }

    @Test
    @Order(100)
    @DisplayName("Redis down: reads come from the database, writes still work, nothing fails")
    void redisDown() throws Exception {
        String id = create(5);
        read(id);
        REDIS.stop();
        renameBehindTheBack(id, "From the database");
        assertThat(body(read(id)).get("name").asText()).isEqualTo("From the database");
        assertThat(guard.degraded()).isTrue();
        as(PARTNER, patch("/v1/products/" + id).contentType("application/merge-patch+json")
                .header(HttpHeaders.IF_MATCH, "\"0\"").content("{\"name\":\"Patched while down\"}"), 200);
        assertThat(body(read(id)).get("name").asText()).isEqualTo("Patched while down");
    }
}

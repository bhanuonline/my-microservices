package com.example.partnerapi.ratelimit;

import com.example.partnerapi.support.TestTokens;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Rate limiting over HTTP. Uses the test plans {@code partner-throttled} and
 * {@code partner-heavy} (20 units / minute) from {@code src/test/resources/application.properties}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestTokens.class)
class RateLimitIntegrationTest {

    @Autowired MockMvc mvc;

    @Test
    void quotaHeadersThen429WithRetryAfter() throws Exception {
        String token = "Bearer " + TestTokens.partner("partner-throttled", "orders.read");
        mvc.perform(get("/v1/orders").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isOk())
                .andExpect(header().string("RateLimit-Policy", "\"partner\";q=20;w=60"))
                .andExpect(header().string("RateLimit", "\"partner\";r=19;t=3"));
        for (int i = 0; i < 19; i++) {
            mvc.perform(get("/v1/orders").header(HttpHeaders.AUTHORIZATION, token)).andExpect(status().isOk());
        }
        mvc.perform(get("/v1/orders").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "3"))
                .andExpect(header().string("RateLimit", org.hamcrest.Matchers.startsWith("\"partner\";r=0;")))
                .andExpect(jsonPath("$.errorCode").value("GEN-429-001"));
        // Other partners have their own bucket.
        mvc.perform(get("/v1/orders").header(HttpHeaders.AUTHORIZATION, "Bearer " + TestTokens.partner(TestTokens.ACME, "orders.read")))
                .andExpect(status().isOk());
    }

    @Test
    void expensiveOperationsCostMore() throws Exception {
        String token = "Bearer " + TestTokens.partner("partner-heavy", "orders.read reports.read");
        String body = "{\"createdFrom\":\"%s\",\"createdTo\":\"%s\"}".formatted(Instant.now().minusSeconds(60), Instant.now());
        for (int i = 0; i < 2; i++) {
            mvc.perform(post("/v1/reports").header(HttpHeaders.AUTHORIZATION, token)
                    .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isAccepted());
        }
        mvc.perform(get("/v1/orders").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void unauthenticatedRequestsAreNotCounted() throws Exception {
        mvc.perform(get("/v1/orders"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist("RateLimit"));
    }
}

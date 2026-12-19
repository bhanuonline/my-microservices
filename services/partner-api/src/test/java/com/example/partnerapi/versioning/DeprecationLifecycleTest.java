package com.example.partnerapi.versioning;

import com.example.partnerapi.support.RedisTestServer.MutableClock;
import com.example.partnerapi.support.TestTokens;
import com.example.partnerapi.web.ApiDeprecated;
import com.example.partnerapi.web.DeprecationInterceptor;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The deprecation lifecycle of v1 products, with a clock the test moves:
 * deprecated (served, with headers) → planned brownout (410) → served again → retired (410 for good).
 * Plus the policy every {@code @ApiDeprecated} must meet.
 */
@SpringBootTest(properties = {
        "partner-api.deprecation.brownouts[0].start=2027-03-01T10:00:00Z",
        "partner-api.deprecation.brownouts[0].end=2027-03-01T11:00:00Z"})
@AutoConfigureMockMvc
@Import({TestTokens.class, DeprecationLifecycleTest.Time.class})
class DeprecationLifecycleTest {

    /** Replaces the application clock. */
    @TestConfiguration
    static class Time {
        static final MutableClock CLOCK = new MutableClock();

        @Bean
        @Primary
        Clock testClock() {
            return CLOCK;
        }
    }

    static final String PARTNER = "life-" + UUID.randomUUID().toString().substring(0, 8);

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired MeterRegistry meters;
    @Autowired @Qualifier("requestMappingHandlerMapping") RequestMappingHandlerMapping mappings;

    @AfterEach
    void resetClock() {
        Time.CLOCK.set(Instant.parse("2026-12-18T10:00:00Z"));
    }

    ResultActions as(MockHttpServletRequestBuilder req) throws Exception {
        return mvc.perform(req.header(HttpHeaders.AUTHORIZATION, "Bearer " + TestTokens.partner(PARTNER, "products.read products.write orders.read")));
    }

    String productViaV2() throws Exception {
        String body = as(post("/v2/products").contentType(MediaType.APPLICATION_JSON).content("""
                {"sku":"L-%s","name":"Life","category":"TOOLS","price":{"amountMinor":100,"currency":"INR"},"stockQuantity":1}"""
                .formatted(UUID.randomUUID().toString().substring(0, 8).toUpperCase())))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("id").asText();
    }

    double count(String outcome) {
        return meters.find("partner_api.deprecated.requests").tag("partner", PARTNER).tag("outcome", outcome)
                .counters().stream().mapToDouble(io.micrometer.core.instrument.Counter::count).sum();   // across operations
    }

    @Test
    @DisplayName("deprecated → brownout → served again → retired; v2 is never affected")
    void lifecycle() throws Exception {
        String id = productViaV2();

        Time.CLOCK.set(Instant.parse("2027-03-01T09:59:59Z"));
        as(get("/v1/products/" + id)).andExpect(status().isOk()).andExpect(header().exists("Deprecation"));

        Time.CLOCK.set(Instant.parse("2027-03-01T10:30:00Z"));                  // inside the brownout
        as(get("/v1/products/" + id))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.errorCode").value("GEN-410-001"))
                .andExpect(jsonPath("$.detail").value(containsString("brownout")))
                .andExpect(header().string("Sunset", "Wed, 30 Jun 2027 00:00:00 GMT"))
                .andExpect(header().string(HttpHeaders.LINK, containsString("products-v2")));
        as(get("/v2/products/" + id)).andExpect(status().isOk());
        as(get("/v1/orders")).andExpect(status().isOk());                       // only deprecated operations

        Time.CLOCK.set(Instant.parse("2027-03-01T11:00:00Z"));                  // window end is exclusive
        as(get("/v1/products/" + id)).andExpect(status().isOk());

        Time.CLOCK.set(Instant.parse("2027-06-30T00:00:00Z"));                  // sunset
        as(get("/v1/products/" + id))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.detail").value(containsString("retired on 2027-06-30")));
        as(post("/v1/products").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isGone());                                  // before validation: the handler never runs
        as(get("/v2/products/" + id)).andExpect(status().isOk());

        assertThat(count("served")).isEqualTo(2);
        assertThat(count("brownout")).isEqualTo(1);
        assertThat(count("retired")).isEqualTo(2);
    }

    @Test
    @DisplayName("a retired endpoint reveals nothing to anonymous callers: 401 first")
    void authenticationFirst() throws Exception {
        Time.CLOCK.set(Instant.parse("2027-07-01T00:00:00Z"));
        mvc.perform(get("/v1/products")).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("policy: every deprecation has ≥ 6 months to sunset, an https migration link, and a documented 410")
    void deprecationPolicy() throws Exception {
        List<HandlerMethod> deprecated = mappings.getHandlerMethods().values().stream()
                .filter(h -> h.getBeanType().getPackageName().startsWith("com.example.partnerapi"))
                .filter(h -> DeprecationInterceptor.find(h) != null).toList();
        assertThat(deprecated).hasSize(6);                                      // the v1 products operations
        for (HandlerMethod h : deprecated) {
            ApiDeprecated d = DeprecationInterceptor.find(h);
            assertThat(LocalDate.parse(d.sunset())).as(h + " sunset").isAfterOrEqualTo(LocalDate.parse(d.since()).plusMonths(6));
            assertThat(d.link()).as(h + " link").startsWith("https://");
        }
        String doc = mvc.perform(get("/v3/api-docs/public-v1")).andReturn().getResponse().getContentAsString();
        var paths = json.readTree(doc).get("paths");
        paths.fields().forEachRemaining(p -> p.getValue().fields().forEachRemaining(op -> {
            if (op.getValue().path("deprecated").asBoolean()) {
                assertThat(op.getValue().get("responses").has("410")).as(op.getKey() + " " + p.getKey()).isTrue();
            }
        }));
    }
}

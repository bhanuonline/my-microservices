package com.example.partnerapi.api.v1;

import com.example.partnerapi.support.TestTokens;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcBuilderCustomizer;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Contract tests for {@code /v1/orders}: idempotency, stock reservation, the state machine,
 * cursor pagination and bulk placement. Each test creates its own products so stock levels
 * are predictable.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestTokens.class, OrderApiIntegrationTest.AsAcme.class})
class OrderApiIntegrationTest {

    /** Default caller: ACME with full product and order scopes. */
    @TestConfiguration
    static class AsAcme {
        @Bean
        MockMvcBuilderCustomizer acmeOrdersToken() {
            return builder -> builder.defaultRequest(get("/").header(HttpHeaders.AUTHORIZATION,
                    "Bearer " + TestTokens.partner(TestTokens.ACME, "products.read products.write orders.read orders.write")));
        }
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    // ------------------------------------------------------------------ helpers

    /** Creates an ACTIVE product of ACME and returns its id. */
    private String product(int stock, String amount, String currency) throws Exception {
        String sku = "O-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        MvcResult r = mvc.perform(post("/v1/products").contentType(MediaType.APPLICATION_JSON).content("""
                        {"sku":"%s","name":"Gadget %s","category":"TOOLS",
                         "price":{"amount":"%s","currency":"%s"},"stockQuantity":%d,"status":"ACTIVE"}
                        """.formatted(sku, sku, amount, currency, stock)))
                .andExpect(status().isCreated()).andReturn();
        return body(r).get("id").asText();
    }

    private String product(int stock) throws Exception {
        return product(stock, "100.00", "INR");
    }

    private JsonNode getProduct(String id) throws Exception {
        return body(mvc.perform(get("/v1/products/" + id)).andExpect(status().isOk()).andReturn());
    }

    private static String order(String... lines) {
        return """
                {"externalReference":"PO-1",
                 "shippingAddress":{"recipient":"Asha Verma","line1":"221B MG Road","city":"Bengaluru",
                                    "postalCode":"560001","country":"IN"},
                 "items":[%s]}
                """.formatted(String.join(",", lines));
    }

    private static String line(String productId, int qty) {
        return "{\"productId\":\"%s\",\"quantity\":%d}".formatted(productId, qty);
    }

    private ResultActions place(String key, String body) throws Exception {
        var req = post("/v1/orders").contentType(MediaType.APPLICATION_JSON).content(body);
        if (key != null) {
            req.header("Idempotency-Key", key);
        }
        return mvc.perform(req);
    }

    /** Places a 1-unit order and returns the response body. */
    private JsonNode placed(String productId) throws Exception {
        return body(place(key(), order(line(productId, 1))).andExpect(status().isCreated()).andReturn());
    }

    private static String key() {
        return UUID.randomUUID().toString();
    }

    private JsonNode body(MvcResult r) throws Exception {
        return json.readTree(r.getResponse().getContentAsString());
    }

    // ------------------------------------------------------------------ tests

    @Nested
    @DisplayName("Place")
    class Place {

        @Test
        void returns201WithServerComputedTotalsSnapshotAndActions() throws Exception {
            String a = product(10, "129.99", "INR");
            String b = product(10, "10.00", "INR");
            place(key(), order(line(a, 2), line(b, 3)))
                    .andExpect(status().isCreated())
                    .andExpect(header().string(HttpHeaders.LOCATION, startsWith("http://localhost/v1/orders/")))
                    .andExpect(header().string(HttpHeaders.ETAG, "\"0\""))
                    .andExpect(header().doesNotExist("Idempotent-Replayed"))
                    .andExpect(jsonPath("$.status").value("PLACED"))
                    .andExpect(jsonPath("$.items[0].lineNo").value(1))
                    .andExpect(jsonPath("$.items[0].unitPrice.amount").value("129.99"))
                    .andExpect(jsonPath("$.items[0].lineTotal.amount").value("259.98"))
                    .andExpect(jsonPath("$.items[1].sku").value(startsWith("O-")))
                    .andExpect(jsonPath("$.total.amount").value("289.98"))
                    .andExpect(jsonPath("$.total.currency").value("INR"))
                    .andExpect(jsonPath("$.links.cancel").exists())
                    .andExpect(jsonPath("$.links.ship").exists())
                    .andExpect(jsonPath("$.links.deliver").doesNotExist());
            assertThat(getProduct(a).get("stockQuantity").asInt()).isEqualTo(8);
            assertThat(getProduct(b).get("stockQuantity").asInt()).isEqualTo(7);
        }

        @Test
        void priceSnapshotSurvivesProductRepricing() throws Exception {
            String p = product(5, "50.00", "INR");
            JsonNode o = placed(p);
            String etag = mvc.perform(get("/v1/products/" + p)).andReturn().getResponse().getHeader(HttpHeaders.ETAG);
            mvc.perform(patch("/v1/products/" + p).header(HttpHeaders.IF_MATCH, etag)
                            .contentType("application/merge-patch+json")
                            .content("{\"price\":{\"amount\":\"99.00\",\"currency\":\"INR\"},\"name\":\"Renamed\"}"))
                    .andExpect(status().isOk());
            mvc.perform(get("/v1/orders/" + o.get("id").asText()))
                    .andExpect(jsonPath("$.items[0].unitPrice.amount").value("50.00"))
                    .andExpect(jsonPath("$.items[0].name").value(startsWith("Gadget")));
        }

        @Test
        void clientCannotSendPrices() throws Exception {
            String p = product(5);
            place(key(), order("{\"productId\":\"%s\",\"quantity\":1,\"unitPrice\":\"0.01\"}".formatted(p)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("GEN-400-002"));
        }

        @Test
        void validatesRequestShape() throws Exception {
            place(key(), """
                    {"shippingAddress":{"recipient":"","line1":"x","city":"y","postalCode":"1","country":"india"},
                     "items":[{"productId":null,"quantity":0}]}
                    """)
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.errorCode").value("GEN-422-001"))
                    .andExpect(jsonPath("$.errors[?(@.field=='shippingAddress.country')]").exists())
                    .andExpect(jsonPath("$.errors[?(@.field=='shippingAddress.postalCode')]").exists())
                    .andExpect(jsonPath("$.errors[?(@.field=='items[0].quantity')]").exists())
                    .andExpect(jsonPath("$.errors[?(@.field=='items[0].productId')]").exists());
        }

        @Test
        void insufficientStockListsEveryOffendingLineAndChangesNothing() throws Exception {
            String ok = product(5);
            String low1 = product(1);
            String low2 = product(2);
            place(key(), order(line(ok, 1), line(low1, 2), line(low2, 3)))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.errorCode").value("ORD-422-001"))
                    .andExpect(jsonPath("$.errors.length()").value(2))
                    .andExpect(jsonPath("$.errors[0].field").value("items[1].quantity"))
                    .andExpect(jsonPath("$.errors[0].message").value(containsString("(1)")))
                    .andExpect(jsonPath("$.errors[1].field").value("items[2].quantity"));
            assertThat(getProduct(ok).get("stockQuantity").asInt()).isEqualTo(5);  // rolled back
        }

        @Test
        void duplicateLinesAreRejected() throws Exception {
            String p = product(5);
            place(key(), order(line(p, 1), line(p, 2)))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.errorCode").value("ORD-422-005"))
                    .andExpect(jsonPath("$.errors[0].field").value("items[1].productId"));
        }

        @Test
        void unknownAndForeignProductsAreRejectedAlike() throws Exception {
            String globexProduct = "0b6c1d3e-6f4a-4c43-9d8e-2a1f6f0b1a04";
            place(key(), order(line(UUID.randomUUID().toString(), 1), line(globexProduct, 1)))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.errorCode").value("ORD-422-003"))
                    .andExpect(jsonPath("$.errors.length()").value(2));
        }

        @Test
        void mixedCurrenciesAreRejected() throws Exception {
            place(key(), order(line(product(5, "1.00", "INR"), 1), line(product(5, "1.00", "USD"), 1)))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.errorCode").value("ORD-422-004"))
                    .andExpect(jsonPath("$.errors[0].field").value("items[1].productId"));
        }

        @Test
        void sellingTheLastUnitMarksProductOutOfStock() throws Exception {
            String p = product(1);
            placed(p);
            assertThat(getProduct(p).get("status").asText()).isEqualTo("OUT_OF_STOCK");
            place(key(), order(line(p, 1)))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.errorCode").value("ORD-422-002"));
        }
    }

    @Nested
    @DisplayName("Idempotency-Key")
    class Idempotency {

        @Test
        void isRequired() throws Exception {
            place(null, order(line(product(5), 1)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("GEN-400-005"));
        }

        @Test
        void mustBeVisibleAscii() throws Exception {
            place("has space", order(line(product(5), 1)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("GEN-400-006"));
        }

        @Test
        void retryReplaysOriginalResponseWithoutSideEffects() throws Exception {
            String p = product(5);
            String k = key();
            String body = order(line(p, 2));
            MvcResult first = place(k, body).andExpect(status().isCreated()).andReturn();
            MvcResult second = place(k, body)
                    .andExpect(status().isCreated())
                    .andExpect(header().string("Idempotent-Replayed", "true"))
                    .andExpect(header().string(HttpHeaders.LOCATION, first.getResponse().getHeader(HttpHeaders.LOCATION)))
                    .andExpect(header().string(HttpHeaders.ETAG, first.getResponse().getHeader(HttpHeaders.ETAG)))
                    .andReturn();
            assertThat(body(second).get("id")).isEqualTo(body(first).get("id"));
            assertThat(getProduct(p).get("stockQuantity").asInt()).isEqualTo(3);   // reserved once
        }

        @Test
        void sameKeyDifferentBodyIsRejected() throws Exception {
            String p = product(5);
            String k = key();
            place(k, order(line(p, 1))).andExpect(status().isCreated());
            place(k, order(line(p, 2)))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.errorCode").value("GEN-422-002"));
        }

        @Test
        void failuresAreNotStoredSoTheKeyCanBeRetried() throws Exception {
            String p = product(1);
            String k = key();
            String body = order(line(p, 3));
            place(k, body).andExpect(status().isUnprocessableEntity());
            String etag = mvc.perform(get("/v1/products/" + p)).andReturn().getResponse().getHeader(HttpHeaders.ETAG);
            mvc.perform(patch("/v1/products/" + p).header(HttpHeaders.IF_MATCH, etag)
                    .contentType("application/merge-patch+json").content("{\"stockQuantity\":10}"))
                    .andExpect(status().isOk());
            place(k, body).andExpect(status().isCreated()).andExpect(header().doesNotExist("Idempotent-Replayed"));
        }

        @Test
        void keysAreScopedPerPartner() throws Exception {
            String k = key();
            String body = order(line(product(5), 1));
            place(k, body).andExpect(status().isCreated());
            // GLOBEX reusing ACME's key is NOT a replay (that would leak ACME's order); it is
            // a fresh request, which fails because the product isn't GLOBEX's.
            mvc.perform(post("/v1/orders").contentType(MediaType.APPLICATION_JSON).content(body)
                            .header("Idempotency-Key", k)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + TestTokens.partner(TestTokens.GLOBEX, "orders.write")))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.errorCode").value("ORD-422-003"));
        }
    }

    @Nested
    @DisplayName("Lifecycle")
    class Lifecycle {

        @Test
        void placedShippedDelivered() throws Exception {
            String id = placed(product(5)).get("id").asText();
            mvc.perform(post("/v1/orders/" + id + "/ship").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"carrier\":\"BlueDart\",\"trackingNumber\":\"BD123456789IN\"}"))
                    .andExpect(status().isOk())
                    .andExpect(header().string(HttpHeaders.ETAG, "\"1\""))
                    .andExpect(jsonPath("$.status").value("SHIPPED"))
                    .andExpect(jsonPath("$.shipment.trackingNumber").value("BD123456789IN"))
                    .andExpect(jsonPath("$.links.deliver").exists())
                    .andExpect(jsonPath("$.links.cancel").doesNotExist());
            mvc.perform(post("/v1/orders/" + id + "/deliver"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("DELIVERED"))
                    .andExpect(jsonPath("$.deliveredAt").exists())
                    .andExpect(jsonPath("$.links.length()").value(1));
        }

        @Test
        void invalidTransitionIs409() throws Exception {
            String id = placed(product(5)).get("id").asText();
            mvc.perform(post("/v1/orders/" + id + "/deliver"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.errorCode").value("ORD-409-001"))
                    .andExpect(jsonPath("$.detail").value("Cannot deliver an order that is PLACED"));
        }

        @Test
        void cancelReturnsStockAndReactivatesProduct() throws Exception {
            String p = product(1);
            String id = placed(p).get("id").asText();
            assertThat(getProduct(p).get("status").asText()).isEqualTo("OUT_OF_STOCK");
            mvc.perform(post("/v1/orders/" + id + "/cancel").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"reason\":\"Customer changed their mind\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("CANCELLED"))
                    .andExpect(jsonPath("$.cancellation.reason").value("Customer changed their mind"));
            JsonNode product = getProduct(p);
            assertThat(product.get("stockQuantity").asInt()).isEqualTo(1);
            assertThat(product.get("status").asText()).isEqualTo("ACTIVE");
            mvc.perform(post("/v1/orders/" + id + "/cancel").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"reason\":\"again\"}"))
                    .andExpect(status().isConflict());
        }

        @Test
        void staleIfMatchOnActionIs412() throws Exception {
            String id = placed(product(5)).get("id").asText();
            mvc.perform(post("/v1/orders/" + id + "/cancel").header(HttpHeaders.IF_MATCH, "\"7\"")
                            .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"x\"}"))
                    .andExpect(status().isPreconditionFailed());
            mvc.perform(post("/v1/orders/" + id + "/cancel").header(HttpHeaders.IF_MATCH, "\"0\"")
                            .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"x\"}"))
                    .andExpect(status().isOk());
        }

        @Test
        void actionBodiesAreValidated() throws Exception {
            String id = placed(product(5)).get("id").asText();
            mvc.perform(post("/v1/orders/" + id + "/ship").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"carrier\":\"\",\"trackingNumber\":\"#\"}"))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.errors.length()").value(2));
        }

        @Test
        void ordersCannotBeEditedDirectly() throws Exception {
            String id = placed(product(5)).get("id").asText();
            mvc.perform(put("/v1/orders/" + id).contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isMethodNotAllowed());
        }

        @Test
        void otherPartnersOrdersAreInvisible() throws Exception {
            String id = placed(product(5)).get("id").asText();
            mvc.perform(get("/v1/orders/" + id)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + TestTokens.partner(TestTokens.GLOBEX, "orders.read orders.write")))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.errorCode").value("ORD-404-001"));
            mvc.perform(post("/v1/orders/" + id + "/deliver")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + TestTokens.partner(TestTokens.GLOBEX, "orders.write")))
                    .andExpect(status().isNotFound());
        }

        @Test
        void getSupportsConditionalRequests() throws Exception {
            String id = placed(product(5)).get("id").asText();
            mvc.perform(get("/v1/orders/" + id).header(HttpHeaders.IF_NONE_MATCH, "\"0\""))
                    .andExpect(status().isNotModified());
        }
    }

    @Nested
    @DisplayName("Cursor pagination")
    class Paging {

        @Test
        void walksAllPagesNewestFirstWithoutDuplicates() throws Exception {
            Instant from = Instant.now().minusMillis(1);
            String p = product(20);
            List<String> created = new ArrayList<>();
            for (int i = 0; i < 5; i++) {
                created.add(placed(p).get("id").asText());
            }
            List<String> seen = new ArrayList<>();
            String url = "/v1/orders?limit=2&createdFrom=" + from;
            int pages = 0;
            while (url != null) {
                JsonNode page = body(mvc.perform(get(url)).andExpect(status().isOk()).andReturn());
                page.get("data").forEach(o -> seen.add(o.get("id").asText()));
                url = page.path("links").hasNonNull("next")
                        ? page.get("links").get("next").asText().replace("http://localhost", "") : null;
                pages++;
            }
            assertThat(pages).isEqualTo(3);
            java.util.Collections.reverse(created);
            assertThat(seen).containsExactlyElementsOf(created);
        }

        @Test
        void lastPageHasNoNextAndFirstPageHasLinkHeader() throws Exception {
            Instant from = Instant.now().minusMillis(1);
            String p = product(5);
            placed(p);
            placed(p);
            mvc.perform(get("/v1/orders?limit=1&createdFrom=" + from))
                    .andExpect(jsonPath("$.page.hasMore").value(true))
                    .andExpect(jsonPath("$.page.nextCursor").exists())
                    .andExpect(header().string(HttpHeaders.LINK, containsString("rel=\"next\"")));
            mvc.perform(get("/v1/orders?limit=5&createdFrom=" + from))
                    .andExpect(jsonPath("$.data.length()").value(2))
                    .andExpect(jsonPath("$.page.hasMore").value(false))
                    .andExpect(jsonPath("$.page.nextCursor").doesNotExist())
                    .andExpect(jsonPath("$.links.next").doesNotExist());
        }

        @Test
        void cursorIsBoundToFiltersAndTamperProof() throws Exception {
            String p = product(5);
            placed(p);
            placed(p);
            String cursor = body(mvc.perform(get("/v1/orders?limit=1")).andReturn()).get("page").get("nextCursor").asText();
            mvc.perform(get("/v1/orders?limit=1&cursor=" + cursor)).andExpect(status().isOk());
            mvc.perform(get("/v1/orders?limit=1&status=SHIPPED&cursor=" + cursor))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("GEN-400-007"))
                    .andExpect(jsonPath("$.errors[0].message").value(containsString("different filters")));
            String forged = "x" + cursor.substring(1);
            mvc.perform(get("/v1/orders?limit=1&cursor=" + forged))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("GEN-400-007"));
            mvc.perform(get("/v1/orders?cursor=garbage"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("GEN-400-007"));
        }

        @Test
        void filtersAndLimitAreValidated() throws Exception {
            mvc.perform(get("/v1/orders?limit=101")).andExpect(status().isBadRequest());
            mvc.perform(get("/v1/orders?status=LOST")).andExpect(status().isBadRequest());
            mvc.perform(get("/v1/orders?createdFrom=2026-02-01T00:00:00Z&createdTo=2026-01-01T00:00:00Z"))
                    .andExpect(status().isBadRequest());
        }

        @Test
        void statusFilterApplies() throws Exception {
            Instant from = Instant.now().minusMillis(1);
            String p = product(5);
            placed(p);
            String cancelled = placed(p).get("id").asText();
            mvc.perform(post("/v1/orders/" + cancelled + "/cancel").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"reason\":\"x\"}")).andExpect(status().isOk());
            mvc.perform(get("/v1/orders?status=CANCELLED&createdFrom=" + from))
                    .andExpect(jsonPath("$.data.length()").value(1))
                    .andExpect(jsonPath("$.data[0].id").value(cancelled));
        }
    }

    @Nested
    @DisplayName("Batch")
    class Batch {

        private ResultActions batch(String key, String... orders) throws Exception {
            return mvc.perform(post("/v1/orders/batch").contentType(MediaType.APPLICATION_JSON)
                    .header("Idempotency-Key", key)
                    .content("{\"orders\":[" + String.join(",", orders) + "]}"));
        }

        @Test
        void returns207WithPerItemOutcomes() throws Exception {
            String p = product(3);
            batch(key(), order(line(p, 1)), order(line(p, 0)), order(line(p, 50)))
                    .andExpect(status().isMultiStatus())
                    .andExpect(jsonPath("$.summary.total").value(3))
                    .andExpect(jsonPath("$.summary.succeeded").value(1))
                    .andExpect(jsonPath("$.summary.failed").value(2))
                    .andExpect(jsonPath("$.results[0].status").value(201))
                    .andExpect(jsonPath("$.results[0].order.status").value("PLACED"))
                    .andExpect(jsonPath("$.results[0].location").value(startsWith("http://localhost/v1/orders/")))
                    .andExpect(jsonPath("$.results[1].status").value(422))
                    .andExpect(jsonPath("$.results[1].error.errorCode").value("GEN-422-001"))
                    .andExpect(jsonPath("$.results[1].error.errors[0].field").value("items[0].quantity"))
                    .andExpect(jsonPath("$.results[1].error.instance").value("/v1/orders/batch#/orders/1"))
                    .andExpect(jsonPath("$.results[2].error.errorCode").value("ORD-422-001"));
            assertThat(getProduct(p).get("stockQuantity").asInt()).isEqualTo(2);
        }

        @Test
        void retryReplaysSucceededItemsAndRetriesFailedOnes() throws Exception {
            String p = product(1);
            String k = key();
            String[] orders = {order(line(p, 1)), order(line(p, 1))};
            JsonNode first = body(batch(k, orders).andExpect(status().isMultiStatus()).andReturn());
            assertThat(first.at("/results/1/status").asInt()).isEqualTo(422);   // stock ran out

            String etag = mvc.perform(get("/v1/products/" + p)).andReturn().getResponse().getHeader(HttpHeaders.ETAG);
            mvc.perform(patch("/v1/products/" + p).header(HttpHeaders.IF_MATCH, etag)
                    .contentType("application/merge-patch+json").content("{\"stockQuantity\":1,\"status\":\"ACTIVE\"}"))
                    .andExpect(status().isOk());

            JsonNode second = body(batch(k, orders).andExpect(status().isMultiStatus()).andReturn());
            assertThat(second.at("/results/0/replayed").asBoolean()).isTrue();
            assertThat(second.at("/results/0/order/id")).isEqualTo(first.at("/results/0/order/id"));
            assertThat(second.at("/results/1/status").asInt()).isEqualTo(201);
            assertThat(second.at("/results/1/replayed").asBoolean()).isFalse();
            assertThat(second.at("/summary/succeeded").asInt()).isEqualTo(2);
        }

        @Test
        void envelopeIsValidatedAsAWhole() throws Exception {
            batch(key()).andExpect(status().isUnprocessableEntity());
            mvc.perform(post("/v1/orders/batch").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"orders\":[" + order(line(UUID.randomUUID().toString(), 1)) + "]}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("GEN-400-005"));
        }
    }

    @Nested
    @DisplayName("Scopes")
    class Scopes {

        @Test
        void readOnlyTokenCannotPlaceOrAct() throws Exception {
            String readOnly = "Bearer " + TestTokens.partner(TestTokens.ACME, "orders.read");
            mvc.perform(post("/v1/orders").header(HttpHeaders.AUTHORIZATION, readOnly)
                            .contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.errorCode").value("SEC-403-001"));
            mvc.perform(get("/v1/orders").header(HttpHeaders.AUTHORIZATION, readOnly))
                    .andExpect(status().isOk());
        }

        @Test
        void productScopesDoNotGrantOrders() throws Exception {
            mvc.perform(get("/v1/orders")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + TestTokens.partner(TestTokens.ACME, "products.read products.write")))
                    .andExpect(status().isForbidden());
        }
    }
}

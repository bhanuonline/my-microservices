package com.example.partnerapi.api.v2;

import com.example.partnerapi.support.TestTokens;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.endsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * v2 products: the three breaking changes, and the promise that makes a gradual migration
 * possible: v1 and v2 are two views of the same products (ids, ETags, data).
 * Each test uses its own partner, so listings only contain that test's products.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestTokens.class)
class ProductV2ApiIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    static String newPartner() {
        return "v2-" + UUID.randomUUID().toString().substring(0, 8);
    }

    ResultActions as(String partner, MockHttpServletRequestBuilder req) throws Exception {
        return mvc.perform(req.header(HttpHeaders.AUTHORIZATION,
                "Bearer " + TestTokens.partner(partner, "products.read products.write orders.read orders.write")));
    }

    JsonNode body(MvcResult r) throws Exception {
        return json.readTree(r.getResponse().getContentAsString());
    }

    static String sku() {
        return "V2-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }

    /** Creates a product through v2, returns its id. */
    String createV2(String partner, long amountMinor, String currency) throws Exception {
        return body(as(partner, post("/v2/products").contentType(MediaType.APPLICATION_JSON).content("""
                {"sku":"%s","name":"Widget","category":"TOOLS","price":{"amountMinor":%d,"currency":"%s"},
                 "stockQuantity":5,"status":"ACTIVE"}""".formatted(sku(), amountMinor, currency)))
                .andExpect(status().isCreated()).andReturn()).get("id").asText();
    }

    MockHttpServletRequestBuilder mergePatch(String url, String etag, String patch) {
        MockHttpServletRequestBuilder b = patch(url).contentType("application/merge-patch+json").content(patch);
        return etag == null ? b : b.header(HttpHeaders.IF_MATCH, etag);
    }

    @Nested
    @DisplayName("one resource, two representations")
    class SameData {

        @Test
        @DisplayName("created in v2 (minor units) → read in v1 (decimal string), same id and ETag")
        void v2WriteV1Read() throws Exception {
            String p = newPartner();
            MvcResult created = as(p, post("/v2/products").contentType(MediaType.APPLICATION_JSON).content("""
                    {"sku":"%s","name":"Widget","category":"TOOLS","price":{"amountMinor":1250,"currency":"INR"},
                     "stockQuantity":5,"status":"ACTIVE"}""".formatted(sku())))
                    .andExpect(status().isCreated())
                    .andExpect(header().string(HttpHeaders.LOCATION, containsString("/v2/products/")))
                    .andExpect(header().string(HttpHeaders.ETAG, "\"0\""))
                    .andExpect(jsonPath("$.price.amountMinor").value(1250))
                    .andExpect(jsonPath("$.price.amount").doesNotExist())
                    .andReturn();
            String id = body(created).get("id").asText();
            as(p, get("/v1/products/" + id))
                    .andExpect(status().isOk())
                    .andExpect(header().string(HttpHeaders.ETAG, "\"0\""))
                    .andExpect(jsonPath("$.price.amount").value("12.50"))
                    .andExpect(jsonPath("$.price.currency").value("INR"));
        }

        @Test
        @DisplayName("minor units follow the currency: JPY has none, BHD has three")
        void currencyMinorUnits() throws Exception {
            String p = newPartner();
            as(p, get("/v1/products/" + createV2(p, 1250, "JPY"))).andExpect(jsonPath("$.price.amount").value("1250"));
            as(p, get("/v1/products/" + createV2(p, 1250, "BHD"))).andExpect(jsonPath("$.price.amount").value("1.250"));
        }

        @Test
        @DisplayName("an ETag from v1 is valid in v2 (and the other way round): one version counter")
        void sharedEtags() throws Exception {
            String p = newPartner();
            String id = createV2(p, 1000, "INR");
            String v1Etag = as(p, get("/v1/products/" + id)).andReturn().getResponse().getHeader(HttpHeaders.ETAG);
            as(p, mergePatch("/v2/products/" + id, v1Etag, "{\"name\":\"Renamed in v2\"}"))
                    .andExpect(status().isOk()).andExpect(header().string(HttpHeaders.ETAG, "\"1\""));
            as(p, mergePatch("/v1/products/" + id, "\"1\"", "{\"name\":\"Renamed in v1\"}"))
                    .andExpect(status().isOk()).andExpect(header().string(HttpHeaders.ETAG, "\"2\""));
            as(p, get("/v2/products/" + id).header(HttpHeaders.IF_NONE_MATCH, "\"2\"")).andExpect(status().isNotModified());
            as(p, mergePatch("/v2/products/" + id, "\"1\"", "{\"name\":\"Stale\"}"))
                    .andExpect(status().isPreconditionFailed()).andExpect(jsonPath("$.errorCode").value("GEN-412-001"));
        }

        @Test
        @DisplayName("deleted in v2 → gone in v1; ownership is the same (another partner gets 404)")
        void deleteAndOwnership() throws Exception {
            String p = newPartner();
            String id = createV2(p, 1000, "INR");
            as(newPartner(), get("/v2/products/" + id)).andExpect(status().isNotFound());
            as(p, delete("/v2/products/" + id)).andExpect(status().isPreconditionRequired());
            as(p, delete("/v2/products/" + id).header(HttpHeaders.IF_MATCH, "\"0\"")).andExpect(status().isNoContent());
            as(p, get("/v1/products/" + id)).andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.errorCode").value("PRD-404-001"));
        }
    }

    @Nested
    @DisplayName("PATCH in v2 terms")
    class Patch {

        @Test
        @DisplayName("price.amountMinor alone keeps the currency (nested merge)")
        void partialMoney() throws Exception {
            String p = newPartner();
            String id = createV2(p, 1000, "INR");
            as(p, mergePatch("/v2/products/" + id, "\"0\"", "{\"price\":{\"amountMinor\":999}}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.price.amountMinor").value(999))
                    .andExpect(jsonPath("$.price.currency").value("INR"));
            as(p, get("/v1/products/" + id)).andExpect(jsonPath("$.price.amount").value("9.99"));
        }

        @Test
        @DisplayName("v1 members are unknown in v2: price.amount → 400 GEN-400-002 at that path")
        void v1ShapeRejected() throws Exception {
            String p = newPartner();
            String id = createV2(p, 1000, "INR");
            as(p, mergePatch("/v2/products/" + id, "\"0\"", "{\"price\":{\"amount\":\"9.99\"}}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("GEN-400-002"))
                    .andExpect(jsonPath("$.errors[0].field").value("price.amount"));
            as(p, mergePatch("/v2/products/" + id, "\"0\"", "{\"sku\":\"NEW\"}"))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("GEN-400-004"));
        }

        @Test
        @DisplayName("validation speaks v2: field names are v2 paths")
        void validationInV2Terms() throws Exception {
            String p = newPartner();
            String id = createV2(p, 1000, "INR");
            as(p, mergePatch("/v2/products/" + id, "\"0\"", "{\"price\":{\"amountMinor\":-1,\"currency\":\"XYZ\"}}"))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.errors[0].field").value("price.amountMinor"))
                    .andExpect(jsonPath("$.errors[1].field").value("price.currency"));
            as(p, post("/v2/products").contentType(MediaType.APPLICATION_JSON).content("""
                    {"sku":"%s","name":"W","category":"TOOLS","price":{"amountMinor":1.5,"currency":"INR"},"stockQuantity":1}"""
                    .formatted(sku())))
                    .andExpect(status().isBadRequest());                  // not an integer
        }

        @Test
        @DisplayName("PATCH without If-Match → 428; `*` is accepted")
        void preconditions() throws Exception {
            String p = newPartner();
            String id = createV2(p, 1000, "INR");
            as(p, mergePatch("/v2/products/" + id, null, "{\"name\":\"X\"}")).andExpect(status().isPreconditionRequired());
            as(p, mergePatch("/v2/products/" + id, "*", "{\"name\":\"X\"}")).andExpect(status().isOk());
        }

        @Test
        @DisplayName("there is no PUT in v2: 405 with Allow")
        void noPut() throws Exception {
            String p = newPartner();
            String id = createV2(p, 1000, "INR");
            as(p, put("/v2/products/" + id).contentType(MediaType.APPLICATION_JSON).header(HttpHeaders.IF_MATCH, "\"0\"").content("{}"))
                    .andExpect(status().isMethodNotAllowed())
                    .andExpect(jsonPath("$.errorCode").value("GEN-405-001"))
                    .andExpect(header().string(HttpHeaders.ALLOW, containsString("PATCH")));
        }
    }

    @Nested
    @DisplayName("cursor listing")
    class Listing {

        @Test
        @DisplayName("follows next until hasMore=false: every product once, newest first, no totals")
        void walksAllPages() throws Exception {
            String p = newPartner();
            List<String> created = new ArrayList<>();
            for (int i = 0; i < 5; i++) {
                created.add(0, createV2(p, 100 + i, "INR"));           // newest first
            }
            List<String> seen = new ArrayList<>();
            String url = "/v2/products?limit=2";
            int pages = 0;
            while (url != null) {
                JsonNode page = body(as(p, get(url)).andExpect(status().isOk())
                        .andExpect(jsonPath("$.page.totalElements").doesNotExist()).andReturn());
                page.get("data").forEach(n -> seen.add(n.get("id").asText()));
                pages++;
                url = page.get("page").get("hasMore").asBoolean()
                        ? page.get("links").get("next").asText().replace("http://localhost", "") : null;
            }
            assertThat(seen).containsExactlyElementsOf(created);
            assertThat(pages).isEqualTo(3);
        }

        @Test
        @DisplayName("a product created between pages doesn't shift or duplicate anything")
        void stableUnderInserts() throws Exception {
            String p = newPartner();
            String a = createV2(p, 1, "INR");
            String b = createV2(p, 2, "INR");
            String c = createV2(p, 3, "INR");
            JsonNode first = body(as(p, get("/v2/products?limit=2")).andReturn());
            createV2(p, 4, "INR");                                          // arrives meanwhile (newer than all)
            JsonNode second = body(as(p, get(first.get("links").get("next").asText().replace("http://localhost", ""))).andReturn());
            assertThat(first.get("data").findValuesAsText("id")).containsExactly(c, b);
            assertThat(second.get("data").findValuesAsText("id")).containsExactly(a);
        }

        @Test
        @DisplayName("filters apply, and a cursor is refused with other filters (400 GEN-400-007)")
        void filtersAndCursorBinding() throws Exception {
            String p = newPartner();
            createV2(p, 1, "INR");
            createV2(p, 2, "INR");
            createV2(p, 3, "JPY");
            as(p, get("/v2/products?currency=JPY")).andExpect(jsonPath("$.data.length()").value(1));
            JsonNode page = body(as(p, get("/v2/products?currency=INR&limit=1")).andReturn());
            String cursor = page.get("page").get("nextCursor").asText();
            as(p, get("/v2/products?currency=JPY&limit=1&cursor=" + cursor))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("GEN-400-007"));
            as(p, get("/v2/products?limit=1&cursor=" + cursor.substring(0, cursor.length() - 3) + "abc"))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("GEN-400-007"));
        }
    }

    @Nested
    @DisplayName("lifecycle signals")
    class Lifecycle {

        @Test
        @DisplayName("v1 products announce their sunset; v2 and other v1 resources don't")
        void deprecationHeaders() throws Exception {
            String p = newPartner();
            String id = createV2(p, 1, "INR");
            as(p, get("/v1/products/" + id))
                    .andExpect(header().string("Sunset", "Wed, 30 Jun 2027 00:00:00 GMT"))
                    .andExpect(header().string(HttpHeaders.LINK, containsString("products-v2")));
            as(p, get("/v2/products/" + id)).andExpect(header().doesNotExist("Deprecation"));
            as(p, get("/v1/orders")).andExpect(header().doesNotExist("Deprecation"));
        }

        @Test
        @DisplayName("GET /v2 is public and links unchanged resources at v1")
        void root() throws Exception {
            mvc.perform(get("/v2")).andExpect(status().isOk())
                    .andExpect(jsonPath("$.version").value("v2"))
                    .andExpect(jsonPath("$.links.products").value(endsWith("/v2/products")))
                    .andExpect(jsonPath("$.links.orders").value(endsWith("/v1/orders")));
        }

        @Test
        @DisplayName("v2 needs the same scopes as v1")
        void scopes() throws Exception {
            mvc.perform(get("/v2/products").header(HttpHeaders.AUTHORIZATION,
                            "Bearer " + TestTokens.partner(newPartner(), "orders.read")))
                    .andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("SEC-403-001"));
            mvc.perform(get("/v2/products")).andExpect(status().isUnauthorized());
        }
    }
}

package com.example.partnerapi.api.v1;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.example.partnerapi.support.TestTokens;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcBuilderCustomizer;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MvcResult;


import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end tests of the product API contract (HTTP status, headers, body shape, error codes)
 * against the real Spring context and an in-memory database seeded by Flyway.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestTokens.class, ProductApiIntegrationTest.AsAcme.class})
class ProductApiIntegrationTest {

    /** Every request in this class is made by partner ACME with full product scopes. */
    @TestConfiguration
    static class AsAcme {
        @Bean
        MockMvcBuilderCustomizer acmeBearerToken() {
            return builder -> builder.defaultRequest(get("/").header(HttpHeaders.AUTHORIZATION,
                    "Bearer " + TestTokens.partner(TestTokens.ACME, "products.read products.write")));
        }
    }

    private static final String SEEDED = "/v1/products/0b6c1d3e-6f4a-4c43-9d8e-2a1f6f0b1a03";
    private static final String MERGE_PATCH = "application/merge-patch+json";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    private static String newSku() {
        return "T-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }

    private static String createBody(String sku) {
        return """
                {"sku":"%s","name":"Widget","category":"TOOLS",
                 "price":{"amount":"10.50","currency":"INR"},"stockQuantity":5,"status":"ACTIVE"}
                """.formatted(sku);
    }

    /** Creates a product and returns [location, etag]. */
    private String[] create() throws Exception {
        MvcResult r = mvc.perform(post("/v1/products").contentType(MediaType.APPLICATION_JSON).content(createBody(newSku())))
                .andExpect(status().isCreated()).andReturn();
        return new String[]{r.getResponse().getHeader(HttpHeaders.LOCATION), r.getResponse().getHeader(HttpHeaders.ETAG)};
    }

    @Nested
    @DisplayName("Create")
    class Create {

        @Test
        void returns201WithLocationEtagAndBody() throws Exception {
            mvc.perform(post("/v1/products").contentType(MediaType.APPLICATION_JSON).content(createBody(newSku())))
                    .andExpect(status().isCreated())
                    .andExpect(header().string(HttpHeaders.LOCATION, startsWith("http://localhost/v1/products/")))
                    .andExpect(header().string(HttpHeaders.ETAG, "\"0\""))
                    .andExpect(header().exists("X-Request-Id"))
                    .andExpect(jsonPath("$.id").isNotEmpty())
                    .andExpect(jsonPath("$.price.amount").value("10.50"))   // money is a string
                    .andExpect(jsonPath("$.price.currency").value("INR"))
                    .andExpect(jsonPath("$.description").doesNotExist())     // nulls omitted
                    .andExpect(jsonPath("$.version").doesNotExist());        // version lives in ETag
        }

        @Test
        void validationErrorsAre422ProblemsWithFieldList() throws Exception {
            String body = """
                    {"sku":"bad sku","name":"","category":"tools",
                     "price":{"amount":"-1","currency":"XXZ"},"stockQuantity":-3}
                    """;
            mvc.perform(post("/v1/products").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.type").value("https://api.example.com/problems/validation-failed"))
                    .andExpect(jsonPath("$.errorCode").value("GEN-422-001"))
                    .andExpect(jsonPath("$.instance").value("/v1/products"))
                    .andExpect(jsonPath("$.traceId").isNotEmpty())
                    .andExpect(jsonPath("$.errors[?(@.field=='sku')]").exists())
                    .andExpect(jsonPath("$.errors[?(@.field=='price.amount')]").exists())
                    .andExpect(jsonPath("$.errors[?(@.field=='stockQuantity')]").exists());
        }

        @Test
        void moneyWithTooManyDecimalsIsRejected() throws Exception {
            String body = createBody(newSku()).replace("10.50", "10.555");
            mvc.perform(post("/v1/products").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.errors[0].field").value("price.amount"))
                    .andExpect(jsonPath("$.errors[0].message").value(containsString("2 decimal")));
        }

        @Test
        void unknownFieldIsRejected_massAssignmentProtection() throws Exception {
            String body = createBody(newSku()).replace("\"name\"", "\"id\":\"x\",\"name\"");
            mvc.perform(post("/v1/products").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("GEN-400-002"))
                    .andExpect(jsonPath("$.errors[0].field").value("id"));
        }

        @Test
        void malformedJsonIs400() throws Exception {
            mvc.perform(post("/v1/products").contentType(MediaType.APPLICATION_JSON).content("{\"sku\":"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("GEN-400-001"));
        }

        @Test
        void duplicateSkuIs409() throws Exception {
            String sku = newSku();
            mvc.perform(post("/v1/products").contentType(MediaType.APPLICATION_JSON).content(createBody(sku)))
                    .andExpect(status().isCreated());
            mvc.perform(post("/v1/products").contentType(MediaType.APPLICATION_JSON).content(createBody(sku)))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.errorCode").value("PRD-409-001"));
        }

        @Test
        void activeWithoutStockBreaksBusinessRule() throws Exception {
            String body = createBody(newSku()).replace("\"stockQuantity\":5", "\"stockQuantity\":0");
            mvc.perform(post("/v1/products").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.errorCode").value("PRD-422-002"));
        }

        @Test
        void wrongContentTypeIs415() throws Exception {
            mvc.perform(post("/v1/products").contentType(MediaType.TEXT_PLAIN).content("hi"))
                    .andExpect(status().isUnsupportedMediaType())
                    .andExpect(jsonPath("$.errorCode").value("GEN-415-001"));
        }
    }

    @Nested
    @DisplayName("Read")
    class Read {

        @Test
        void getReturnsEtagAndHonoursIfNoneMatch() throws Exception {
            MvcResult r = mvc.perform(get(SEEDED))
                    .andExpect(status().isOk())
                    .andExpect(header().exists(HttpHeaders.ETAG))
                    .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-cache")))
                    .andExpect(jsonPath("$.sku").value("BK-DDD-01"))
                    .andExpect(jsonPath("$.price.amount").value("3499.00"))
                    .andReturn();
            String etag = r.getResponse().getHeader(HttpHeaders.ETAG);
            mvc.perform(get(SEEDED).header(HttpHeaders.IF_NONE_MATCH, etag))
                    .andExpect(status().isNotModified())
                    .andExpect(content().string(""));
        }

        @Test
        void unknownIdIs404Problem() throws Exception {
            mvc.perform(get("/v1/products/" + UUID.randomUUID()))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.errorCode").value("PRD-404-001"))
                    .andExpect(jsonPath("$.title").value("Product not found"));
        }

        @Test
        void malformedIdIs400() throws Exception {
            mvc.perform(get("/v1/products/not-a-uuid"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("GEN-400-003"))
                    .andExpect(jsonPath("$.errors[0].field").value("id"));
        }

        @Test
        void sparseFieldsetTrimsResponse() throws Exception {
            mvc.perform(get(SEEDED).param("fields", "name"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").exists())
                    .andExpect(jsonPath("$.name").exists())
                    .andExpect(jsonPath("$.price").doesNotExist());
            mvc.perform(get(SEEDED).param("fields", "name,secret"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("GEN-400-003"));
        }

        @Test
        void unknownRouteIs404AndWrongMethodIs405() throws Exception {
            mvc.perform(get("/v1/nope"))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.errorCode").value("GEN-404-001"));
            mvc.perform(post(SEEDED).contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isMethodNotAllowed())
                    .andExpect(header().exists(HttpHeaders.ALLOW))
                    .andExpect(jsonPath("$.errorCode").value("GEN-405-001"));
        }

        @Test
        void unacceptableAcceptHeaderIs406() throws Exception {
            mvc.perform(get(SEEDED).accept(MediaType.APPLICATION_XML))
                    .andExpect(status().isNotAcceptable());
        }
    }

    @Nested
    @DisplayName("Search")
    class Search {

        @Test
        void filtersSortsAndPages() throws Exception {
            // Query string in the URL (not .param) so link building sees it, as with a real request.
            mvc.perform(get("/v1/products?category=electronics&status=ACTIVE&sort=-price&size=1"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data", hasSize(1)))
                    .andExpect(jsonPath("$.data[0].sku").value("LAP-PRO-14"))
                    .andExpect(jsonPath("$.page.size").value(1))
                    .andExpect(jsonPath("$.page.totalElements").value(2))
                    .andExpect(jsonPath("$.links.next").value(containsString("page=1")))
                    .andExpect(jsonPath("$.links.next").value(containsString("sort=-price")))
                    .andExpect(jsonPath("$.links.prev").doesNotExist())
                    // Several Link fields (RFC 8288): pagination, plus the deprecation link of v1 products.
                    .andExpect(header().stringValues(HttpHeaders.LINK, hasItem(containsString("rel=\"next\""))))
                    .andExpect(header().stringValues(HttpHeaders.LINK, hasItem(containsString("rel=\"deprecation\""))));
        }

        @Test
        void invalidParametersAre400WithEachProblem() throws Exception {
            mvc.perform(get("/v1/products").param("status", "BOGUS"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[0].field").value("status"));
            mvc.perform(get("/v1/products").param("size", "500").param("minPrice", "10").param("maxPrice", "1"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("GEN-400-003"))
                    .andExpect(jsonPath("$.errors[?(@.field=='size')]").exists())
                    .andExpect(jsonPath("$.errors[?(@.field=='priceRangeOrdered')]").exists())
                    .andExpect(jsonPath("$.errors[?(@.field=='currencyPresentForPriceFilter')]").exists());
        }

        @Test
        void negativePriceBoundIs400_enforcedEvenThoughNotInTheSchema() throws Exception {
            // The contract no longer carries `minimum` on these string-typed decimals (JSON Schema
            // ignores it there); the server must still enforce it.
            mvc.perform(get("/v1/products").param("currency", "INR").param("minPrice", "-1"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("GEN-400-003"))
                    .andExpect(jsonPath("$.errors[?(@.field=='minPrice')]").exists());
        }

        @Test
        void sortByNonAllowListedFieldIs400() throws Exception {
            mvc.perform(get("/v1/products").param("sort", "deleted"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[0].field").value("sort"));
        }

        @Test
        void likeWildcardsInQueryAreTreatedLiterally() throws Exception {
            mvc.perform(get("/v1/products").param("q", "%%"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data", hasSize(0)));
        }
    }

    @Nested
    @DisplayName("Update & delete")
    class Update {

        private static final String REPLACE = """
                {"name":"Widget v2","category":"TOOLS","price":{"amount":"12.00","currency":"INR"},
                 "stockQuantity":7,"status":"ACTIVE"}
                """;

        @Test
        void putWithoutIfMatchIs428_staleIs412_currentIs200() throws Exception {
            String[] p = create();
            mvc.perform(put(p[0]).contentType(MediaType.APPLICATION_JSON).content(REPLACE))
                    .andExpect(status().isPreconditionRequired())
                    .andExpect(jsonPath("$.errorCode").value("GEN-428-001"));
            mvc.perform(put(p[0]).header(HttpHeaders.IF_MATCH, "\"99\"").contentType(MediaType.APPLICATION_JSON).content(REPLACE))
                    .andExpect(status().isPreconditionFailed())
                    .andExpect(jsonPath("$.errorCode").value("GEN-412-001"));
            mvc.perform(put(p[0]).header(HttpHeaders.IF_MATCH, p[1]).contentType(MediaType.APPLICATION_JSON).content(REPLACE))
                    .andExpect(status().isOk())
                    .andExpect(header().string(HttpHeaders.ETAG, not(p[1])))
                    .andExpect(jsonPath("$.name").value("Widget v2"));
            // The old ETag is now stale: lost update prevented.
            mvc.perform(put(p[0]).header(HttpHeaders.IF_MATCH, p[1]).contentType(MediaType.APPLICATION_JSON).content(REPLACE))
                    .andExpect(status().isPreconditionFailed());
        }

        @Test
        void mergePatchUpdatesOnlyGivenMembersAndMergesNested() throws Exception {
            String[] p = create();
            MvcResult r = mvc.perform(patch(p[0]).header(HttpHeaders.IF_MATCH, p[1]).contentType(MERGE_PATCH)
                            .content("{\"price\":{\"amount\":\"99.00\"},\"description\":\"now described\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.price.amount").value("99.00"))
                    .andExpect(jsonPath("$.price.currency").value("INR"))   // kept: nested merge
                    .andExpect(jsonPath("$.name").value("Widget"))          // untouched
                    .andExpect(jsonPath("$.description").value("now described"))
                    .andReturn();
            String etag = r.getResponse().getHeader(HttpHeaders.ETAG);
            mvc.perform(patch(p[0]).header(HttpHeaders.IF_MATCH, etag).contentType(MERGE_PATCH)
                            .content("{\"description\":null}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.description").doesNotExist());   // null removes
        }

        @Test
        void patchRejectsReadOnlyInvalidAndWrongMediaType() throws Exception {
            String[] p = create();
            mvc.perform(patch(p[0]).header(HttpHeaders.IF_MATCH, p[1]).contentType(MERGE_PATCH).content("{\"sku\":\"X\"}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("GEN-400-004"));
            mvc.perform(patch(p[0]).header(HttpHeaders.IF_MATCH, p[1]).contentType(MERGE_PATCH).content("{\"name\":null}"))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.errors[0].field").value("name"));
            mvc.perform(patch(p[0]).header(HttpHeaders.IF_MATCH, p[1]).contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isUnsupportedMediaType());
        }

        @Test
        void illegalStatusTransitionIs422() throws Exception {
            String[] p = create();
            MvcResult r = mvc.perform(patch(p[0]).header(HttpHeaders.IF_MATCH, p[1]).contentType(MERGE_PATCH)
                            .content("{\"status\":\"DISCONTINUED\"}"))
                    .andExpect(status().isOk()).andReturn();
            mvc.perform(patch(p[0]).header(HttpHeaders.IF_MATCH, r.getResponse().getHeader(HttpHeaders.ETAG))
                            .contentType(MERGE_PATCH).content("{\"status\":\"ACTIVE\"}"))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.errorCode").value("PRD-422-001"));
        }

        @Test
        void deleteIsSoftAndSkuStaysReserved() throws Exception {
            String[] p = create();
            JsonNode created = json.readTree(mvc.perform(get(p[0])).andReturn().getResponse().getContentAsString());
            mvc.perform(delete(p[0])).andExpect(status().isPreconditionRequired());
            mvc.perform(delete(p[0]).header(HttpHeaders.IF_MATCH, p[1])).andExpect(status().isNoContent());
            mvc.perform(get(p[0])).andExpect(status().isNotFound());
            mvc.perform(post("/v1/products").contentType(MediaType.APPLICATION_JSON)
                            .content(createBody(created.get("sku").asText())))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.errorCode").value("PRD-409-001"));
        }
    }

    @Nested
    @DisplayName("Cross-cutting")
    class CrossCutting {

        @Test
        void requestIdIsEchoedWhenSafeAndReplacedWhenNot() throws Exception {
            mvc.perform(get(SEEDED).header("X-Request-Id", "partner-abc-12345"))
                    .andExpect(header().string("X-Request-Id", "partner-abc-12345"));
            MvcResult r = mvc.perform(get(SEEDED).header("X-Request-Id", "evil\r\nINJECTED"))
                    .andReturn();
            assertThat(r.getResponse().getHeader("X-Request-Id")).doesNotContain("INJECTED");
        }

        @Test
        void apiRootAndOpenApiAreServed() throws Exception {
            mvc.perform(get("/v1").header(HttpHeaders.AUTHORIZATION, ""))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.links.products").value("http://localhost/v1/products"));
            mvc.perform(get("/v3/api-docs/public-v1"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.info.title").value("Partner API"))
                    .andExpect(jsonPath("$.components.schemas.Problem").exists())
                    .andExpect(jsonPath("$.paths['/v1/products'].post.responses['422']['$ref']")
                            .value("#/components/responses/UnprocessableEntity"))
                    .andExpect(jsonPath("$.paths['/v1/products'].get.responses['500']").exists());
        }
    }
}

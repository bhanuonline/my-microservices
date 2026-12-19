package com.example.partnerapi.security;

import com.example.partnerapi.support.TestTokens;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.example.partnerapi.support.TestTokens.ACME;
import static com.example.partnerapi.support.TestTokens.GLOBEX;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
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
 * Authentication, authorization and tenant-isolation tests. Tokens are real RS256 JWTs
 * (see {@link TestTokens}) validated by the production validator chain.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestTokens.class)
class SecurityIntegrationTest {

    private static final String ACME_PRODUCT = "/v1/products/0b6c1d3e-6f4a-4c43-9d8e-2a1f6f0b1a01";
    private static final String GLOBEX_PRODUCT = "/v1/products/0b6c1d3e-6f4a-4c43-9d8e-2a1f6f0b1a04";

    @Autowired MockMvc mvc;

    private static MockHttpServletRequestBuilder bearer(MockHttpServletRequestBuilder req, String token) {
        return req.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
    }

    private static MockHttpServletRequestBuilder basic(MockHttpServletRequestBuilder req, String user, String pass) {
        return req.with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors
                .httpBasic(user, pass));
    }

    private static String rw(String partner) {
        return TestTokens.partner(partner, "products.read products.write");
    }

    @Nested
    @DisplayName("OAuth2 bearer authentication (401)")
    class Authentication {

        @Test
        void missingTokenIs401WithBareBearerChallenge() throws Exception {
            mvc.perform(get("/v1/products"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer realm=\"partner-api\""))
                    .andExpect(jsonPath("$.errorCode").value("SEC-401-001"))
                    .andExpect(jsonPath("$.traceId").isNotEmpty());
        }

        @Test
        void malformedTokenIs401InvalidToken() throws Exception {
            assertInvalidToken("not.a.jwt");
        }

        @Test
        void unsignedAlgNoneTokenIsRejected() throws Exception {
            // {"alg":"none"}.{"sub":"partner-acme",...}. — classic signature-bypass attempt
            assertInvalidToken("eyJhbGciOiJub25lIn0.eyJzdWIiOiJwYXJ0bmVyLWFjbWUiLCJjbGllbnRfaWQiOiJwYXJ0bmVyLWFjbWUiLCJzY29wZSI6InByb2R1Y3RzLnJlYWQifQ.");
        }

        @Test
        void tokenSignedByUntrustedKeyIsRejected() throws Exception {
            assertInvalidToken(TestTokens.signedByUnknownKey());
        }

        @Test
        void expiredTokenIsRejectedBeyondClockSkew() throws Exception {
            Instant past = Instant.now().minusSeconds(600);
            assertInvalidToken(TestTokens.partnerWith(c -> c.issuedAt(past).notBefore(past).expiresAt(past.plusSeconds(60))));
        }

        @Test
        void tokenFromAnotherIssuerIsRejected() throws Exception {
            assertInvalidToken(TestTokens.partnerWith(c -> c.issuer("https://evil.example.com")));
        }

        @Test
        void tokenForAnotherAudienceIsRejected() throws Exception {
            // e.g. a valid token minted for the auth-server admin API, replayed here
            assertInvalidToken(TestTokens.partnerWith(c -> c.audience(List.of("api-admin"))));
        }

        @Test
        void endUserTokenIsRejected_onlyClientCredentials() throws Exception {
            assertInvalidToken(TestTokens.partnerWith(c -> c.subject("alice")));
        }

        @Test
        void tokenWithoutClientIdIsRejected() throws Exception {
            assertInvalidToken(TestTokens.partnerWith(c -> c.claims(claims -> claims.remove("client_id"))));
        }

        @Test
        void keySourceOutageIs503NotA401OrBare500() throws Exception {
            mvc.perform(bearer(get("/v1/products"), TestTokens.KEY_SOURCE_OUTAGE))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(header().string(HttpHeaders.RETRY_AFTER, "5"))
                    .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.errorCode").value("SEC-503-001"));
        }

        @Test
        void basicCredentialsAreNotAcceptedOnPartnerApi() throws Exception {
            mvc.perform(basic(get("/v1/products"), "ops", "ops-password"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.errorCode").value("SEC-401-001"));
        }

        private void assertInvalidToken(String token) throws Exception {
            mvc.perform(bearer(get("/v1/products"), token))
                    .andExpect(status().isUnauthorized())
                    .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, containsString("error=\"invalid_token\"")))
                    .andExpect(jsonPath("$.errorCode").value("SEC-401-002"));
        }
    }

    @Nested
    @DisplayName("Scopes (403)")
    class Scopes {

        @Test
        void readOnlyTokenCanReadButNotWrite() throws Exception {
            String readOnly = TestTokens.partner(ACME, "products.read");
            mvc.perform(bearer(get(ACME_PRODUCT), readOnly)).andExpect(status().isOk());
            mvc.perform(bearer(post("/v1/products"), readOnly).contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isForbidden())
                    .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, containsString("error=\"insufficient_scope\"")))
                    .andExpect(jsonPath("$.errorCode").value("SEC-403-001"));
        }

        @Test
        void scopeIsCheckedBeforeTheBodyIsEvenValidated() throws Exception {
            // An invalid body from an unauthorised caller must not reveal validation rules.
            mvc.perform(bearer(post("/v1/products"), TestTokens.partner(ACME, "products.read"))
                            .contentType(MediaType.APPLICATION_JSON).content("{\"bogus\":1}"))
                    .andExpect(status().isForbidden());
        }

        @Test
        void tokenWithNoProductScopesCannotRead() throws Exception {
            mvc.perform(bearer(get("/v1/products"), TestTokens.partner(ACME, "orders.read")))
                    .andExpect(status().isForbidden());
        }
    }

    @Nested
    @DisplayName("Object-level authorization / tenant isolation")
    class Ownership {

        @Test
        void partnerCannotReadAnotherPartnersProduct_404NotLeaking403() throws Exception {
            mvc.perform(bearer(get(GLOBEX_PRODUCT), rw(ACME)))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.errorCode").value("PRD-404-001"));
            mvc.perform(bearer(get(GLOBEX_PRODUCT), rw(GLOBEX))).andExpect(status().isOk());
        }

        @Test
        void partnerCannotModifyOrDeleteAnotherPartnersProduct() throws Exception {
            String body = """
                    {"name":"pwned","category":"APPAREL","price":{"amount":"1.00","currency":"INR"},"stockQuantity":1,"status":"ACTIVE"}""";
            mvc.perform(bearer(put(GLOBEX_PRODUCT), rw(ACME)).header(HttpHeaders.IF_MATCH, "*")
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isNotFound());
            mvc.perform(bearer(patch(GLOBEX_PRODUCT), rw(ACME)).header(HttpHeaders.IF_MATCH, "*")
                            .contentType("application/merge-patch+json").content("{\"name\":\"pwned\"}"))
                    .andExpect(status().isNotFound());
            mvc.perform(bearer(delete(GLOBEX_PRODUCT), rw(ACME)).header(HttpHeaders.IF_MATCH, "*"))
                    .andExpect(status().isNotFound());
            mvc.perform(bearer(get(GLOBEX_PRODUCT), rw(GLOBEX)))
                    .andExpect(jsonPath("$.name").value(not("pwned")));
        }

        @Test
        void searchOnlyReturnsOwnProducts() throws Exception {
            mvc.perform(bearer(get("/v1/products?size=100"), rw(GLOBEX)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data[*].sku", hasItem("TS-BLK-M")))
                    .andExpect(jsonPath("$.data[*].sku", not(hasItem("LAP-PRO-14"))));
        }

        @Test
        void skuUniquenessIsPerPartner() throws Exception {
            String sku = "SHARED-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
            String body = """
                    {"sku":"%s","name":"Shared","category":"TOOLS","price":{"amount":"5.00","currency":"INR"},"stockQuantity":1}
                    """.formatted(sku);
            mvc.perform(bearer(post("/v1/products"), rw(ACME)).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isCreated());
            mvc.perform(bearer(post("/v1/products"), rw(GLOBEX)).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isCreated());
            mvc.perform(bearer(post("/v1/products"), rw(GLOBEX)).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isConflict());
        }

        @Test
        void ownerCannotBeSetByTheClient() throws Exception {
            String body = """
                    {"sku":"X-OWN-1","name":"n","category":"TOOLS","price":{"amount":"1.00","currency":"INR"},
                     "stockQuantity":1,"ownerId":"partner-globex"}""";
            mvc.perform(bearer(post("/v1/products"), rw(ACME)).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("GEN-400-002"));
        }
    }

    @Nested
    @DisplayName("HTTP Basic on /internal")
    class Internal {

        @Test
        void noCredentialsIs401WithBasicChallenge() throws Exception {
            mvc.perform(get("/internal/v1/stats"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, containsString("Basic realm=\"partner-api-internal\"")))
                    .andExpect(jsonPath("$.errorCode").value("SEC-401-001"));
        }

        @Test
        void wrongPasswordAndUnknownUserGetTheSameAnswer() throws Exception {
            mvc.perform(basic(get("/internal/v1/stats"), "ops", "wrong"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.errorCode").value("SEC-401-003"))
                    .andExpect(jsonPath("$.detail").value("Invalid username or password"));
            mvc.perform(basic(get("/internal/v1/stats"), "nobody", "wrong"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.detail").value("Invalid username or password"));
        }

        @Test
        void bearerTokenIsNotAcceptedOnInternal() throws Exception {
            mvc.perform(bearer(get("/internal/v1/stats"), rw(ACME)))
                    .andExpect(status().isUnauthorized());
        }

        @Test
        void opsCanReadStatsAcrossPartners() throws Exception {
            mvc.perform(basic(get("/internal/v1/stats"), "ops", "ops-password"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.productsByPartner['partner-acme']").exists())
                    .andExpect(jsonPath("$.productsByPartner['partner-globex']").exists());
        }

        @Test
        void restoreNeedsOpsAdminRole_andRestoresADeletedProduct() throws Exception {
            String sku = "RST-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
            MvcResult created = mvc.perform(bearer(post("/v1/products"), rw(ACME)).contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"sku":"%s","name":"n","category":"TOOLS","price":{"amount":"1.00","currency":"INR"},"stockQuantity":1}
                                    """.formatted(sku)))
                    .andExpect(status().isCreated()).andReturn();
            String location = created.getResponse().getHeader(HttpHeaders.LOCATION);
            String id = location.substring(location.lastIndexOf('/') + 1);
            mvc.perform(bearer(delete(location), rw(ACME)).header(HttpHeaders.IF_MATCH, "\"0\""))
                    .andExpect(status().isNoContent());

            mvc.perform(basic(post("/internal/v1/products/" + id + "/restore"), "ops", "ops-password"))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.errorCode").value("SEC-403-002"));
            mvc.perform(basic(post("/internal/v1/products/" + id + "/restore"), "ops-admin", "ops-admin-password"))
                    .andExpect(status().isNoContent());
            mvc.perform(bearer(get(location), rw(ACME)))
                    .andExpect(status().isOk())
                    .andExpect(header().string(HttpHeaders.ETAG, "\"2\""));   // restore bumped the version
            mvc.perform(basic(post("/internal/v1/products/" + id + "/restore"), "ops-admin", "ops-admin-password"))
                    .andExpect(status().isNotFound());                        // nothing deleted to restore
        }
    }

    @Nested
    @DisplayName("Surface & headers")
    class Surface {

        @Test
        void publicEndpointsNeedNoCredentials() throws Exception {
            mvc.perform(get("/v1")).andExpect(status().isOk());
            mvc.perform(get("/actuator/health")).andExpect(status().isOk());
            mvc.perform(get("/v3/api-docs/public-v1")).andExpect(status().isOk());
        }

        @Test
        void everythingElseIs404EvenForAuthenticatedCallers() throws Exception {
            mvc.perform(get("/actuator/env")).andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.errorCode").value("GEN-404-001"));
            mvc.perform(bearer(get("/admin"), rw(ACME))).andExpect(status().isNotFound());
        }

        @Test
        void securityHeadersAreSetAndNoSessionIsCreated() throws Exception {
            mvc.perform(bearer(get(ACME_PRODUCT), rw(ACME)))
                    .andExpect(status().isOk())
                    .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                    .andExpect(header().string("X-Frame-Options", "DENY"))
                    .andExpect(header().string("Referrer-Policy", "no-referrer"))
                    .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
        }

        @Test
        void openApiDocumentsSchemesAndPerOperationScopes() throws Exception {
            mvc.perform(get("/v3/api-docs/public-v1"))
                    .andExpect(jsonPath("$.components.securitySchemes.oauth2.flows.clientCredentials.tokenUrl")
                            .value("http://localhost:8095/oauth2/token"))
                    .andExpect(jsonPath("$.paths['/v1/products'].post.security[0].oauth2[0]").value("products.write"))
                    .andExpect(jsonPath("$.paths['/v1/products'].get.security[0].oauth2[0]").value("products.read"))
                    .andExpect(jsonPath("$.paths['/v1/products'].get.responses['403']").exists())
                    .andExpect(jsonPath("$.paths['/v1'].get.security").isEmpty())
                    // the injected partner id is not a client parameter
                    .andExpect(jsonPath("$.paths['/v1/products'].post.parameters").doesNotExist());
            mvc.perform(get("/v3/api-docs/internal"))
                    .andExpect(jsonPath("$.paths['/internal/v1/stats'].get.security[0].basicAuth").exists());
        }
    }
}

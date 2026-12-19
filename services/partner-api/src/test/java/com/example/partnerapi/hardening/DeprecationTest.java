package com.example.partnerapi.hardening;

import com.example.demo.deprecation.LegacyController;
import com.example.partnerapi.support.TestTokens;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** {@code @ApiDeprecated} → RFC 9745 / RFC 8594 headers and {@code deprecated: true} in OpenAPI. */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestTokens.class, LegacyController.class})
class DeprecationTest {

    @Autowired MockMvc mvc;

    @Test
    void deprecatedEndpointAnnouncesItsSunset() throws Exception {
        mvc.perform(get("/v1/legacy-ping").header("Authorization", "Bearer " + TestTokens.partner(TestTokens.ACME, "orders.read")))
                .andExpect(status().isOk())
                .andExpect(header().string("Deprecation", "@1798675200"))
                .andExpect(header().string("Sunset", "Wed, 30 Jun 2027 00:00:00 GMT"))
                .andExpect(header().string("Link",
                        "<https://developer.example.com/migrations/legacy-ping>; rel=\"deprecation\"; type=\"text/html\""));
    }

    @Test
    void currentEndpointsCarryNoDeprecationHeaders() throws Exception {
        mvc.perform(get("/v1")).andExpect(header().doesNotExist("Deprecation")).andExpect(header().doesNotExist("Sunset"));
    }

    @Test
    void openApiMarksTheOperationDeprecated() throws Exception {
        mvc.perform(get("/v3/api-docs/public-v1"))
                .andExpect(jsonPath("$.paths['/v1/legacy-ping'].get.deprecated").value(true))
                .andExpect(jsonPath("$.paths['/v1/orders'].get.deprecated").doesNotExist())
                .andExpect(jsonPath("$.paths['/v1/legacy-ping'].get.responses['410']").exists());
    }
}

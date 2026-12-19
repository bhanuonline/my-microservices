package com.example.partnerapi.api.v2;

import com.example.partnerapi.api.v1.ApiRootController.ApiRoot;
import com.example.partnerapi.security.PublicEndpoint;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * {@code GET /v2}: entry point of v2. v2 contains only the resources that changed (products);
 * every other resource is unchanged and is linked at its v1 URL. A major version is a new
 * contract for what <i>changed</i>, not a copy of everything.
 */
@RestController
@Tag(name = "Meta", description = "API discovery")
public class ApiRootV2Controller {

    /** @return links to the v2 resources and to the unchanged v1 ones */
    @GetMapping(path = "/v2", produces = MediaType.APPLICATION_JSON_VALUE)
    @PublicEndpoint
    @Operation(operationId = "getApiRoot", summary = "API entry point",
            description = "Links to every top-level resource. Resources without a v2 are linked at their v1 URL.")
    public ApiRoot root() {
        String base = ServletUriComponentsBuilder.fromCurrentContextPath().build().toUriString();
        Map<String, String> links = new LinkedHashMap<>();
        links.put("self", base + "/v2");
        links.put("products", base + "/v2/products");
        links.put("orders", base + "/v1/orders");
        links.put("reports", base + "/v1/reports");
        links.put("webhooks", base + "/v1/webhooks");
        links.put("openapi", base + "/v3/api-docs/public-v2");
        links.put("docs", base + "/swagger-ui.html");
        return new ApiRoot("Partner API", "v2", links);
    }
}

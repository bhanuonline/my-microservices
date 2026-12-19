package com.example.partnerapi.api.v1;

import com.example.partnerapi.security.PublicEndpoint;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * {@code GET /v1} – the API entry point. Lists top-level resources and documentation so a
 * client can discover the API from one well-known URL (a light form of HATEOAS).
 * Public: it reveals nothing a client could not read in the published documentation.
 */
@RestController
@Tag(name = "Meta", description = "API discovery")
public class ApiRootController {

    /**
     * @param name    API name
     * @param version major version of this API
     * @param links   relation name → absolute URL
     */
    @Schema(description = "API entry point")
    public record ApiRoot(
            @Schema(example = "Partner API") String name,
            @Schema(example = "v1") String version,
            Map<String, String> links) {
    }

    /** @return the entry point with links to resources and docs */
    @GetMapping(path = "/v1", produces = MediaType.APPLICATION_JSON_VALUE)
    @PublicEndpoint
    @Operation(operationId = "getApiRoot", summary = "API entry point", description = "Links to every top-level resource and to the documentation.")
    public ApiRoot root() {
        String base = ServletUriComponentsBuilder.fromCurrentContextPath().build().toUriString();
        Map<String, String> links = new LinkedHashMap<>();
        links.put("self", base + "/v1");
        links.put("products", base + "/v1/products");
        links.put("orders", base + "/v1/orders");
        links.put("reports", base + "/v1/reports");
        links.put("openapi", base + "/v3/api-docs/public-v1");
        links.put("docs", base + "/swagger-ui.html");
        return new ApiRoot("Partner API", "v1", links);
    }
}

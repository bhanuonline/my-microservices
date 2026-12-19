package com.example.partnerapi.api.internal;

import com.example.partnerapi.security.Scopes;
import com.example.partnerapi.service.OpsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.UUID;

/**
 * {@code /internal/v1} – operator endpoints, authenticated with HTTP Basic.
 *
 * <p>Two roles show least privilege: {@code OPS} may read, {@code OPS_ADMIN} may also change
 * data. Not part of the partner-facing contract; documented in the separate {@code internal}
 * OpenAPI group.
 */
@RestController
@RequestMapping(path = "/internal/v1", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Operations", description = "Operator endpoints (HTTP Basic)")
@SecurityRequirement(name = "basicAuth")
public class OpsController {

    private final OpsService ops;

    /** @param ops operator use cases */
    public OpsController(OpsService ops) {
        this.ops = ops;
    }

    /** @return product counts across all partners */
    @GetMapping("/stats")
    @PreAuthorize(Scopes.HAS_ROLE_OPS)
    @Operation(operationId = "getCatalogueStats", summary = "Catalogue statistics", description = "Live products per partner and status, plus deleted count. Role: OPS.")
    @ApiResponse(responseCode = "200", description = "Statistics")
    @ApiResponse(responseCode = "401", ref = "#/components/responses/Unauthorized")
    @ApiResponse(responseCode = "403", ref = "#/components/responses/Forbidden")
    public OpsService.Stats stats() {
        return ops.stats();
    }

    /**
     * @param id       product id
     * @param operator authenticated operator
     * @return 204
     */
    @PostMapping("/products/{id}/restore")
    @PreAuthorize(Scopes.HAS_ROLE_OPS_ADMIN)
    @Operation(operationId = "restoreProduct", summary = "Restore a deleted product", description = "Undoes a soft delete. Role: OPS_ADMIN.")
    @ApiResponse(responseCode = "204", description = "Restored")
    @ApiResponse(responseCode = "401", ref = "#/components/responses/Unauthorized")
    @ApiResponse(responseCode = "403", ref = "#/components/responses/Forbidden")
    @ApiResponse(responseCode = "404", ref = "#/components/responses/NotFound")
    public ResponseEntity<Void> restore(@PathVariable UUID id, Principal operator) {
        ops.restore(operator.getName(), id);
        return ResponseEntity.noContent().build();
    }
}

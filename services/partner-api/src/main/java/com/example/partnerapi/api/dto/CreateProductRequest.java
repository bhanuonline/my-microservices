package com.example.partnerapi.api.dto;

import com.example.partnerapi.domain.ProductStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code POST /v1/products}.
 *
 * <p>Contains only client-settable fields. Server-owned members ({@code id}, timestamps,
 * version) are absent, and because unknown JSON members are rejected, a client cannot set
 * them by sending them anyway (mass-assignment protection, OWASP API3).
 *
 * @param sku           immutable stock-keeping unit, unique forever
 * @param name          display name
 * @param description   optional long text
 * @param category      catalogue category, upper snake case
 * @param price         list price
 * @param stockQuantity units available
 * @param status        initial status; defaults to {@code DRAFT}
 */
@Schema(description = "Product to create")
public record CreateProductRequest(
        @Schema(example = "LAP-PRO-16", description = "Upper-case letters, digits and dashes. Cannot be changed later.")
        @NotBlank @Size(max = 40) @Pattern(regexp = "[A-Z0-9][A-Z0-9-]*", message = "must contain only A-Z, 0-9 and '-'")
        String sku,

        @Schema(example = "Laptop Pro 16")
        @NotBlank @Size(max = 200)
        String name,

        @Schema(example = "16-inch laptop, 32 GB RAM")
        @Size(max = 2000)
        String description,

        @Schema(example = "ELECTRONICS")
        @NotBlank @Size(max = 60) @Pattern(regexp = "[A-Z][A-Z_]*", message = "must be UPPER_SNAKE_CASE")
        String category,

        @NotNull @Valid
        Money price,

        @Schema(example = "10")
        @NotNull @PositiveOrZero @Max(1_000_000)
        Integer stockQuantity,

        @Schema(example = "DRAFT", defaultValue = "DRAFT")
        ProductStatus status) {

    /** Applies defaults for optional members. */
    public CreateProductRequest {
        status = status == null ? ProductStatus.DRAFT : status;
    }
}

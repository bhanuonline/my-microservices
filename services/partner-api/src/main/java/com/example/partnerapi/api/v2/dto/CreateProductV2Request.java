package com.example.partnerapi.api.v2.dto;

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
 * Body of {@code POST /v2/products}. Same rules as v1, money in minor units.
 *
 * @param sku           immutable stock-keeping unit
 * @param name          display name
 * @param description   optional description
 * @param category      UPPER_SNAKE_CASE category
 * @param price         price
 * @param stockQuantity initial stock
 * @param status        initial status, default {@code DRAFT}
 */
@Schema(name = "CreateProductRequest")
public record CreateProductV2Request(
        @Schema(example = "LAP-PRO-16", description = "Upper-case letters, digits and dashes. Cannot be changed later.")
        @NotBlank @Size(max = 40) @Pattern(regexp = "[A-Z0-9][A-Z0-9-]*", message = "must contain only A-Z, 0-9 and '-'")
        String sku,
        @Schema(example = "Laptop Pro 16") @NotBlank @Size(max = 200) String name,
        @Schema(example = "16-inch laptop, 32 GB RAM") @Size(max = 2000) String description,
        @Schema(example = "ELECTRONICS")
        @NotBlank @Size(max = 60) @Pattern(regexp = "[A-Z][A-Z_]*", message = "must be UPPER_SNAKE_CASE")
        String category,
        @NotNull @Valid MoneyV2 price,
        @Schema(example = "10") @NotNull @PositiveOrZero @Max(1_000_000) Integer stockQuantity,
        @Schema(example = "DRAFT", defaultValue = "DRAFT") ProductStatus status) {
}

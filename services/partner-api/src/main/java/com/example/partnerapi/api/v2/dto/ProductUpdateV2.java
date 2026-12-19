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
 * The writable state of a product in v2: what a merge patch applies to. Send any subset.
 *
 * @param name          display name
 * @param description   optional description; {@code null} clears it
 * @param category      UPPER_SNAKE_CASE category
 * @param price         price; nested members merge, so {@code {"price":{"amountMinor":900}}} keeps the currency
 * @param stockQuantity units in stock
 * @param status        lifecycle status
 */
@Schema(name = "ProductUpdate", description = "Writable members of a product. A merge patch sends any subset.")
public record ProductUpdateV2(
        @Schema(example = "Laptop Pro 14 (2026)") @NotBlank @Size(max = 200) String name,
        @Size(max = 2000) String description,
        @Schema(example = "ELECTRONICS")
        @NotBlank @Size(max = 60) @Pattern(regexp = "[A-Z][A-Z_]*", message = "must be UPPER_SNAKE_CASE")
        String category,
        @NotNull @Valid MoneyV2 price,
        @Schema(example = "5") @NotNull @PositiveOrZero @Max(1_000_000) Integer stockQuantity,
        @Schema(example = "ACTIVE") @NotNull ProductStatus status) {
}

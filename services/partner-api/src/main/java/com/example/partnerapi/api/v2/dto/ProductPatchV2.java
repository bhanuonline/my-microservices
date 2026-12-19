package com.example.partnerapi.api.v2.dto;

import com.example.partnerapi.domain.ProductStatus;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Documentation of the {@code PATCH /v2/products/{id}} body: every member optional, and
 * {@code description} nullable ({@code null} clears it). Never bound: the server merges the raw
 * patch into {@link ProductUpdateV2} and validates that.
 * <p>
 * It exists because a merge patch body must not have required members: generated clients send
 * {@code null} for unset required members, which would clear or reject data the caller never
 * meant to touch.
 *
 * @param name          display name
 * @param description   description; {@code null} clears it
 * @param category      UPPER_SNAKE_CASE category
 * @param price         price; nested members merge
 * @param stockQuantity units in stock
 * @param status        lifecycle status
 */
@Schema(name = "ProductPatch", description = "Merge patch for a product: send only the members to change. `null` clears `description`.")
public record ProductPatchV2(
        @Schema(example = "Laptop Pro 14 (2026)", maxLength = 200) String name,
        @Schema(nullable = true, maxLength = 2000) String description,
        @Schema(example = "ELECTRONICS", maxLength = 60, pattern = "[A-Z][A-Z_]*") String category,
        MoneyPatchV2 price,
        @Schema(example = "5", maximum = "1000000") Integer stockQuantity,
        @Schema(example = "ACTIVE") ProductStatus status) {

    /**
     * @param amountMinor new amount in minor units
     * @param currency    new currency (omit to keep it)
     */
    @Schema(name = "MoneyPatch", description = "Partial money: omitted members keep their value.")
    public record MoneyPatchV2(@Schema(example = "119900", maximum = "999999999999999") Long amountMinor,
                               @Schema(example = "INR", pattern = "^[A-Z]{3}$") String currency) {
    }
}

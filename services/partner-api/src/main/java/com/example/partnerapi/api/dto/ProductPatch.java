package com.example.partnerapi.api.dto;

import com.example.partnerapi.domain.ProductStatus;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Documentation of the {@code PATCH /v1/products/{id}} body (see {@code ProductPatchV2} for why
 * a patch body has its own schema with no required members). Never bound.
 *
 * @param name          display name
 * @param description   description; {@code null} clears it
 * @param category      UPPER_SNAKE_CASE category
 * @param price         price; nested members merge
 * @param stockQuantity units in stock
 * @param status        lifecycle status
 */
@Schema(name = "ProductPatch", description = "Merge patch for a product: send only the members to change. `null` clears `description`.")
public record ProductPatch(
        @Schema(example = "Laptop Pro 14 (2026)", maxLength = 200) String name,
        @Schema(nullable = true, maxLength = 2000) String description,
        @Schema(example = "ELECTRONICS", maxLength = 60, pattern = "[A-Z][A-Z_]*") String category,
        MoneyPatch price,
        @Schema(example = "5", maximum = "1000000") Integer stockQuantity,
        @Schema(example = "ACTIVE") ProductStatus status) {

    /**
     * @param amount   new amount (decimal string)
     * @param currency new currency (omit to keep it)
     */
    @Schema(name = "MoneyPatch", description = "Partial money: omitted members keep their value.")
    public record MoneyPatch(@Schema(type = "string", example = "49999.00", pattern = "^\\d{1,15}(\\.\\d{1,4})?$") String amount,
                             @Schema(example = "INR", pattern = "[A-Z]{3}") String currency) {
    }
}

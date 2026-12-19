package com.example.partnerapi.api.v2.dto;

import com.example.partnerapi.domain.ProductStatus;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.UUID;

/**
 * A product in v2. Same resource, id, ETag and data as v1: only the representation differs
 * ({@code price} is {@link MoneyV2}).
 *
 * @param id            product id (the same id in v1 and v2)
 * @param sku           stock-keeping unit
 * @param name          display name
 * @param description   optional description
 * @param category      UPPER_SNAKE_CASE category
 * @param price         price in minor units
 * @param stockQuantity units in stock
 * @param status        lifecycle status
 * @param createdAt     creation time
 * @param updatedAt     last change
 */
@Schema(name = "Product", description = "A product (v2 representation)")
public record ProductV2(
        @Schema(example = "0b6c1d3e-6f4a-4c43-9d8e-2a1f6f0b1a01") UUID id,
        @Schema(example = "LAP-PRO-14") String sku,
        @Schema(example = "Laptop Pro 14") String name,
        @Schema(example = "14-inch laptop, 16 GB RAM") String description,
        @Schema(example = "ELECTRONICS") String category,
        MoneyV2 price,
        @Schema(example = "25") int stockQuantity,
        @Schema(example = "ACTIVE") ProductStatus status,
        @Schema(example = "2026-12-16T10:15:30Z") Instant createdAt,
        @Schema(example = "2026-12-16T10:15:30Z") Instant updatedAt) {
}

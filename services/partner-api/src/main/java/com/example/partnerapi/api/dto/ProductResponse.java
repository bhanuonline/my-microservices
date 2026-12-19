package com.example.partnerapi.api.dto;

import com.example.partnerapi.domain.ProductStatus;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.UUID;

/**
 * Representation of a product returned to clients.
 *
 * <p>The version is <b>not</b> a body member: it is the {@code ETag} response header, which
 * is where HTTP caches and conditional requests expect it.
 *
 * @param id            public identifier (UUID)
 * @param sku           stock-keeping unit
 * @param name          display name
 * @param description   long text; omitted when empty
 * @param category      catalogue category
 * @param price         list price
 * @param stockQuantity units available
 * @param status        lifecycle status
 * @param createdAt     creation time, UTC
 * @param updatedAt     last modification time, UTC
 */
@Schema(description = "A product")
public record ProductResponse(
        @Schema(example = "0b6c1d3e-6f4a-4c43-9d8e-2a1f6f0b1a01") UUID id,
        @Schema(example = "LAP-PRO-14") String sku,
        @Schema(example = "Laptop Pro 14") String name,
        @Schema(example = "14-inch laptop, 16 GB RAM") String description,
        @Schema(example = "ELECTRONICS") String category,
        Money price,
        @Schema(example = "25") int stockQuantity,
        @Schema(example = "ACTIVE") ProductStatus status,
        @Schema(example = "2026-12-16T10:15:30Z") Instant createdAt,
        @Schema(example = "2026-12-16T10:15:30Z") Instant updatedAt) {
}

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
 * Full mutable state of a product: body of {@code PUT /v1/products/{id}}, and the document a
 * {@code PATCH} merge-patch is applied to.
 *
 * <p>{@code PUT} semantics are <i>replace</i>: every required member must be present, and an
 * omitted optional member (e.g. {@code description}) is cleared. {@code sku} is not here: it is
 * immutable after creation.
 *
 * @param name          display name
 * @param description   optional long text; omitted/null clears it
 * @param category      catalogue category
 * @param price         list price
 * @param stockQuantity units available
 * @param status        lifecycle status; must be a legal transition from the current one
 */
@Schema(description = "Complete replacement state of a product (sku is immutable and not included)")
public record ReplaceProductRequest(
        @Schema(example = "Laptop Pro 14 (2026)")
        @NotBlank @Size(max = 200)
        String name,

        @Size(max = 2000)
        String description,

        @Schema(example = "ELECTRONICS")
        @NotBlank @Size(max = 60) @Pattern(regexp = "[A-Z][A-Z_]*", message = "must be UPPER_SNAKE_CASE")
        String category,

        @NotNull @Valid
        Money price,

        @Schema(example = "5")
        @NotNull @PositiveOrZero @Max(1_000_000)
        Integer stockQuantity,

        @Schema(example = "ACTIVE")
        @NotNull
        ProductStatus status) {
}

package com.example.partnerapi.api.dto.order;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

/**
 * Body of {@code POST /v1/orders}, and one element of a batch.
 *
 * <p>Clients send only <i>what</i> they want (product + quantity). Prices, names and totals
 * are always taken from the server's catalogue. Accepting client-sent prices would let a
 * caller set its own price.
 *
 * @param externalReference partner's own order number, for reconciliation (not unique)
 * @param shippingAddress   delivery address
 * @param items             1–50 lines, each product at most once
 */
@Schema(description = "Order to place")
public record CreateOrderRequest(
        @Schema(example = "PO-2026-000123")
        @Size(max = 64) @Pattern(regexp = "[A-Za-z0-9._/-]+", message = "must contain only letters, digits and . _ / -")
        String externalReference,

        @NotNull @Valid PostalAddress shippingAddress,

        @NotEmpty @Size(max = 50) List<@NotNull @Valid Line> items) {

    /**
     * @param productId one of your products (must be ACTIVE)
     * @param quantity  units, 1–1000
     */
    @Schema(name = "OrderLineRequest", description = "One order line")
    public record Line(
            @Schema(example = "0b6c1d3e-6f4a-4c43-9d8e-2a1f6f0b1a01") @NotNull UUID productId,
            @Schema(example = "2") @NotNull @Min(1) @Max(1000) Integer quantity) {
    }
}

package com.example.partnerapi.api.dto.order;

import com.example.partnerapi.api.dto.Money;
import com.example.partnerapi.domain.OrderStatus;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Representation of an order.
 *
 * <p>{@code links} is a light HATEOAS: besides {@code self} it contains exactly the actions
 * allowed in the current state ({@code cancel}, {@code ship}, {@code deliver}), so clients
 * can drive the workflow from the response instead of hard-coding the state machine.
 *
 * @param id                order id
 * @param externalReference partner's reference
 * @param status            lifecycle status
 * @param items             lines with snapshotted product data
 * @param total             sum of line totals
 * @param shippingAddress   delivery address
 * @param shipment          carrier data, once shipped
 * @param cancellation      reason and time, once cancelled
 * @param createdAt         placement time
 * @param updatedAt         last change
 * @param deliveredAt       delivery time, once delivered
 * @param links             {@code self} plus currently allowed actions
 */
@Schema(description = "An order")
public record OrderResponse(
        UUID id,
        @Schema(example = "PO-2026-000123") String externalReference,
        @Schema(example = "PLACED") OrderStatus status,
        List<Line> items,
        Money total,
        PostalAddress shippingAddress,
        Shipment shipment,
        Cancellation cancellation,
        Instant createdAt,
        Instant updatedAt,
        Instant deliveredAt,
        @Schema(example = "{\"self\":\"https://api.example.com/v1/orders/…\",\"cancel\":\"https://api.example.com/v1/orders/…/cancel\"}")
        Map<String, String> links) {

    /**
     * @param lineNo    1-based position
     * @param productId product ordered (may since have been deleted)
     * @param sku       SKU at order time
     * @param name      product name at order time
     * @param quantity  units
     * @param unitPrice price per unit at order time
     * @param lineTotal unitPrice × quantity
     */
    @Schema(name = "OrderLine", description = "Order line with product data as at order time")
    public record Line(int lineNo, UUID productId, String sku, String name, int quantity, Money unitPrice, Money lineTotal) {
    }

    /**
     * @param carrier        carrier
     * @param trackingNumber tracking number
     * @param shippedAt      when it shipped
     */
    @Schema(name = "Shipment")
    public record Shipment(String carrier, String trackingNumber, Instant shippedAt) {
    }

    /**
     * @param reason      why
     * @param cancelledAt when
     */
    @Schema(name = "Cancellation")
    public record Cancellation(String reason, Instant cancelledAt) {
    }
}

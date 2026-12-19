package com.example.partnerapi.api.dto.order;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Bodies of the order action endpoints. Actions are modelled as sub-resources
 * ({@code POST /v1/orders/{id}/cancel}) rather than {@code PATCH {"status": ...}}: each carries
 * its own data (a reason, a tracking number) and its own rules, and the URL says what happens.
 */
public final class OrderActions {

    private OrderActions() {
    }

    /** @param reason why the order is cancelled; kept for audit */
    @Schema(name = "CancelOrderRequest", description = "Cancel an order that has not shipped")
    public record Cancel(
            @Schema(example = "Customer changed their mind") @NotBlank @Size(max = 500) String reason) {
    }

    /**
     * @param carrier        carrier name
     * @param trackingNumber carrier tracking number
     */
    @Schema(name = "ShipOrderRequest", description = "Mark an order as shipped")
    public record Ship(
            @Schema(example = "BlueDart") @NotBlank @Size(max = 50) String carrier,
            @Schema(example = "BD123456789IN") @NotBlank @Pattern(regexp = "[A-Za-z0-9-]{4,64}",
                    message = "must be 4-64 letters, digits or dashes") String trackingNumber) {
    }
}

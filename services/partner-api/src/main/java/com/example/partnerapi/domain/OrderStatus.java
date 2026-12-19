package com.example.partnerapi.domain;

/**
 * Order lifecycle.
 *
 * <pre>
 *   PLACED ──ship──► SHIPPED ──deliver──► DELIVERED
 *     │
 *     └──cancel──► CANCELLED
 * </pre>
 *
 * Transitions happen only through action endpoints ({@code POST /v1/orders/{id}/cancel} ...),
 * never by writing {@code status} directly. Every action is legal from exactly one state, which
 * makes the API self-describing: an order's {@code links} list the actions allowed right now.
 */
public enum OrderStatus {
    /** Accepted, stock reserved. */
    PLACED,
    /** Handed to a carrier. */
    SHIPPED,
    /** Received by the customer. Terminal. */
    DELIVERED,
    /** Cancelled before shipping; stock returned. Terminal. */
    CANCELLED;

    /** @return whether {@code cancel} is allowed */
    public boolean canCancel() {
        return this == PLACED;
    }

    /** @return whether {@code ship} is allowed */
    public boolean canShip() {
        return this == PLACED;
    }

    /** @return whether {@code deliver} is allowed */
    public boolean canDeliver() {
        return this == SHIPPED;
    }
}

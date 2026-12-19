package com.example.partnerapi.webhook;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

import java.util.Arrays;

/**
 * Event types partners can subscribe to. On the wire they are {@code resource.verb} strings
 * ({@code order.shipped}), the common convention (Stripe, GitHub, Standard Webhooks).
 */
public enum WebhookEventType {
    /** An order was placed. */
    ORDER_PLACED("order.placed"),
    /** An order was cancelled. */
    ORDER_CANCELLED("order.cancelled"),
    /** An order was shipped. */
    ORDER_SHIPPED("order.shipped"),
    /** An order was delivered. */
    ORDER_DELIVERED("order.delivered"),
    /** A report or import job finished (SUCCEEDED, FAILED); replaces polling. */
    JOB_COMPLETED("job.completed"),
    /** Test event from {@code POST /v1/webhooks/{id}/ping}; always delivered, not subscribable. */
    PING("webhook.ping");

    private final String wireName;

    WebhookEventType(String wireName) {
        this.wireName = wireName;
    }

    /** @return the {@code resource.verb} name */
    @JsonValue
    public String wireName() {
        return wireName;
    }

    /**
     * @param value wire name
     * @return the type
     * @throws IllegalArgumentException for unknown names (Jackson turns it into a 400)
     */
    @JsonCreator
    public static WebhookEventType fromWire(String value) {
        return Arrays.stream(values()).filter(t -> t.wireName.equals(value)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("unknown event type"));
    }
}

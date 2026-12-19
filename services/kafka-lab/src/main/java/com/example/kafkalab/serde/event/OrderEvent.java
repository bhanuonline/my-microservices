package com.example.kafkalab.serde.event;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Order events — several types on ONE topic ({@code lab.serde.orders}), key = orderId so all events
 * of an order land on the same partition in order.
 *
 * <p>The type travels in the {@code __TypeId__} HEADER as a short logical name
 * ("orderCreated", ...), mapped to these classes on both sides (see {@code SerdeConfig.ORDER_TYPES}).
 * The payload itself is plain JSON without type info.
 */
public sealed interface OrderEvent permits OrderEvent.OrderCreated, OrderEvent.OrderPaid,
        OrderEvent.OrderShipped, OrderEvent.OrderCancelled {

    String orderId();

    Instant occurredAt();

    record OrderCreated(String orderId, String customerId, BigDecimal amount, List<String> items,
                        Instant occurredAt) implements OrderEvent {
    }

    record OrderPaid(String orderId, String paymentId, BigDecimal amount, Instant occurredAt) implements OrderEvent {
    }

    /** Deliberately has NO dedicated @KafkaHandler → goes to the default handler. */
    record OrderShipped(String orderId, String carrier, String trackingNo, Instant occurredAt) implements OrderEvent {
    }

    record OrderCancelled(String orderId, String reason, Instant occurredAt) implements OrderEvent {
    }
}

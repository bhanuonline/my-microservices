package com.example.kafkalab.serde.event;

import java.math.BigDecimal;
import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

/**
 * Payment events — the type is INSIDE the JSON: {@code {"type":"AUTHORIZED", ...}}.
 *
 * <p>No Kafka headers needed, so any producer (Node, Python, Go, kcat) can write these.
 * The consumer always deserializes to {@code PaymentEvent} and Jackson picks the subtype
 * from the {@code type} property.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
        @JsonSubTypes.Type(value = PaymentEvent.PaymentAuthorized.class, name = "AUTHORIZED"),
        @JsonSubTypes.Type(value = PaymentEvent.PaymentFailed.class, name = "FAILED")
})
public sealed interface PaymentEvent permits PaymentEvent.PaymentAuthorized, PaymentEvent.PaymentFailed {

    String paymentId();

    record PaymentAuthorized(String paymentId, String orderId, BigDecimal amount, String currency,
                             Instant occurredAt) implements PaymentEvent {
    }

    record PaymentFailed(String paymentId, String orderId, String errorCode, Instant occurredAt) implements PaymentEvent {
    }
}

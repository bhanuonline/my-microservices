package com.example.kafkalab.patterns;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

/**
 * Choreography saga: no coordinator. Three "services" (each its own consumer group) react to events on
 * one topic ({@code lab.patterns.saga}, key = orderId → all events of an order stay in order) and emit
 * new events.
 *
 * <pre>
 * order     : place → ORDER_PLACED
 * inventory : ORDER_PLACED      → STOCK_RESERVED | STOCK_REJECTED (sku starts with "oos")
 * payment   : STOCK_RESERVED    → PAYMENT_COMPLETED | PAYMENT_FAILED (amount > 1000)
 * order     : PAYMENT_COMPLETED → ORDER_CONFIRMED
 *             STOCK_REJECTED | PAYMENT_FAILED → ORDER_CANCELLED
 * inventory : PAYMENT_FAILED    → release reservation → STOCK_RELEASED     ← COMPENSATION
 * </pre>
 *
 * Wire format: {@code TYPE|orderId|sku|amount}. Each service ignores events it does not care about.
 * Compare with the ORCHESTRATED saga in order-service (OrderSagaOrchestrator + payment.commands/replies).
 */
@Component
public class ChoreographySaga {

    private final KafkaTemplate<String, String> template;
    private final Map<String, String> orderStatus = new ConcurrentHashMap<>();
    private final Map<String, String> reservations = new ConcurrentHashMap<>();
    private final Map<String, List<String>> timeline = new ConcurrentHashMap<>();

    public ChoreographySaga(KafkaTemplate<String, String> template) {
        this.template = template;
    }

    public String placeOrder(String sku, BigDecimal amount) {
        String orderId = "SO-" + UUID.randomUUID().toString().substring(0, 8);
        orderStatus.put(orderId, "PENDING");
        emit("order", "ORDER_PLACED", orderId, sku, amount.toPlainString());
        return orderId;
    }

    // ── inventory service ───────────────────────────────────────────────
    @KafkaListener(id = "saga-inventory", groupId = "lab-saga-inventory", topics = PatternsConfig.Topics.SAGA)
    public void inventory(ConsumerRecord<String, String> r) {
        Event e = Event.parse(r.value());
        switch (e.type()) {
            case "ORDER_PLACED" -> {
                if (e.sku().startsWith("oos")) {
                    emit("inventory", "STOCK_REJECTED", e);
                } else {
                    reservations.put(e.orderId(), "RESERVED");
                    emit("inventory", "STOCK_RESERVED", e);
                }
            }
            case "PAYMENT_FAILED" -> {
                // Compensating action: undo our local transaction. (Must be idempotent and must not fail
                // for business reasons — there is no "undo of the undo".)
                if (reservations.replace(e.orderId(), "RESERVED", "RELEASED")) {
                    emit("inventory", "STOCK_RELEASED", e);
                }
            }
            default -> { }
        }
    }

    // ── payment service ─────────────────────────────────────────────────
    @KafkaListener(id = "saga-payment", groupId = "lab-saga-payment", topics = PatternsConfig.Topics.SAGA)
    public void payment(ConsumerRecord<String, String> r) {
        Event e = Event.parse(r.value());
        if (e.type().equals("STOCK_RESERVED")) {
            emit("payment", new BigDecimal(e.amount()).compareTo(new BigDecimal("1000")) > 0
                    ? "PAYMENT_FAILED" : "PAYMENT_COMPLETED", e);
        }
    }

    // ── order service ───────────────────────────────────────────────────
    @KafkaListener(id = "saga-order", groupId = "lab-saga-order", topics = PatternsConfig.Topics.SAGA)
    public void order(ConsumerRecord<String, String> r) {
        Event e = Event.parse(r.value());
        switch (e.type()) {
            case "PAYMENT_COMPLETED" -> {
                orderStatus.put(e.orderId(), "CONFIRMED");
                emit("order", "ORDER_CONFIRMED", e);
            }
            case "STOCK_REJECTED", "PAYMENT_FAILED" -> {
                orderStatus.put(e.orderId(), "CANCELLED");
                emit("order", "ORDER_CANCELLED", e);
            }
            default -> { }
        }
    }

    public View view(String orderId) {
        return new View(orderId, orderStatus.get(orderId), reservations.get(orderId),
                List.copyOf(timeline.getOrDefault(orderId, List.of())));
    }

    private void emit(String service, String type, Event cause) {
        emit(service, type, cause.orderId(), cause.sku(), cause.amount());
    }

    private void emit(String service, String type, String orderId, String sku, String amount) {
        timeline.computeIfAbsent(orderId, k -> java.util.Collections.synchronizedList(new ArrayList<>()))
                .add(service + " → " + type);
        template.send(PatternsConfig.Topics.SAGA, orderId, type + "|" + orderId + "|" + sku + "|" + amount).join();
    }

    record Event(String type, String orderId, String sku, String amount) {
        static Event parse(String v) {
            String[] p = v.split("\\|");
            return new Event(p[0], p[1], p[2], p[3]);
        }
    }

    /** {@code timeline}: who emitted what, in order. */
    public record View(String orderId, String status, String reservation, List<String> timeline) {
    }
}

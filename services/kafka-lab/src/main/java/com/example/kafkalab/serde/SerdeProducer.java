package com.example.kafkalab.serde;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

import com.example.kafkalab.config.KafkaLabProperties;
import com.example.kafkalab.serde.event.OrderEvent;
import com.example.kafkalab.serde.event.PaymentEvent;

/** Typed sends (JSON serializers) and raw String sends (to craft bad/evolved payloads by hand). */
@Service
public class SerdeProducer {

    private final KafkaTemplate<String, Object> ordersTemplate;
    private final KafkaTemplate<String, Object> paymentsTemplate;
    private final KafkaTemplate<String, String> rawTemplate;
    private final String ordersTopic;
    private final String paymentsTopic;

    public SerdeProducer(@Qualifier("ordersJsonTemplate") KafkaTemplate<String, Object> ordersTemplate,
                         @Qualifier("paymentsJsonTemplate") KafkaTemplate<String, Object> paymentsTemplate,
                         KafkaTemplate<String, String> rawTemplate, // Phase 1's @Primary String template
                         KafkaLabProperties props) {
        this.ordersTemplate = ordersTemplate;
        this.paymentsTemplate = paymentsTemplate;
        this.rawTemplate = rawTemplate;
        this.ordersTopic = props.topics().serdeOrders().name();
        this.paymentsTopic = props.topics().serdePayments().name();
    }

    /** created → paid → shipped → cancelled for one order; same key → same partition → this order. */
    public List<Sent> orderFlow(String orderId) {
        String id = orderId == null || orderId.isBlank() ? "ORD-" + shortId() : orderId;
        Instant now = Instant.now();
        List<OrderEvent> events = List.of(
                new OrderEvent.OrderCreated(id, "CUST-7", new BigDecimal("149.90"), List.of("SKU-1", "SKU-2"), now),
                new OrderEvent.OrderPaid(id, "PAY-" + shortId(), new BigDecimal("149.90"), now.plusSeconds(1)),
                new OrderEvent.OrderShipped(id, "DHL", "TRK-" + shortId(), now.plusSeconds(2)),
                new OrderEvent.OrderCancelled(id, "customer request", now.plusSeconds(3)));
        return sendAll(ordersTemplate, ordersTopic, id, new ArrayList<>(events));
    }

    public List<Sent> paymentFlow(String orderId) {
        String id = orderId == null || orderId.isBlank() ? "ORD-" + shortId() : orderId;
        List<Object> events = List.of(
                new PaymentEvent.PaymentAuthorized("PAY-" + shortId(), id, new BigDecimal("20.00"), "EUR", Instant.now()),
                new PaymentEvent.PaymentFailed("PAY-" + shortId(), id, "INSUFFICIENT_FUNDS", Instant.now()));
        return sendAll(paymentsTemplate, paymentsTopic, id, events);
    }

    /**
     * Raw bytes on the wire, exactly as given. {@code typeId} (optional) becomes the {@code __TypeId__}
     * header — this is how a non-Spring producer would have to talk to the orders consumer.
     */
    public Sent raw(String target, String key, String typeId, String payload) {
        String topic = switch (target) {
            case "orders" -> ordersTopic;
            case "payments" -> paymentsTopic;
            default -> throw new IllegalArgumentException("target must be orders | payments");
        };
        ProducerRecord<String, String> record = new ProducerRecord<>(topic, key, payload);
        if (typeId != null && !typeId.isBlank()) {
            record.headers().add(SerdeLog.TYPE_ID_HEADER, typeId.getBytes(StandardCharsets.UTF_8));
        }
        RecordMetadata md = rawTemplate.send(record).join().getRecordMetadata();
        return new Sent("raw", md.partition(), md.offset());
    }

    private static List<Sent> sendAll(KafkaTemplate<String, Object> template, String topic, String key, List<Object> events) {
        List<CompletableFuture<Sent>> futures = new ArrayList<>();
        for (Object e : events) {
            // Sequential sends from one thread to one partition keep their order (idempotent producer).
            futures.add(template.send(topic, key, e).thenApply(r -> new Sent(e.getClass().getSimpleName(),
                    r.getRecordMetadata().partition(), r.getRecordMetadata().offset())));
        }
        return futures.stream().map(CompletableFuture::join).toList();
    }

    private static String shortId() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    public record Sent(String type, int partition, long offset) {
    }
}

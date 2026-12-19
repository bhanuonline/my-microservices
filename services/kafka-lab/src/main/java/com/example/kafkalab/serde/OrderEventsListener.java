package com.example.kafkalab.serde;

import org.springframework.kafka.annotation.KafkaHandler;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

import com.example.kafkalab.serde.event.OrderEvent.OrderCancelled;
import com.example.kafkalab.serde.event.OrderEvent.OrderCreated;
import com.example.kafkalab.serde.event.OrderEvent.OrderPaid;

/**
 * Class-level {@code @KafkaListener} + one {@code @KafkaHandler} per payload type.
 * The JSON deserializer has already turned the record into the right class (via the
 * {@code __TypeId__} header); Spring then picks the handler whose parameter type matches.
 *
 * <p>{@code OrderShipped} has no handler → {@link #unknown} ({@code isDefault = true}).
 * Without a default handler such a record would fail with "No method found for class ...".
 */
@Component
@KafkaListener(
        id = "serde-orders",
        groupId = "lab-serde-orders",
        topics = "${kafka-lab.topics.serde-orders.name}",
        containerFactory = "ordersJsonFactory")
public class OrderEventsListener {

    private static final String ID = "serde-orders";
    private final SerdeLog serdeLog;

    public OrderEventsListener(SerdeLog serdeLog) {
        this.serdeLog = serdeLog;
    }

    @KafkaHandler
    public void created(OrderCreated e, @Header(KafkaHeaders.RECEIVED_PARTITION) int partition,
                        @Header(KafkaHeaders.OFFSET) long offset) {
        serdeLog.received(ID, "created", e, partition, offset);
    }

    @KafkaHandler
    public void paid(OrderPaid e, @Header(KafkaHeaders.RECEIVED_PARTITION) int partition,
                     @Header(KafkaHeaders.OFFSET) long offset) {
        serdeLog.received(ID, "paid", e, partition, offset);
    }

    @KafkaHandler
    public void cancelled(OrderCancelled e, @Header(KafkaHeaders.RECEIVED_PARTITION) int partition,
                          @Header(KafkaHeaders.OFFSET) long offset) {
        serdeLog.received(ID, "cancelled", e, partition, offset);
    }

    @KafkaHandler(isDefault = true)
    public void unknown(Object e, @Header(KafkaHeaders.RECEIVED_PARTITION) int partition,
                        @Header(KafkaHeaders.OFFSET) long offset) {
        serdeLog.received(ID, "default", e, partition, offset);
    }
}

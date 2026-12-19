package com.example.kafkalab.serde;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import com.example.kafkalab.serde.event.PaymentEvent;
import com.example.kafkalab.serde.event.PaymentEvent.PaymentAuthorized;
import com.example.kafkalab.serde.event.PaymentEvent.PaymentFailed;

/**
 * One method for the whole sealed hierarchy; Jackson already built the right subtype from the
 * JSON "type" property. (Java 21 would use a pattern-matching switch; Java 17 → instanceof.)
 */
@Component
public class PaymentEventsListener {

    private static final String ID = "serde-payments";
    private final SerdeLog serdeLog;

    public PaymentEventsListener(SerdeLog serdeLog) {
        this.serdeLog = serdeLog;
    }

    @KafkaListener(
            id = ID,
            groupId = "lab-serde-payments",
            topics = "${kafka-lab.topics.serde-payments.name}",
            containerFactory = "paymentsJsonFactory")
    public void onPayment(ConsumerRecord<String, PaymentEvent> record) {
        PaymentEvent event = record.value();
        String handler;
        if (event instanceof PaymentAuthorized) {
            handler = "authorized";
        } else if (event instanceof PaymentFailed) {
            handler = "failed";
        } else {
            handler = "unexpected";
        }
        serdeLog.received(ID, handler, event, record.partition(), record.offset());
    }
}

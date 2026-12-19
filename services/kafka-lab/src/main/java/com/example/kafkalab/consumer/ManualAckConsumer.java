package com.example.kafkalab.consumer;

import java.time.Duration;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

/**
 * Manual acknowledgment.
 *
 * <ul>
 *   <li>{@code ack.acknowledge()} → commit offset+1 of this record (MANUAL_IMMEDIATE: right now).</li>
 *   <li>{@code ack.nack(sleep)} → do NOT commit; the container seeks this partition back to this
 *       record, the rest of the poll's records are discarded and re-fetched, and the consumer
 *       sleeps before polling again → this record is redelivered.</li>
 * </ul>
 *
 * <p>Demo rule: a value containing "nack" is nacked the FIRST time it is seen, acked on redelivery.
 *
 * <p>Gotcha: Kafka stores ONE offset per partition. Acking a later record commits past an earlier
 * record you never acked — there are no per-message acks like in RabbitMQ.
 */
@Component
public class ManualAckConsumer {

    private static final Logger log = LoggerFactory.getLogger(ManualAckConsumer.class);

    private final ConsumptionLog consumptionLog;
    private final Set<String> nackedOnce = ConcurrentHashMap.newKeySet();

    public ManualAckConsumer(ConsumptionLog consumptionLog) {
        this.consumptionLog = consumptionLog;
    }

    @KafkaListener(
            id = ConsumerIds.MANUAL_ACK,
            groupId = ConsumerIds.MANUAL_ACK_GROUP,
            topics = "${kafka-lab.topics.consumer-events.name}",
            containerFactory = "manualAckFactory")
    public void onEvent(ConsumerRecord<String, String> record, Acknowledgment ack) {
        String position = record.partition() + "@" + record.offset();
        if (record.value() != null && record.value().contains("nack") && nackedOnce.add(position)) {
            log.info("nack {} value={} → will be redelivered", position, record.value());
            consumptionLog.recordNack(ConsumerIds.MANUAL_ACK, record);
            ack.nack(Duration.ofMillis(500));
            return;
        }
        consumptionLog.record(ConsumerIds.MANUAL_ACK, record);
        ack.acknowledge();
    }
}

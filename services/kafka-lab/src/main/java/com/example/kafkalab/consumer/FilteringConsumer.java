package com.example.kafkalab.consumer;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Only sees records the {@code filterFactory}'s RecordFilterStrategy kept (values without "ignore").
 * The broker still sends every record — filtering happens in the client, it saves processing, not network.
 */
@Component
public class FilteringConsumer {

    private final ConsumptionLog consumptionLog;

    public FilteringConsumer(ConsumptionLog consumptionLog) {
        this.consumptionLog = consumptionLog;
    }

    @KafkaListener(
            id = ConsumerIds.FILTER,
            groupId = ConsumerIds.FILTER_GROUP,
            topics = "${kafka-lab.topics.consumer-events.name}",
            containerFactory = "filterFactory")
    public void onEvent(ConsumerRecord<String, String> record) {
        consumptionLog.record(ConsumerIds.FILTER, record);
    }
}

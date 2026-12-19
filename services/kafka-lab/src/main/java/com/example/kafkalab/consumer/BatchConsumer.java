package com.example.kafkalab.consumer;

import java.util.List;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Batch listener: one call per {@code poll()} with up to {@code max.poll.records} records
 * (spanning all partitions this consumer owns). Offsets are committed after the method returns.
 *
 * <p>The {@code properties} attribute overrides client settings for THIS listener only:
 * <ul>
 *   <li>{@code max.poll.records=50} — upper bound of the batch (default 500)</li>
 *   <li>{@code fetch.min.bytes} / {@code fetch.max.wait.ms} — broker waits for at least 1 KB or 300 ms
 *       before answering a fetch → fuller batches under low traffic</li>
 * </ul>
 * Use it for bulk DB inserts / bulk HTTP calls. Downside: one bad record affects the whole batch (Phase 5).
 */
@Component
public class BatchConsumer {

    private final ConsumptionLog consumptionLog;

    public BatchConsumer(ConsumptionLog consumptionLog) {
        this.consumptionLog = consumptionLog;
    }

    @KafkaListener(
            id = ConsumerIds.BATCH,
            groupId = ConsumerIds.BATCH_GROUP,
            topics = "${kafka-lab.topics.consumer-events.name}",
            containerFactory = "batchFactory",
            properties = {"max.poll.records=50", "fetch.min.bytes=1024", "fetch.max.wait.ms=300"})
    public void onBatch(List<ConsumerRecord<String, String>> records) {
        consumptionLog.recordBatch(ConsumerIds.BATCH, records);
    }
}

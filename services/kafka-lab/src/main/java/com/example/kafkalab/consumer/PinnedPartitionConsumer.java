package com.example.kafkalab.consumer;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.annotation.TopicPartition;
import org.springframework.stereotype.Component;

/**
 * Manual partition assignment: {@code topicPartitions} instead of {@code topics}.
 *
 * <ul>
 *   <li>Uses {@code consumer.assign()}, not {@code subscribe()} → no group membership, no rebalances,
 *       no automatic failover. If this instance dies, nobody takes partition 0 over.</li>
 *   <li>The groupId is still used to STORE committed offsets.</li>
 *   <li>Add {@code partitionOffsets = @PartitionOffset(partition = "0", initialOffset = "0")} to start
 *       from a fixed offset on every start (replay).</li>
 * </ul>
 * Use cases: a "VIP lane" reader (like Phase 2's partition 0), tools, per-partition workers you manage yourself.
 */
@Component
public class PinnedPartitionConsumer {

    private final ConsumptionLog consumptionLog;

    public PinnedPartitionConsumer(ConsumptionLog consumptionLog) {
        this.consumptionLog = consumptionLog;
    }

    @KafkaListener(
            id = ConsumerIds.PINNED,
            groupId = ConsumerIds.PINNED_GROUP,
            concurrency = "1", // the default factory has concurrency 3; one partition needs one thread
            topicPartitions = @TopicPartition(topic = "${kafka-lab.topics.consumer-events.name}", partitions = "0"))
    public void onEvent(ConsumerRecord<String, String> record) {
        consumptionLog.record(ConsumerIds.PINNED, record);
    }
}

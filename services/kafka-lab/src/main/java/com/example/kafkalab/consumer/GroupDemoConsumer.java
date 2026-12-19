package com.example.kafkalab.consumer;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.listener.AbstractConsumerSeekAware;
import org.springframework.stereotype.Component;

/**
 * Consumer group + seeking demo.
 *
 * <p>{@link AbstractConsumerSeekAware} keeps a seek callback per assigned partition (per thread).
 * A seek requested from ANY thread (e.g. a REST call) is queued and executed by the consumer
 * thread before its next {@code poll()} — {@code KafkaConsumer} itself is not thread-safe.
 *
 * <p>Caveat: a seek queued while the group is rebalancing is lost for partitions that move to another
 * consumer ("No current assignment for partition"). For a guaranteed full replay, stop the container and
 * reset the group's offsets instead (Phase 7's projection rebuild does that).
 */
@Component
public class GroupDemoConsumer extends AbstractConsumerSeekAware {

    private final ConsumptionLog consumptionLog;

    public GroupDemoConsumer(ConsumptionLog consumptionLog) {
        this.consumptionLog = consumptionLog;
    }

    @KafkaListener(
            id = ConsumerIds.GROUP_DEMO,
            groupId = ConsumerIds.GROUP_DEMO_GROUP,
            topics = "${kafka-lab.topics.consumer-events.name}",
            containerFactory = "groupDemoFactory",
            concurrency = "${kafka-lab.consumer.group-demo-concurrency}")
    public void onEvent(ConsumerRecord<String, String> record) {
        consumptionLog.record(ConsumerIds.GROUP_DEMO, record);
    }

    /** Every assigned partition jumps to {@code offset}. Past the end → auto.offset.reset decides. */
    public int seekAllTo(long offset) {
        var callbacks = getSeekCallbacks();
        callbacks.forEach((tp, cb) -> cb.seek(tp.topic(), tp.partition(), offset));
        return callbacks.size();
    }

    /** Partitions this listener currently owns (across all its threads). */
    public int assignedPartitions() {
        return getSeekCallbacks().size();
    }
}

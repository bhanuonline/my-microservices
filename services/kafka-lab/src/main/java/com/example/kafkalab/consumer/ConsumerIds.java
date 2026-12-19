package com.example.kafkalab.consumer;

/**
 * Listener ids (container ids in the registry) and their consumer groups.
 * Compile-time constants so they can be used inside {@code @KafkaListener}.
 *
 * <p>Every listener has its OWN group, so each one receives every record of
 * {@code lab.consumer.events} — that is the pub/sub side of Kafka.
 */
public final class ConsumerIds {

    /** Record listener, AckMode.RECORD, cooperative-sticky, rebalance listener, seekable, scalable. */
    public static final String GROUP_DEMO = "group-demo";
    public static final String GROUP_DEMO_GROUP = "lab-consumer-group";

    /** AckMode.MANUAL_IMMEDIATE with Acknowledgment.acknowledge()/nack(). */
    public static final String MANUAL_ACK = "manual-ack";
    public static final String MANUAL_ACK_GROUP = "lab-consumer-manual";

    /** Batch listener: List<ConsumerRecord> per poll. */
    public static final String BATCH = "batch";
    public static final String BATCH_GROUP = "lab-consumer-batch";

    /** RecordFilterStrategy drops values containing "ignore". */
    public static final String FILTER = "filter";
    public static final String FILTER_GROUP = "lab-consumer-filter";

    /** Manual assignment of partition 0 only (no group management, no rebalancing). */
    public static final String PINNED = "partition-0";
    public static final String PINNED_GROUP = "lab-consumer-pinned";

    private ConsumerIds() {
    }
}

package com.example.kafkalab.producer;

import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.kafka.clients.producer.Partitioner;
import org.apache.kafka.common.Cluster;
import org.apache.kafka.common.utils.Utils;

/**
 * Custom partitioner: partition 0 is reserved for VIP customers.
 *
 * <ul>
 *   <li>key starts with {@code vip-} → partition 0 (a dedicated consumer can drain it fast)</li>
 *   <li>any other key → murmur2(key) over partitions 1..n-1 (same key → same partition, like the default)</li>
 *   <li>no key → round-robin over 1..n-1</li>
 * </ul>
 *
 * <p>Kafka creates this class itself (from {@code partitioner.class}), one instance per producer,
 * so it is NOT a Spring bean. {@link #configure} receives the producer's config map.
 *
 * <p>Caveat: if partitions are added later, {@code hash % (n-1)} changes → existing keys move to
 * other partitions → per-key ordering breaks across the change. Same as the default partitioner.
 */
public class VipPartitioner implements Partitioner {

    public static final String VIP_PREFIX = "vip-";
    static final int VIP_PARTITION = 0;

    private final AtomicInteger roundRobin = new AtomicInteger();

    @Override
    public int partition(String topic, Object key, byte[] keyBytes, Object value, byte[] valueBytes, Cluster cluster) {
        int numPartitions = cluster.partitionCountForTopic(topic);
        if (numPartitions <= 1) {
            return 0;
        }
        if (key instanceof String k && k.startsWith(VIP_PREFIX)) {
            return VIP_PARTITION;
        }
        int regularPartitions = numPartitions - 1;  // 1..n-1
        if (keyBytes == null) {
            return 1 + Utils.toPositive(roundRobin.getAndIncrement()) % regularPartitions;
        }
        // Same hash the DefaultPartitioner/BuiltInPartitioner uses.
        return 1 + Utils.toPositive(Utils.murmur2(keyBytes)) % regularPartitions;
    }

    @Override
    public void configure(Map<String, ?> configs) {
        // nothing to read; a real one could take the VIP prefix or partition from configs
    }

    @Override
    public void close() {
    }
}

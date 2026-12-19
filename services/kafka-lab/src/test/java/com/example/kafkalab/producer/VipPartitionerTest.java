package com.example.kafkalab.producer;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;

import org.apache.kafka.common.Cluster;
import org.apache.kafka.common.Node;
import org.apache.kafka.common.PartitionInfo;
import org.junit.jupiter.api.Test;

/** Pure unit test: a fake 4-partition cluster, no broker. */
class VipPartitionerTest {

    private static final String TOPIC = "t";
    private final VipPartitioner partitioner = new VipPartitioner();
    private final Cluster cluster = cluster(4);

    @Test
    void vipKeysGoToPartitionZero() {
        assertThat(partition("vip-1")).isZero();
        assertThat(partition("vip-999")).isZero();
    }

    @Test
    void regularKeysNeverUsePartitionZeroAndAreStable() {
        for (int i = 0; i < 200; i++) {
            String key = "order-" + i;
            int p = partition(key);
            assertThat(p).isBetween(1, 3);
            assertThat(partition(key)).isEqualTo(p);
        }
    }

    @Test
    void nullKeysRoundRobinOverRegularPartitions() {
        List<Integer> parts = IntStream.range(0, 6)
                .mapToObj(i -> partitioner.partition(TOPIC, null, null, "v", null, cluster))
                .toList();
        assertThat(parts).containsExactly(1, 2, 3, 1, 2, 3);
    }

    @Test
    void singlePartitionTopicAlwaysZero() {
        assertThat(partitioner.partition(TOPIC, "order-1", bytes("order-1"), "v", null, cluster(1))).isZero();
    }

    private int partition(String key) {
        return partitioner.partition(TOPIC, key, bytes(key), "v", null, cluster);
    }

    private static byte[] bytes(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    private static Cluster cluster(int partitions) {
        Node node = new Node(0, "localhost", 9092);
        List<PartitionInfo> infos = IntStream.range(0, partitions)
                .mapToObj(p -> new PartitionInfo(TOPIC, p, node, new Node[]{node}, new Node[]{node}))
                .toList();
        return new Cluster("test", List.of(node), infos, Set.of(), Set.of());
    }
}

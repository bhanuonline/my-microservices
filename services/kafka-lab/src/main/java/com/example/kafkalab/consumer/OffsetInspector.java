package com.example.kafkalab.consumer;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.ConsumerGroupDescription;
import org.apache.kafka.clients.admin.ListOffsetsResult;
import org.apache.kafka.clients.admin.OffsetSpec;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.consumer.NoOffsetForPartitionException;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.common.TopicPartition;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.stereotype.Service;

import com.example.kafkalab.config.KafkaLabProperties;

/**
 * Looks at offsets from the outside:
 * <ul>
 *   <li>{@link #lag}: committed offset vs log-end offset per partition (what Kafka UI shows).</li>
 *   <li>{@link #offsetResetDemo}: a raw {@link KafkaConsumer} poll loop with a brand-new group,
 *       to see what {@code auto.offset.reset} does.</li>
 * </ul>
 */
@Service
public class OffsetInspector {

    private final KafkaAdmin kafkaAdmin;
    private final ConsumerFactory<String, String> consumerFactory;
    private final String topic;

    public OffsetInspector(KafkaAdmin kafkaAdmin, ConsumerFactory<String, String> stringConsumerFactory,
                           KafkaLabProperties props) {
        this.kafkaAdmin = kafkaAdmin;
        this.consumerFactory = stringConsumerFactory;
        this.topic = props.topics().consumerEvents().name();
    }

    public GroupLag lag(String groupId) throws Exception {
        try (Admin admin = Admin.create(kafkaAdmin.getConfigurationProperties())) {
            ConsumerGroupDescription group = admin.describeConsumerGroups(List.of(groupId))
                    .describedGroups().get(groupId).get(5, TimeUnit.SECONDS);
            Map<TopicPartition, OffsetAndMetadata> committed = admin.listConsumerGroupOffsets(groupId)
                    .partitionsToOffsetAndMetadata().get(5, TimeUnit.SECONDS);

            Map<TopicPartition, OffsetSpec> latest = committed.keySet().stream()
                    .collect(Collectors.toMap(tp -> tp, tp -> OffsetSpec.latest()));
            Map<TopicPartition, ListOffsetsResult.ListOffsetsResultInfo> ends =
                    admin.listOffsets(latest).all().get(5, TimeUnit.SECONDS);

            List<PartitionLag> rows = new ArrayList<>();
            committed.forEach((tp, om) -> {
                Long c = om == null ? null : om.offset();
                long end = ends.get(tp).offset();
                rows.add(new PartitionLag(tp.topic(), tp.partition(), c, end, c == null ? null : end - c));
            });
            rows.sort(Comparator.comparing(PartitionLag::topic).thenComparingInt(PartitionLag::partition));

            List<Member> members = group.members().stream()
                    .map(m -> new Member(m.clientId(), m.groupInstanceId().orElse(null),
                            m.assignment().topicPartitions().stream().map(TopicPartition::toString).sorted().toList()))
                    .sorted(Comparator.comparing(Member::clientId))
                    .toList();
            long totalLag = rows.stream().mapToLong(r -> r.lag() == null ? 0 : r.lag()).sum();
            return new GroupLag(groupId, group.state().toString(), group.partitionAssignor(), members, rows, totalLag);
        }
    }

    public ResetDemo offsetResetDemo(String policy) {
        if (!Set.of("earliest", "latest", "none").contains(policy)) {
            throw new IllegalArgumentException("policy must be earliest | latest | none");
        }
        Map<String, Object> cfg = new HashMap<>(consumerFactory.getConfigurationProperties());
        String group = "lab-reset-demo-" + UUID.randomUUID();
        cfg.put(ConsumerConfig.GROUP_ID_CONFIG, group);       // new group → no committed offsets
        cfg.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, policy);
        cfg.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false); // don't leave the throwaway group behind

        // The classic poll loop that @KafkaListener containers run for you.
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(cfg)) {
            consumer.subscribe(List.of(topic));
            int read = 0;
            long deadline = System.currentTimeMillis() + 3_000;
            while (System.currentTimeMillis() < deadline) {
                ConsumerRecords<String, String> records = consumer.poll(Duration.ofMillis(200));
                read += records.count();
            }
            Map<Integer, Long> positions = new TreeMap<>();
            for (TopicPartition tp : consumer.assignment()) {
                positions.put(tp.partition(), consumer.position(tp));
            }
            return new ResetDemo(policy, group, read, positions, null);
        } catch (NoOffsetForPartitionException e) {
            return new ResetDemo(policy, group, 0, Map.of(), "none + no committed offset → " + e.getMessage());
        }
    }

    /** {@code committed} = next offset the group will read; {@code lag} = end − committed. */
    public record PartitionLag(String topic, int partition, Long committed, long end, Long lag) {
    }

    public record Member(String clientId, String groupInstanceId, List<String> partitions) {
    }

    /** {@code state}: Stable, PreparingRebalance, CompletingRebalance, Empty (no members), Dead. */
    public record GroupLag(String groupId, String state, String assignor, List<Member> members,
                           List<PartitionLag> partitions, long totalLag) {
    }

    /** {@code positions}: next offset per partition after reading (= log end once caught up). */
    public record ResetDemo(String policy, String groupId, int recordsRead, Map<Integer, Long> positions, String error) {
    }
}

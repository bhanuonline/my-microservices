package com.example.kafkalab.patterns;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.PartitionInfo;
import org.apache.kafka.common.TopicPartition;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.ConsumerSeekAware;
import org.springframework.stereotype.Component;

/**
 * A compacted topic used as a table (what Kafka Streams calls a KTable).
 *
 * <ul>
 *   <li>put = send(key, value); delete = send(key, null) → a TOMBSTONE</li>
 *   <li>The cache listener ALWAYS rewinds to the beginning on assignment and replays the topic into a
 *       map → on every start it rebuilds the full latest state. Thanks to compaction that replay
 *       reads ~one record per key instead of the whole history.</li>
 * </ul>
 */
@Component
public class ProfileTable implements ConsumerSeekAware {

    private final KafkaTemplate<String, String> template;
    private final ConsumerFactory<String, String> consumerFactory;
    private final Map<String, String> cache = new ConcurrentHashMap<>();

    public ProfileTable(KafkaTemplate<String, String> template, ConsumerFactory<String, String> stringConsumerFactory) {
        this.template = template;
        this.consumerFactory = stringConsumerFactory;
    }

    public void put(String customerId, String profile) {
        template.send(PatternsConfig.Topics.PROFILES, customerId, profile).join();
    }

    public void delete(String customerId) {
        template.send(PatternsConfig.Topics.PROFILES, customerId, null).join(); // tombstone
    }

    // ── materialized view ───────────────────────────────────────────────
    @Override
    public void onPartitionsAssigned(Map<TopicPartition, Long> assignments, ConsumerSeekCallback callback) {
        callback.seekToBeginning(assignments.keySet());
    }

    @KafkaListener(id = "profiles-table", groupId = "lab-profiles-table", topics = PatternsConfig.Topics.PROFILES)
    public void onProfile(ConsumerRecord<String, String> r) {
        if (r.value() == null) {
            cache.remove(r.key());
        } else {
            cache.put(r.key(), r.value());
        }
    }

    public Map<String, String> table() {
        return new TreeMap<>(cache);
    }

    // ── what is physically in the log right now ─────────────────────────
    /**
     * Reads every partition from the beginning to the current end. Before compaction: every version;
     * after: (mostly) the latest per key. Records in the active segment are never compacted.
     */
    public Inspection inspect() {
        Map<String, Object> cfg = new HashMap<>(consumerFactory.getConfigurationProperties());
        cfg.put(ConsumerConfig.GROUP_ID_CONFIG, "lab-profiles-inspect");
        cfg.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        try (KafkaConsumer<String, String> c = new KafkaConsumer<>(cfg)) {
            List<TopicPartition> tps = new ArrayList<>();
            for (PartitionInfo pi : c.partitionsFor(PatternsConfig.Topics.PROFILES)) {
                tps.add(new TopicPartition(pi.topic(), pi.partition()));
            }
            c.assign(tps);
            c.seekToBeginning(tps);
            Map<TopicPartition, Long> end = c.endOffsets(tps);
            int records = 0;
            int tombstones = 0;
            Map<String, Integer> versions = new TreeMap<>();
            Map<String, String> latest = new TreeMap<>();
            long deadline = System.currentTimeMillis() + 10_000;
            while (tps.stream().anyMatch(tp -> c.position(tp) < end.get(tp)) && System.currentTimeMillis() < deadline) {
                for (ConsumerRecord<String, String> r : c.poll(Duration.ofMillis(300))) {
                    records++;
                    versions.merge(r.key(), 1, Integer::sum);
                    if (r.value() == null) {
                        tombstones++;
                        latest.remove(r.key());
                    } else {
                        latest.put(r.key(), r.value());
                    }
                }
            }
            return new Inspection(records, tombstones, versions.size(), versions, latest);
        }
    }

    /** {@code recordsInLog} vs {@code distinctKeys}: the gap is what compaction has not removed (yet). */
    public record Inspection(int recordsInLog, int tombstones, int distinctKeys, Map<String, Integer> recordsPerKey,
                             Map<String, String> latestState) {
    }
}

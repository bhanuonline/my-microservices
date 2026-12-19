package com.example.kafkalab.tx;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.common.TopicPartition;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

import com.example.kafkalab.config.KafkaLabProperties;

/**
 * Deterministic simulation of consumer delivery semantics with the raw client.
 *
 * <p>10 records {@code r1..r10} on a 1-partition topic, {@code max.poll.records=3}. Consumer #1
 * "crashes" while handling r5 (just stops, no further commit). Consumer #2 (same group) resumes from
 * the committed offset. We count how often each record was processed.
 *
 * <pre>
 * at-most-once            commit BEFORE processing each record  → r5 committed but never processed → LOST
 * at-least-once           process the poll, commit AFTER it      → r4,r5 processed again after restart → DUPLICATES
 * at-least-once-idempotent same, but processing skips ids it has seen (dedupe store) → each exactly once
 * </pre>
 */
@Service
public class DeliverySemanticsDemo {

    private static final int RECORDS = 10;
    private static final int CRASH_AT = 5;

    private final KafkaTemplate<String, String> template;
    private final ConsumerFactory<String, String> consumerFactory;
    private final String topic;

    public DeliverySemanticsDemo(KafkaTemplate<String, String> template,
                                 ConsumerFactory<String, String> stringConsumerFactory, KafkaLabProperties props) {
        this.template = template;
        this.consumerFactory = stringConsumerFactory;
        this.topic = props.topics().txSemantics().name();
    }

    public Result run(String mode) {
        if (!List.of("at-most-once", "at-least-once", "at-least-once-idempotent").contains(mode)) {
            throw new IllegalArgumentException("mode must be at-most-once | at-least-once | at-least-once-idempotent");
        }
        String run = UUID.randomUUID().toString().substring(0, 6);
        long firstOffset = -1;
        for (int i = 1; i <= RECORDS; i++) {
            long off = template.send(topic, run, run + ":r" + i).join().getRecordMetadata().offset();
            if (firstOffset < 0) {
                firstOffset = off;
            }
        }
        long endOffset = firstOffset + RECORDS;

        TopicPartition tp = new TopicPartition(topic, 0);
        String group = "lab-semantics-" + mode + "-" + run;
        Map<String, Integer> processed = new LinkedHashMap<>();
        for (int i = 1; i <= RECORDS; i++) {
            processed.put("r" + i, 0);
        }
        Set<String> dedupe = new HashSet<>();  // would be a DB table / Redis in real life (Phase 5)
        List<String> timeline = new ArrayList<>();

        // ── consumer #1: crashes at r5 ──
        try (KafkaConsumer<String, String> c = consumer(group)) {
            c.assign(List.of(tp));
            c.seek(tp, firstOffset);
            boolean crashed = false;
            while (!crashed && c.position(tp) < endOffset) {
                for (ConsumerRecord<String, String> r : c.poll(Duration.ofMillis(500))) {
                    String id = r.value().substring(r.value().indexOf(':') + 1);
                    int n = Integer.parseInt(id.substring(1));
                    if (mode.equals("at-most-once")) {
                        c.commitSync(Map.of(tp, new OffsetAndMetadata(r.offset() + 1)));
                        timeline.add("#1 committed " + id);
                        if (n == CRASH_AT) {
                            timeline.add("#1 CRASH before processing " + id);
                            crashed = true;
                            break;
                        }
                        process(id, processed, dedupe, false, timeline, "#1");
                    } else {
                        process(id, processed, dedupe, mode.endsWith("idempotent"), timeline, "#1");
                        if (n == CRASH_AT) {
                            timeline.add("#1 CRASH before committing the poll that contained " + id);
                            crashed = true;
                            break;
                        }
                    }
                }
                if (!crashed && !mode.equals("at-most-once")) {
                    c.commitSync();   // commit what this poll returned, AFTER processing it
                    timeline.add("#1 committed through r" + (c.position(tp) - firstOffset));
                }
            }
        }

        // ── consumer #2: same group, resumes from the committed offset ──
        try (KafkaConsumer<String, String> c = consumer(group)) {
            c.assign(List.of(tp));
            OffsetAndMetadata committed = c.committed(Set.of(tp)).get(tp);
            long resumeAt = committed == null ? firstOffset : committed.offset();
            timeline.add("#2 resumes at r" + (resumeAt - firstOffset + 1));
            c.seek(tp, resumeAt);
            while (c.position(tp) < endOffset) {
                for (ConsumerRecord<String, String> r : c.poll(Duration.ofMillis(500))) {
                    String id = r.value().substring(r.value().indexOf(':') + 1);
                    process(id, processed, dedupe, mode.endsWith("idempotent"), timeline, "#2");
                }
                c.commitSync();
            }
        }

        List<String> lost = processed.entrySet().stream().filter(e -> e.getValue() == 0).map(Map.Entry::getKey).toList();
        List<String> duplicated = processed.entrySet().stream().filter(e -> e.getValue() > 1).map(Map.Entry::getKey).toList();
        return new Result(mode, processed, lost, duplicated, timeline);
    }

    private static void process(String id, Map<String, Integer> processed, Set<String> dedupe, boolean idempotent,
                                List<String> timeline, String who) {
        if (idempotent && !dedupe.add(id)) {
            timeline.add(who + " skipped duplicate " + id);
            return;
        }
        processed.merge(id, 1, Integer::sum);
        timeline.add(who + " processed " + id);
    }

    private KafkaConsumer<String, String> consumer(String group) {
        Map<String, Object> cfg = new HashMap<>(consumerFactory.getConfigurationProperties());
        cfg.put(ConsumerConfig.GROUP_ID_CONFIG, group);
        cfg.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        cfg.put(ConsumerConfig.MAX_POLL_RECORDS_CONFIG, 3);
        return new KafkaConsumer<>(cfg);
    }

    @io.swagger.v3.oas.annotations.media.Schema(name = "SemanticsResult")   // unique OpenAPI name (simple names clash across packages)
    public record Result(String mode, Map<String, Integer> timesProcessed, List<String> lost,
                         List<String> duplicated, List<String> timeline) {
    }
}

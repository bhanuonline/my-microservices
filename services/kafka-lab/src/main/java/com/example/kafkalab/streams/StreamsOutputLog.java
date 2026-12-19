package com.example.kafkalab.streams;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/** Plain consumer on the topology's OUTPUT topics, so REST/tests can see what the app produced. */
@Component
public class StreamsOutputLog {

    private static final int KEEP = 50;
    private final Map<String, Deque<String>> byTopic = new LinkedHashMap<>();

    @KafkaListener(id = "streams-output-observer", groupId = "lab-streams-observer", topics = {
            LabTopology.ORDERS_INVALID, LabTopology.ORDERS_LARGE, LabTopology.ORDERS_ENRICHED,
            LabTopology.ORDERS_PAID, LabTopology.CUSTOMER_TOTALS, LabTopology.CATEGORY_COUNTS})
    public synchronized void onOutput(ConsumerRecord<String, String> r) {
        Deque<String> q = byTopic.computeIfAbsent(r.topic(), t -> new ArrayDeque<>());
        q.addLast(r.key() + " → " + r.value());
        if (q.size() > KEEP) {
            q.removeFirst();
        }
    }

    public synchronized Map<String, List<String>> snapshot() {
        Map<String, List<String>> out = new LinkedHashMap<>();
        byTopic.forEach((t, q) -> out.put(t, List.copyOf(q)));
        return out;
    }

    public synchronized List<String> of(String topic) {
        return List.copyOf(byTopic.getOrDefault(topic, new ArrayDeque<>()));
    }

    public synchronized void clear() {
        byTopic.clear();
    }
}

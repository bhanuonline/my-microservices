package com.example.kafkalab.tx;

import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.stereotype.Component;

/** What each observer consumer (read_committed / read_uncommitted) actually saw. */
@Component
public class TxLog {

    private static final int MAX = 2_000;
    private final Map<String, Deque<Seen>> byObserver = new ConcurrentHashMap<>();

    public void seen(String observer, ConsumerRecord<String, String> r) {
        Deque<Seen> d = byObserver.computeIfAbsent(observer, k -> new ConcurrentLinkedDeque<>());
        d.addLast(new Seen(r.value(), r.partition(), r.offset(), System.currentTimeMillis()));
        while (d.size() > MAX) {
            d.pollFirst();
        }
    }

    public List<Seen> seen(String observer) {
        Deque<Seen> d = byObserver.get(observer);
        return d == null ? List.of() : new ArrayList<>(d);
    }

    public long count(String observer, String valuePrefix) {
        return seen(observer).stream().filter(s -> s.value().startsWith(valuePrefix)).count();
    }

    public Long firstSeenAt(String observer, String valuePrefix) {
        return seen(observer).stream().filter(s -> s.value().startsWith(valuePrefix))
                .map(Seen::at).findFirst().orElse(null);
    }

    public Map<String, Integer> sizes() {
        Map<String, Integer> m = new TreeMap<>();
        byObserver.forEach((k, v) -> m.put(k, v.size()));
        return m;
    }

    public void clear() {
        byObserver.clear();
    }

    public record Seen(String value, int partition, long offset, long at) {
    }
}

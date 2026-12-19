package com.example.kafkalab.consumer;

import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.LongAdder;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.stereotype.Component;

/** What each Phase 3 listener saw: counters + the last few records/batches, per listener id. */
@Component
public class ConsumptionLog {

    private static final int RECENT = 25;

    private final Map<String, ListenerLog> logs = new ConcurrentHashMap<>();

    public void record(String listenerId, ConsumerRecord<String, String> r) {
        log(listenerId).add(r, false);
    }

    /** A record that was nacked (will be redelivered). */
    public void recordNack(String listenerId, ConsumerRecord<String, String> r) {
        ListenerLog l = log(listenerId);
        l.nacked.increment();
        l.add(r, true);
    }

    public void recordBatch(String listenerId, List<ConsumerRecord<String, String>> batch) {
        ListenerLog l = log(listenerId);
        l.batches.increment();
        l.batchSizes.addFirst(batch.size());
        while (l.batchSizes.size() > RECENT) {
            l.batchSizes.pollLast();
        }
        batch.forEach(r -> l.add(r, false));
    }

    public void recordFiltered(String listenerId) {
        log(listenerId).filtered.increment();
    }

    public long received(String listenerId) {
        return log(listenerId).received.sum();
    }

    public Summary summary(String listenerId) {
        ListenerLog l = log(listenerId);
        Map<Integer, Long> perPartition = new TreeMap<>();
        l.perPartition.forEach((p, n) -> perPartition.put(p, n.sum()));
        return new Summary(listenerId, l.received.sum(), perPartition, l.nacked.sum(), l.filtered.sum(),
                l.batches.sum(), new ArrayList<>(l.batchSizes), new ArrayList<>(l.recent));
    }

    public List<Summary> all() {
        return new TreeMap<>(logs).keySet().stream().map(this::summary).toList();
    }

    public void clear() {
        logs.clear();
    }

    private ListenerLog log(String id) {
        return logs.computeIfAbsent(id, k -> new ListenerLog());
    }

    private static final class ListenerLog {
        final LongAdder received = new LongAdder();
        final LongAdder nacked = new LongAdder();
        final LongAdder filtered = new LongAdder();
        final LongAdder batches = new LongAdder();
        final Map<Integer, LongAdder> perPartition = new ConcurrentHashMap<>();
        final Deque<Integer> batchSizes = new ConcurrentLinkedDeque<>();
        final Deque<Entry> recent = new ConcurrentLinkedDeque<>();

        void add(ConsumerRecord<String, String> r, boolean nacked) {
            if (!nacked) {
                received.increment();
                perPartition.computeIfAbsent(r.partition(), p -> new LongAdder()).increment();
            }
            recent.addFirst(new Entry(r.partition(), r.offset(), r.key(), r.value(),
                    Thread.currentThread().getName(), nacked));
            while (recent.size() > RECENT) {
                recent.pollLast();
            }
        }
    }

    /** {@code received} counts successfully processed records (nacked attempts are not counted). */
    public record Summary(String listenerId, long received, Map<Integer, Long> receivedPerPartition, long nacked,
                          long filtered, long batches, List<Integer> recentBatchSizes, List<Entry> recent) {
    }

    public record Entry(int partition, long offset, String key, String value, String thread, boolean nacked) {
    }
}

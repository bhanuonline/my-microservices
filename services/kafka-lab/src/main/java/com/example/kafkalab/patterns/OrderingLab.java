package com.example.kafkalab.patterns;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import jakarta.annotation.PreDestroy;

/**
 * Ordering guarantees, measured.
 *
 * <p>Sends {@code perKey} sequence numbers for each of {@code keys} keys, interleaved
 * (k0#1, k1#1, k2#1, k0#2, ...). The listener (3 threads) checks per key that seq numbers arrive
 * strictly increasing.
 *
 * <ul>
 *   <li>{@code sync}: processed on the listener thread → per-key order HOLDS (same key → same partition →
 *       one thread, in offset order). The global order across keys does NOT hold (different partitions,
 *       different threads).</li>
 *   <li>{@code async}: the listener hands each record to a thread pool → the pool reorders work → per-key
 *       order is BROKEN although Kafka delivered it in order. The classic "we parallelised the consumer"
 *       bug (and the offsets get committed before the work is done, too).</li>
 * </ul>
 */
@Component
public class OrderingLab {

    private final KafkaTemplate<String, String> template;
    private final Map<String, Run> runs = new ConcurrentHashMap<>();
    private final ExecutorService pool = Executors.newFixedThreadPool(8);

    public OrderingLab(KafkaTemplate<String, String> template) {
        this.template = template;
    }

    public Result run(int keys, int perKey, String mode) throws InterruptedException {
        if (!mode.equals("sync") && !mode.equals("async")) {
            throw new IllegalArgumentException("mode must be sync | async");
        }
        String runId = UUID.randomUUID().toString().substring(0, 6);
        Run run = new Run(keys * perKey);
        runs.put(runId, run);

        List<CompletableFuture<?>> sends = new ArrayList<>();
        for (int seq = 1; seq <= perKey; seq++) {
            for (int k = 0; k < keys; k++) {
                String key = runId + "-k" + k;
                sends.add(template.send(PatternsConfig.Topics.ORDERING, key, runId + "|" + key + "|" + seq + "|" + mode)
                        .thenAccept(r -> run.partitionOf.put(key, r.getRecordMetadata().partition())));
            }
        }
        CompletableFuture.allOf(sends.toArray(CompletableFuture[]::new)).join();

        long deadline = System.currentTimeMillis() + 20_000;
        while (run.processed() < run.expected && System.currentTimeMillis() < deadline) {
            Thread.sleep(50);
        }
        runs.remove(runId);
        return run.result(runId, mode);
    }

    @KafkaListener(id = "ordering", groupId = "lab-ordering", topics = PatternsConfig.Topics.ORDERING, concurrency = "3")
    public void onRecord(ConsumerRecord<String, String> r) {
        String[] p = r.value().split("\\|");
        Run run = runs.get(p[0]);
        if (run == null) {
            return; // a run that already finished / from before a restart
        }
        String key = p[1];
        int seq = Integer.parseInt(p[2]);
        if (p[3].equals("async")) {
            pool.submit(() -> {
                sleepQuietly(ThreadLocalRandom.current().nextInt(3));
                run.observe(key, seq);
            });
        } else {
            run.observe(key, seq);
        }
    }

    private static void sleepQuietly(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @PreDestroy
    void shutdown() {
        pool.shutdownNow();
    }

    private static final class Run {
        final int expected;
        final Map<String, Integer> lastSeq = new TreeMap<>();
        final Map<String, Integer> partitionOf = new ConcurrentHashMap<>();
        final List<String> arrival = new ArrayList<>();
        int perKeyViolations;
        int processed;

        Run(int expected) {
            this.expected = expected;
        }

        synchronized void observe(String key, int seq) {
            Integer last = lastSeq.get(key);
            if (last != null && seq < last) {
                perKeyViolations++;
            }
            lastSeq.merge(key, seq, Math::max);
            arrival.add(key.substring(key.lastIndexOf('-') + 1) + "#" + seq);
            processed++;
        }

        synchronized int processed() {
            return processed;
        }

        synchronized Result result(String runId, String mode) {
            // "global order" = would the arrival sequence equal the send sequence?
            List<String> sent = new ArrayList<>();
            int keys = lastSeq.size();
            int perKey = keys == 0 ? 0 : expected / keys;
            for (int s = 1; s <= perKey; s++) {
                for (int k = 0; k < keys; k++) {
                    sent.add("k" + k + "#" + s);
                }
            }
            return new Result(runId, mode, expected, processed, perKeyViolations, !arrival.equals(sent),
                    new TreeMap<>(partitionOf), arrival.size() > 30 ? arrival.subList(0, 30) : new ArrayList<>(arrival));
        }
    }

    /**
     * {@code perKeyOrderViolations} must be 0 for sync; {@code globalOrderDiffersFromSendOrder} is
     * usually true — Kafka never promised cross-partition order.
     */
    @io.swagger.v3.oas.annotations.media.Schema(name = "OrderingResult")   // unique OpenAPI name (simple names clash across packages)
    public record Result(String runId, String mode, int expected, int processed, int perKeyOrderViolations,
                         boolean globalOrderDiffersFromSendOrder, Map<String, Integer> keyToPartition,
                         List<String> firstArrivals) {
    }
}

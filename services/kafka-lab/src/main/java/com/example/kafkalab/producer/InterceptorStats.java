package com.example.kafkalab.producer;

import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

/**
 * Counters filled by {@link AuditProducerInterceptor}. A Spring bean that is handed to the
 * interceptor through the producer config map (see {@link ProducerLabConfig}).
 */
public class InterceptorStats {

    private final LongAdder sent = new LongAdder();
    private final LongAdder acked = new LongAdder();
    private final LongAdder failed = new LongAdder();
    private final Map<Integer, LongAdder> ackedPerPartition = new ConcurrentHashMap<>();

    void onSend() {
        sent.increment();
    }

    void onAck(int partition) {
        acked.increment();
        ackedPerPartition.computeIfAbsent(partition, p -> new LongAdder()).increment();
    }

    void onFailure() {
        failed.increment();
    }

    public Snapshot snapshot() {
        Map<Integer, Long> perPartition = new TreeMap<>();
        ackedPerPartition.forEach((p, n) -> perPartition.put(p, n.sum()));
        return new Snapshot(sent.sum(), acked.sum(), failed.sum(), perPartition);
    }

    public void reset() {
        sent.reset();
        acked.reset();
        failed.reset();
        ackedPerPartition.clear();
    }

    /** {@code sent - acked - failed} = still in flight (buffered or waiting for the broker). */
    @io.swagger.v3.oas.annotations.media.Schema(name = "InterceptorSnapshot")   // unique OpenAPI name (simple names clash across packages)
    public record Snapshot(long sent, long acked, long failed, Map<Integer, Long> ackedPerPartition) {
    }
}

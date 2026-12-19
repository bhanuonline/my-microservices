package com.example.kafkalab.streams;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.apache.kafka.streams.KeyValue;
import org.apache.kafka.streams.processor.PunctuationType;
import org.apache.kafka.streams.processor.api.FixedKeyProcessor;
import org.apache.kafka.streams.processor.api.FixedKeyProcessorContext;
import org.apache.kafka.streams.processor.api.FixedKeyRecord;
import org.apache.kafka.streams.state.KeyValueIterator;
import org.apache.kafka.streams.state.KeyValueStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.example.kafkalab.streams.StreamsModel.Order;

/**
 * Processor API: drop orders whose orderId was already seen within {@code ttl}.
 *
 * <ul>
 *   <li>{@code FixedKeyProcessor} (used via {@code processValues}) promises not to change the key → Streams
 *       does NOT mark the stream for repartitioning. {@code process()} with a plain {@code Processor} would,
 *       and the following key-based join would add an unnecessary repartition topic.</li>
 *   <li>The state store is local to the TASK (= input partition) and backed by a changelog topic, so the
 *       input must be keyed by orderId — otherwise two copies of one order could land on different tasks.</li>
 *   <li>A STREAM_TIME punctuator purges old entries (stream time only advances when records arrive;
 *       WALL_CLOCK_TIME would fire even on an idle topic).</li>
 * </ul>
 */
class DedupeProcessor implements FixedKeyProcessor<String, Order, Order> {

    private static final Logger log = LoggerFactory.getLogger(DedupeProcessor.class);

    private final String storeName;
    private final long ttlMs;
    private FixedKeyProcessorContext<String, Order> context;
    private KeyValueStore<String, Long> seen;

    DedupeProcessor(String storeName, Duration ttl) {
        this.storeName = storeName;
        this.ttlMs = ttl.toMillis();
    }

    @Override
    public void init(FixedKeyProcessorContext<String, Order> context) {
        this.context = context;
        this.seen = context.getStateStore(storeName);
        context.schedule(Duration.ofMinutes(1), PunctuationType.STREAM_TIME, this::purge);
    }

    @Override
    public void process(FixedKeyRecord<String, Order> record) {
        Order order = record.value();
        if (order == null || order.orderId() == null) {
            context.forward(record);          // let the validation branch reject it
            return;
        }
        Long firstSeen = seen.get(order.orderId());
        if (firstSeen != null && record.timestamp() - firstSeen < ttlMs) {
            log.debug("dedupe: dropping duplicate order {}", order.orderId());
            return;                            // not forwarded = dropped
        }
        seen.put(order.orderId(), record.timestamp());
        context.forward(record);
    }

    /** Housekeeping only — correctness comes from the age check in process(). */
    private void purge(long streamTime) {
        List<String> expired = new ArrayList<>();
        try (KeyValueIterator<String, Long> it = seen.all()) {
            while (it.hasNext()) {
                KeyValue<String, Long> kv = it.next();
                if (kv.value < streamTime - ttlMs) {
                    expired.add(kv.key);
                }
            }
        }
        expired.forEach(seen::delete);
    }
}

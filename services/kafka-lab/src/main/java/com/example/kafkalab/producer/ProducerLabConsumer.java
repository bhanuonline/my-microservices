package com.example.kafkalab.producer;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedDeque;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Reads {@code lab.producer.orders} so we can SEE what the producer side did:
 * which partition (VIP → 0), the headers (caller + interceptor), and end-to-end latency.
 */
@Component
public class ProducerLabConsumer {

    private static final Logger log = LoggerFactory.getLogger(ProducerLabConsumer.class);
    private static final int MAX_KEPT = 200;

    private final Deque<ReceivedEvent> received = new ConcurrentLinkedDeque<>();

    // concurrency = partitions (4) so each partition has its own thread.
    @KafkaListener(
            id = "producer-orders-listener",
            topics = "${kafka-lab.topics.producer-orders.name}",
            groupId = "${kafka-lab.consumer.producer-group}",
            concurrency = "${kafka-lab.topics.producer-orders.partitions}")
    public void onEvent(ConsumerRecord<String, String> record) {
        Map<String, String> headers = new LinkedHashMap<>();
        for (Header h : record.headers()) {
            headers.put(h.key(), h.value() == null ? null : new String(h.value(), StandardCharsets.UTF_8));
        }
        Long latencyMs = null;
        String sentAt = headers.get(LabHeaders.SENT_AT);
        if (sentAt != null) {
            latencyMs = System.currentTimeMillis() - Long.parseLong(sentAt);
        }
        log.debug("orders {}-{}@{} key={} type={} corr={} latency={}ms", record.topic(), record.partition(),
                record.offset(), record.key(), headers.get(LabHeaders.EVENT_TYPE),
                headers.get(LabHeaders.CORRELATION_ID), latencyMs);

        received.addFirst(new ReceivedEvent(record.partition(), record.offset(), record.key(), record.value(),
                headers, latencyMs));
        while (received.size() > MAX_KEPT) {
            received.pollLast();
        }
    }

    public List<ReceivedEvent> recent() {
        return new ArrayList<>(received);
    }

    public void clear() {
        received.clear();
    }

    /** {@code latencyMs} = consumer receive time − interceptor's x-sent-at (end-to-end, same clock here). */
    public record ReceivedEvent(int partition, long offset, String key, String value,
                                Map<String, String> headers, Long latencyMs) {
    }
}

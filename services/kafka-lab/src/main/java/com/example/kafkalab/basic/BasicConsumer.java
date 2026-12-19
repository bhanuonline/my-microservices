package com.example.kafkalab.basic;

import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedDeque;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Simplest possible consumer.
 *
 * <p>Taking the whole {@link ConsumerRecord} (not just the String value) shows the
 * metadata every record carries: topic, partition, offset, key, timestamp.
 * Received records are kept in memory (last {@value #MAX_KEPT}) so
 * {@code GET /kafka/basic/received} can show them.
 */
@Component
public class BasicConsumer {

    private static final Logger log = LoggerFactory.getLogger(BasicConsumer.class);
    static final int MAX_KEPT = 100;

    private final Deque<ReceivedMessage> received = new ConcurrentLinkedDeque<>();

    // Placeholders read application.yml, so topic/group names live in one place.
    // id = listener container id (used later to pause/resume/stop it via the registry).
    @KafkaListener(
            id = "basic-listener",
            topics = "${kafka-lab.topics.basic.name}",
            groupId = "${kafka-lab.consumer.basic-group}")
    public void onMessage(ConsumerRecord<String, String> record) {
        log.info("[{}] received {}-{}@{} key={} value={}",
                Thread.currentThread().getName(), record.topic(), record.partition(), record.offset(),
                record.key(), record.value());

        received.addFirst(new ReceivedMessage(record.topic(), record.partition(), record.offset(),
                record.key(), record.value(), record.timestamp(), Thread.currentThread().getName()));
        while (received.size() > MAX_KEPT) {
            received.pollLast();
        }
    }

    /** Newest first. */
    public List<ReceivedMessage> recent() {
        return new ArrayList<>(received);
    }

    public void clear() {
        received.clear();
    }

    /** {@code thread} shows which listener thread (one per partition when concurrency = partitions) handled it. */
    public record ReceivedMessage(String topic, int partition, long offset, String key, String value,
                                  long timestamp, String thread) {
    }
}

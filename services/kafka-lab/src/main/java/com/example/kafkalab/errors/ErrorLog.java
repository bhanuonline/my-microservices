package com.example.kafkalab.errors;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.AtomicLong;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.stereotype.Component;

/** Timeline of attempts / successes / DLT arrivals, so the retry behaviour can be inspected via REST. */
@Component
public class ErrorLog {

    private static final int MAX = 500;
    private final AtomicLong seq = new AtomicLong();
    private final Deque<Event> events = new ConcurrentLinkedDeque<>();
    private final Deque<DltRecord> dlt = new ConcurrentLinkedDeque<>();

    public void event(String flow, String commandId, String type, String topic, int attempt, String detail) {
        events.addFirst(new Event(seq.incrementAndGet(), Instant.now(), flow, commandId, type, topic, attempt, detail));
        trim(events);
    }

    /** Reads the headers DeadLetterPublishingRecoverer adds to every DLT record. */
    public void dlt(String flow, ConsumerRecord<String, String> r) {
        dlt.addFirst(new DltRecord(seq.incrementAndGet(), flow, r.topic(), r.partition(), r.offset(), r.value(),
                header(r, KafkaHeaders.DLT_ORIGINAL_TOPIC),
                headerInt(r, KafkaHeaders.DLT_ORIGINAL_PARTITION),
                headerLong(r, KafkaHeaders.DLT_ORIGINAL_OFFSET),
                header(r, KafkaHeaders.DLT_ORIGINAL_CONSUMER_GROUP),
                header(r, KafkaHeaders.DLT_EXCEPTION_CAUSE_FQCN) != null
                        ? header(r, KafkaHeaders.DLT_EXCEPTION_CAUSE_FQCN) : header(r, KafkaHeaders.DLT_EXCEPTION_FQCN),
                header(r, KafkaHeaders.DLT_EXCEPTION_MESSAGE)));
        trim(dlt);
    }

    /** Oldest first, optionally only one command. */
    public List<Event> events(String commandId) {
        return events.stream()
                .filter(e -> commandId == null || commandId.equals(e.commandId()))
                .sorted(Comparator.comparingLong(Event::seq))
                .toList();
    }

    public List<DltRecord> dltRecords() {
        return new ArrayList<>(dlt);
    }

    public void clear() {
        events.clear();
        dlt.clear();
    }

    private static <T> void trim(Deque<T> d) {
        while (d.size() > MAX) {
            d.pollLast();
        }
    }

    private static String header(ConsumerRecord<?, ?> r, String name) {
        Header h = r.headers().lastHeader(name);
        return h == null ? null : new String(h.value(), StandardCharsets.UTF_8);
    }

    private static Integer headerInt(ConsumerRecord<?, ?> r, String name) {
        Header h = r.headers().lastHeader(name);
        return h == null || h.value().length != 4 ? null : ByteBuffer.wrap(h.value()).getInt();
    }

    private static Long headerLong(ConsumerRecord<?, ?> r, String name) {
        Header h = r.headers().lastHeader(name);
        return h == null || h.value().length != 8 ? null : ByteBuffer.wrap(h.value()).getLong();
    }

    /** type: ATTEMPT_FAILED, SUCCEEDED, DLT_RECEIVED, REPLAYED. */
    @io.swagger.v3.oas.annotations.media.Schema(name = "ErrorEvent")   // unique OpenAPI name (simple names clash across packages)
    public record Event(long seq, Instant at, String flow, String commandId, String type, String topic,
                        int attempt, String detail) {
    }

    public record DltRecord(long seq, String flow, String dltTopic, int partition, long offset, String value,
                            String originalTopic, Integer originalPartition, Long originalOffset,
                            String originalGroup, String exception, String exceptionMessage) {
    }
}

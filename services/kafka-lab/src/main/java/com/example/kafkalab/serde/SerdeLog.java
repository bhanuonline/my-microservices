package com.example.kafkalab.serde;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedDeque;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.springframework.kafka.support.serializer.DeserializationException;
import org.springframework.stereotype.Component;

/** What the Phase 4 listeners received, and which records were poison pills. */
@Component
public class SerdeLog {

    private static final int MAX = 100;
    static final String TYPE_ID_HEADER = "__TypeId__";

    private final Deque<Received> received = new ConcurrentLinkedDeque<>();
    private final Deque<PoisonPill> poisonPills = new ConcurrentLinkedDeque<>();

    public void received(String listener, String handler, Object payload, int partition, long offset) {
        add(received, new Received(listener, handler, payload.getClass().getSimpleName(), payload, partition, offset));
    }

    /**
     * Called by the error handler's recoverer. With ErrorHandlingDeserializer the record's value is
     * null and the original bytes are inside the {@link DeserializationException}.
     */
    public void poisonPill(ConsumerRecord<?, ?> record, Exception exception) {
        Throwable t = exception;
        DeserializationException de = null;
        while (t != null) {
            if (t instanceof DeserializationException d) {
                de = d;
                break;
            }
            t = t.getCause();
        }
        String raw = de != null && de.getData() != null ? new String(de.getData(), StandardCharsets.UTF_8) : null;
        Throwable root = exception;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        Header typeId = record.headers().lastHeader(TYPE_ID_HEADER);
        add(poisonPills, new PoisonPill(record.topic(), record.partition(), record.offset(),
                typeId == null ? null : new String(typeId.value(), StandardCharsets.UTF_8),
                truncate(raw), root.getClass().getSimpleName() + ": " + truncate(root.getMessage()),
                de != null));
    }

    public List<Received> received() {
        return new ArrayList<>(received);
    }

    public List<PoisonPill> poisonPills() {
        return new ArrayList<>(poisonPills);
    }

    public void clear() {
        received.clear();
        poisonPills.clear();
    }

    private static <T> void add(Deque<T> deque, T item) {
        deque.addFirst(item);
        while (deque.size() > MAX) {
            deque.pollLast();
        }
    }

    private static String truncate(String s) {
        return s == null || s.length() <= 300 ? s : s.substring(0, 300) + "…";
    }

    public record Received(String listener, String handler, String type, Object payload, int partition, long offset) {
    }

    /** {@code deserializationFailure}: true = bad bytes/type; false = the listener itself threw. */
    public record PoisonPill(String topic, int partition, long offset, String typeIdHeader, String rawValue,
                             String error, boolean deserializationFailure) {
    }
}

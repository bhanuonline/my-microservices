package com.example.kafkalab.streams;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.apache.kafka.streams.KafkaStreams;
import org.springframework.stereotype.Component;

/**
 * KafkaStreams lifecycle: CREATED → REBALANCING → RUNNING ⇄ REBALANCING → PENDING_SHUTDOWN → NOT_RUNNING
 * (or → PENDING_ERROR → ERROR). Interactive queries only work reliably in RUNNING.
 */
@Component
public class StreamsStateTracker {

    private final List<String> transitions = new ArrayList<>();
    private final List<String> errors = new ArrayList<>();
    private volatile KafkaStreams.State current = KafkaStreams.State.CREATED;

    synchronized void onChange(KafkaStreams.State newState, KafkaStreams.State oldState) {
        current = newState;
        transitions.add(Instant.now() + " " + oldState + " → " + newState);
    }

    synchronized void recordError(Throwable t) {
        errors.add(Instant.now() + " " + t);
    }

    public KafkaStreams.State current() {
        return current;
    }

    public synchronized List<String> transitions() {
        return List.copyOf(transitions);
    }

    public synchronized List<String> errors() {
        return List.copyOf(errors);
    }
}

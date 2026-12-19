package com.example.kafkalab.consumer;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedDeque;

import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.common.TopicPartition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.listener.ConsumerAwareRebalanceListener;
import org.springframework.stereotype.Component;

/**
 * Rebalance listener for the "group-demo" container + an in-memory history of what it saw.
 *
 * <p>Order of callbacks during a rebalance (all on the consumer thread, inside {@code poll()}):
 * <ol>
 *   <li>{@code onPartitionsRevokedBeforeCommit} — last chance to commit/flush work for partitions you lose</li>
 *   <li>Spring commits pending offsets</li>
 *   <li>{@code onPartitionsRevokedAfterCommit}</li>
 *   <li>{@code onPartitionsAssigned} — new partitions; you could seek here</li>
 * </ol>
 * {@code onPartitionsLost}: partitions were taken away WITHOUT a clean revoke (e.g. this consumer was
 * kicked out after missing heartbeats / max.poll.interval). Don't commit — another member owns them now.
 *
 * <p>With the cooperative-sticky assignor, "revoked" only lists the partitions that actually move;
 * with eager assignors (range, round-robin) every member revokes everything first.
 */
@Component
public class RebalanceLog implements ConsumerAwareRebalanceListener {

    private static final Logger log = LoggerFactory.getLogger(RebalanceLog.class);
    private static final int MAX = 100;

    private final Deque<Event> events = new ConcurrentLinkedDeque<>();

    @Override
    public void onPartitionsRevokedBeforeCommit(Consumer<?, ?> consumer, Collection<TopicPartition> partitions) {
        add("REVOKED", partitions);
    }

    @Override
    public void onPartitionsAssigned(Consumer<?, ?> consumer, Collection<TopicPartition> partitions) {
        add("ASSIGNED", partitions);
    }

    @Override
    public void onPartitionsLost(Consumer<?, ?> consumer, Collection<TopicPartition> partitions) {
        add("LOST", partitions);
    }

    private void add(String type, Collection<TopicPartition> partitions) {
        List<String> tps = partitions.stream().map(TopicPartition::toString).sorted().toList();
        String thread = Thread.currentThread().getName();
        log.info("rebalance {} {} on {}", type, tps, thread);
        events.addFirst(new Event(Instant.now(), type, thread, tps));
        while (events.size() > MAX) {
            events.pollLast();
        }
    }

    public List<Event> events() {
        return new ArrayList<>(events);
    }

    public void clear() {
        events.clear();
    }

    /** {@code partitions} can be empty: with cooperative rebalancing every member gets a callback. */
    @io.swagger.v3.oas.annotations.media.Schema(name = "RebalanceEvent")   // unique OpenAPI name (simple names clash across packages)
    public record Event(Instant at, String type, String thread, List<String> partitions) {
    }
}

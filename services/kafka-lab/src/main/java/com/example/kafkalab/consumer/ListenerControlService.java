package com.example.kafkalab.consumer;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.apache.kafka.common.TopicPartition;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.listener.ConcurrentMessageListenerContainer;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.stereotype.Service;

/**
 * Runtime control of listener containers through {@link KafkaListenerEndpointRegistry}
 * (every {@code @KafkaListener} is registered there under its {@code id}).
 *
 * <ul>
 *   <li><b>pause/resume</b>: the consumer keeps polling (so it stays in the group, no rebalance)
 *       but {@code consumer.pause(partitions)} makes poll() return nothing. Use for backpressure,
 *       e.g. downstream DB is down.</li>
 *   <li><b>stop/start</b>: consumer is closed → leaves the group → rebalance for the others.</li>
 * </ul>
 */
@Service
public class ListenerControlService {

    private final KafkaListenerEndpointRegistry registry;
    private final GroupDemoConsumer groupDemo;

    public ListenerControlService(KafkaListenerEndpointRegistry registry, GroupDemoConsumer groupDemo) {
        this.registry = registry;
        this.groupDemo = groupDemo;
    }

    public List<ListenerInfo> list() {
        return registry.getListenerContainers().stream()
                .map(this::info)
                .sorted((a, b) -> a.id().compareTo(b.id()))
                .toList();
    }

    public ListenerInfo control(String id, Action action) {
        MessageListenerContainer c = container(id);
        switch (action) {
            case PAUSE -> c.pause();
            case RESUME -> c.resume();
            case STOP -> c.stop();    // blocks until the consumer threads have exited
            case START -> c.start();
        }
        return info(c);
    }

    /**
     * Change the number of consumer threads of "group-demo". Concurrency is fixed while running,
     * so: stop → set → start. Each start = members leave/join = rebalances (see /rebalances).
     */
    public ListenerInfo scaleGroupDemo(int concurrency) {
        if (!(container(ConsumerIds.GROUP_DEMO) instanceof ConcurrentMessageListenerContainer<?, ?> c)) {
            throw new IllegalStateException("group-demo is not a concurrent container");
        }
        c.stop();
        c.setConcurrency(concurrency);
        c.start();
        return info(c);
    }

    public SeekResult seekGroupDemo(String to, Long value) {
        int partitions = groupDemo.assignedPartitions();
        switch (to) {
            case "beginning" -> groupDemo.seekToBeginning();
            case "end" -> groupDemo.seekToEnd();
            case "offset" -> groupDemo.seekAllTo(require(value, "offset"));
            // Kafka looks up, per partition, the first offset whose timestamp >= value (offsetsForTimes).
            case "timestamp" -> groupDemo.seekToTimestamp(require(value, "timestamp (epoch ms)"));
            default -> throw new IllegalArgumentException("to must be beginning | end | offset | timestamp");
        }
        return new SeekResult(to, value, partitions,
                "Seek queued; each consumer thread applies it before its next poll()");
    }

    private static long require(Long value, String what) {
        if (value == null || value < 0) {
            throw new IllegalArgumentException("value (" + what + ") is required and must be >= 0");
        }
        return value;
    }

    private MessageListenerContainer container(String id) {
        MessageListenerContainer c = registry.getListenerContainer(id);
        if (c == null) {
            throw new IllegalArgumentException("No listener with id '" + id + "'. Known: "
                    + registry.getListenerContainerIds());
        }
        return c;
    }

    private ListenerInfo info(MessageListenerContainer c) {
        Map<String, List<String>> byClient = new TreeMap<>();
        Map<String, Collection<TopicPartition>> assignments = c.getAssignmentsByClientId();
        if (assignments != null) {
            assignments.forEach((client, tps) -> byClient.put(client,
                    tps == null ? List.of() : tps.stream().map(TopicPartition::toString).sorted().toList()));
        }
        Integer concurrency = c instanceof ConcurrentMessageListenerContainer<?, ?> cc ? cc.getConcurrency() : null;
        return new ListenerInfo(c.getListenerId(), c.getGroupId(), c.isRunning(), c.isPauseRequested(),
                c.isContainerPaused(), concurrency, byClient);
    }

    public enum Action { PAUSE, RESUME, STOP, START }

    /**
     * {@code assignments}: consumer client-id → partitions it owns. A client with [] is an idle
     * consumer (more threads than partitions).
     */
    public record ListenerInfo(String id, String groupId, boolean running, boolean pauseRequested,
                               boolean paused, Integer concurrency, Map<String, List<String>> assignments) {
    }

    public record SeekResult(String to, Long value, int partitionsAffected, String note) {
    }
}

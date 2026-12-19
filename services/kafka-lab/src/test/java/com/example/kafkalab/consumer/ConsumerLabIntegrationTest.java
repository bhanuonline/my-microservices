package com.example.kafkalab.consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.ContainerTestUtils;

/**
 * Phase 3 against an in-JVM broker. Tests share one topic, so they assert on DELTAS of counters
 * (or on unique values) rather than absolute numbers.
 */
@SpringBootTest(properties = "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}")
@EmbeddedKafka(partitions = 1, kraft = true)
class ConsumerLabIntegrationTest {

    private static final Duration WAIT = Duration.ofSeconds(15);

    @Autowired ConsumerLabController api;
    @Autowired ConsumptionLog log;
    @Autowired RebalanceLog rebalances;
    @Autowired ListenerControlService control;
    @Autowired OffsetInspector offsets;
    @Autowired KafkaListenerEndpointRegistry registry;

    @BeforeEach
    void readyState() {
        MessageListenerContainer groupDemo = registry.getListenerContainer(ConsumerIds.GROUP_DEMO);
        if (groupDemo.isPauseRequested()) {
            groupDemo.resume();
        }
        if (!groupDemo.isRunning() || ((org.springframework.kafka.listener.ConcurrentMessageListenerContainer<?, ?>) groupDemo).getConcurrency() != 2) {
            control.scaleGroupDemo(2);
        }
        for (String id : List.of(ConsumerIds.GROUP_DEMO, ConsumerIds.MANUAL_ACK, ConsumerIds.BATCH, ConsumerIds.FILTER)) {
            ContainerTestUtils.waitForAssignment(registry.getListenerContainer(id), 3);
        }
        ContainerTestUtils.waitForAssignment(registry.getListenerContainer(ConsumerIds.PINNED), 1);
    }

    @Test
    void everyGroupGetsEveryRecord_pinnedOnlyGetsPartitionZero() {
        long g = log.received(ConsumerIds.GROUP_DEMO), m = log.received(ConsumerIds.MANUAL_ACK), b = log.received(ConsumerIds.BATCH);

        api.produce(new ConsumerLabController.ProduceRequest(30, 6, null));

        await().atMost(WAIT).untilAsserted(() -> {
            assertThat(log.received(ConsumerIds.GROUP_DEMO)).isEqualTo(g + 30);
            assertThat(log.received(ConsumerIds.MANUAL_ACK)).isEqualTo(m + 30);
            assertThat(log.received(ConsumerIds.BATCH)).isEqualTo(b + 30);
        });
        assertThat(log.summary(ConsumerIds.PINNED).receivedPerPartition()).containsOnlyKeys(0);
        assertThat(log.summary(ConsumerIds.BATCH).recentBatchSizes()).allSatisfy(s -> assertThat(s).isBetween(1, 50));
    }

    @Test
    void filterDropsIgnoredValues() {
        long received = log.received(ConsumerIds.FILTER);
        long filtered = log.summary(ConsumerIds.FILTER).filtered();

        api.produce(new ConsumerLabController.ProduceRequest(null, 3, List.of("keep-1", "ignore-1", "keep-2", "ignore-2")));

        await().atMost(WAIT).untilAsserted(() -> {
            assertThat(log.received(ConsumerIds.FILTER)).isEqualTo(received + 2);
            assertThat(log.summary(ConsumerIds.FILTER).filtered()).isEqualTo(filtered + 2);
        });
    }

    @Test
    void nackedRecordIsRedeliveredAndThenAcked() {
        String value = "nack-" + UUID.randomUUID();
        api.produce(new ConsumerLabController.ProduceRequest(null, 1, List.of(value)));

        await().atMost(WAIT).untilAsserted(() -> {
            List<ConsumptionLog.Entry> seen = log.summary(ConsumerIds.MANUAL_ACK).recent().stream()
                    .filter(e -> e.value().equals(value)).toList();
            assertThat(seen).extracting(ConsumptionLog.Entry::nacked).containsExactlyInAnyOrder(true, false);
        });
    }

    @Test
    void pausedListenerReceivesNothingUntilResumed() {
        MessageListenerContainer c = registry.getListenerContainer(ConsumerIds.GROUP_DEMO);
        control.control(ConsumerIds.GROUP_DEMO, ListenerControlService.Action.PAUSE);
        await().atMost(WAIT).until(c::isContainerPaused);
        long before = log.received(ConsumerIds.GROUP_DEMO);

        api.produce(new ConsumerLabController.ProduceRequest(5, 5, null));
        await().pollDelay(Duration.ofMillis(1500)).atMost(WAIT).untilAsserted(() ->
                assertThat(log.received(ConsumerIds.GROUP_DEMO)).isEqualTo(before));

        control.control(ConsumerIds.GROUP_DEMO, ListenerControlService.Action.RESUME);
        await().atMost(WAIT).untilAsserted(() ->
                assertThat(log.received(ConsumerIds.GROUP_DEMO)).isEqualTo(before + 5));
    }

    @Test
    void seekToBeginningReplaysTheTopic() {
        api.produce(new ConsumerLabController.ProduceRequest(10, 5, null));
        await().atMost(WAIT).until(() -> lagOf(ConsumerIds.GROUP_DEMO_GROUP) == 0);
        long before = log.received(ConsumerIds.GROUP_DEMO);

        control.seekGroupDemo("beginning", null);

        await().atMost(WAIT).untilAsserted(() ->
                assertThat(log.received(ConsumerIds.GROUP_DEMO)).isGreaterThanOrEqualTo(before + 10));
    }

    @Test
    void scalingBeyondPartitionCountLeavesAnIdleConsumer() {
        rebalances.clear();

        ListenerControlService.ListenerInfo info = control.scaleGroupDemo(4);
        ContainerTestUtils.waitForAssignment(registry.getListenerContainer(ConsumerIds.GROUP_DEMO), 3);

        await().atMost(WAIT).untilAsserted(() -> {
            var assignments = control.list().stream().filter(l -> l.id().equals(ConsumerIds.GROUP_DEMO))
                    .findFirst().orElseThrow().assignments();
            assertThat(assignments).hasSize(4);
            assertThat(assignments.values()).filteredOn(List::isEmpty).hasSize(1);
        });
        assertThat(info.concurrency()).isEqualTo(4);
        assertThat(rebalances.events()).extracting(RebalanceLog.Event::type).contains("ASSIGNED");
    }

    @Test
    void lagIsZeroOnceCaughtUp_andGroupUsesCooperativeSticky() throws Exception {
        api.produce(new ConsumerLabController.ProduceRequest(12, 4, null));

        await().atMost(WAIT).until(() -> lagOf(ConsumerIds.GROUP_DEMO_GROUP) == 0);
        OffsetInspector.GroupLag lag = offsets.lag(ConsumerIds.GROUP_DEMO_GROUP);
        assertThat(lag.state()).isEqualTo("Stable");
        assertThat(lag.assignor()).isEqualTo("cooperative-sticky");
        assertThat(lag.partitions()).hasSize(3);
    }

    @Test
    void offsetResetEarliestReadsHistory_latestReadsNothing_noneFails() {
        api.produce(new ConsumerLabController.ProduceRequest(5, 5, null));

        assertThat(offsets.offsetResetDemo("earliest").recordsRead()).isGreaterThanOrEqualTo(5);
        assertThat(offsets.offsetResetDemo("latest").recordsRead()).isZero();
        assertThat(offsets.offsetResetDemo("none").error()).contains("none");
    }

    private long lagOf(String group) {
        try {
            OffsetInspector.GroupLag l = offsets.lag(group);
            List<Long> lags = new ArrayList<>();
            l.partitions().forEach(p -> lags.add(p.lag() == null ? Long.MAX_VALUE : p.lag()));
            return l.partitions().isEmpty() ? Long.MAX_VALUE : lags.stream().mapToLong(Long::longValue).max().orElse(0);
        } catch (Exception e) {
            return Long.MAX_VALUE;
        }
    }
}

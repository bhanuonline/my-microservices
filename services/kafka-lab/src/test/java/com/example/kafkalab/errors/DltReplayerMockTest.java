package com.example.kafkalab.errors;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.MockConsumer;
import org.apache.kafka.clients.consumer.OffsetResetStrategy;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.header.Header;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.mock.MockConsumerFactory;
import org.springframework.kafka.mock.MockProducerFactory;

import com.example.kafkalab.testing.LabTestProperties;
import com.example.kafkalab.testing.ReusableMockProducer;

/**
 * A raw poll loop (DLT → main topic replay) unit-tested with {@link MockConsumer} + {@link ReusableMockProducer}.
 *
 * <p>MockConsumer basics: after {@code subscribe()} nothing is assigned → use {@code schedulePollTask} to
 * run code INSIDE the next poll: {@code rebalance(...)} (assign), {@code updateBeginningOffsets(...)}
 * (so the reset policy has a position) and {@code addRecord(...)}. Polls return immediately, so the
 * replayer's "4 empty polls" exit takes no time.
 *
 * <p>This needed one production change: DltReplayer used {@code new KafkaConsumer<>(cfg)}; it now calls
 * {@code consumerFactory.createConsumer(...)} so the factory can be swapped (design for testability).
 */
class DltReplayerMockTest {

    private static final TopicPartition DLT = new TopicPartition("lab.errors.blocking.DLT", 0);

    /** Keeps the consumer queryable after the replayer's try-with-resources closes it. */
    static class InspectableMockConsumer extends MockConsumer<String, String> {
        boolean closeCalled;

        InspectableMockConsumer() {
            super(OffsetResetStrategy.EARLIEST);
        }

        @Override
        public void close() {
            closeCalled = true;
        }
    }

    @Test
    void replaysEveryDltRecordToTheMainTopic_stripsDltHeaders_thenCommits() {
        InspectableMockConsumer consumer = new InspectableMockConsumer();
        consumer.schedulePollTask(() -> {
            consumer.updateBeginningOffsets(Map.of(DLT, 0L));
            consumer.rebalance(List.of(DLT));
            consumer.addRecord(dltRecord(0, "order-1", "ALWAYS:0:aaaa1111"));
            consumer.addRecord(dltRecord(1, "order-2", "ALWAYS:0:bbbb2222"));
        });
        ReusableMockProducer producer = new ReusableMockProducer(true);
        ErrorLog log = new ErrorLog();

        DltReplayer replayer = new DltReplayer(new MockConsumerFactory<>(() -> consumer),
                new KafkaTemplate<>(new MockProducerFactory<>(() -> producer)), log, LabTestProperties.defaults());
        DltReplayer.Result result = replayer.replay("blocking");

        // 1. what was produced
        assertThat(result.replayed()).isEqualTo(2);
        assertThat(producer.history()).extracting(ProducerRecord::topic).containsOnly("lab.errors.blocking");
        assertThat(producer.history()).extracting(ProducerRecord::key).containsExactly("order-1", "order-2");
        ProducerRecord<String, String> first = producer.history().get(0);
        assertThat(first.headers()).extracting(Header::key)
                .contains("trace-id", "x-replayed-from")
                .noneMatch(k -> k.startsWith("kafka_dlt-"));
        assertThat(new String(first.headers().lastHeader("x-replayed-from").value(), StandardCharsets.UTF_8))
                .isEqualTo("lab.errors.blocking.DLT@0");

        // 2. offsets committed AFTER the sends (at-least-once) and the consumer was closed
        assertThat(consumer.committed(java.util.Set.of(DLT)).get(DLT).offset()).isEqualTo(2L);
        assertThat(consumer.closeCalled).isTrue();

        // 3. audit trail
        assertThat(log.events("aaaa1111")).extracting(ErrorLog.Event::type).containsExactly("REPLAYED");
    }

    @Test
    void emptyDlt_replaysNothing_andCommitsNothing() {
        InspectableMockConsumer consumer = new InspectableMockConsumer();
        consumer.schedulePollTask(() -> {
            consumer.updateBeginningOffsets(Map.of(DLT, 0L));
            consumer.rebalance(List.of(DLT));
        });
        ReusableMockProducer producer = new ReusableMockProducer(true);

        DltReplayer.Result result = new DltReplayer(new MockConsumerFactory<>(() -> consumer),
                new KafkaTemplate<>(new MockProducerFactory<>(() -> producer)), new ErrorLog(),
                LabTestProperties.defaults()).replay("blocking");

        assertThat(result.replayed()).isZero();
        assertThat(producer.history()).isEmpty();
        assertThat(consumer.committed(java.util.Set.of(DLT))).isEmpty();
    }

    private static ConsumerRecord<String, String> dltRecord(long offset, String key, String value) {
        ConsumerRecord<String, String> r = new ConsumerRecord<>(DLT.topic(), DLT.partition(), offset, key, value);
        r.headers().add("kafka_dlt-exception-message", "bug: NullPointer".getBytes(StandardCharsets.UTF_8));
        r.headers().add("kafka_dlt-original-offset", new byte[8]);
        r.headers().add("trace-id", "t-123".getBytes(StandardCharsets.UTF_8));   // business header survives
        return r;
    }
}

package com.example.kafkalab.producer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.ContainerTestUtils;
import org.springframework.test.web.servlet.MockMvc;

/** Phase 2 against an in-JVM broker: partitioner, headers, interceptor, async, benchmark. */
@SpringBootTest(properties = "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}")
@AutoConfigureMockMvc
@EmbeddedKafka(partitions = 1, kraft = true)
class ProducerLabIntegrationTest {

    @Autowired OrderEventProducer producer;
    @Autowired ProducerLabConsumer consumer;
    @Autowired InterceptorStats stats;
    @Autowired ProducerBenchmark benchmark;
    @Autowired KafkaListenerEndpointRegistry registry;
    @Autowired MockMvc mvc;

    @BeforeEach
    void setUp() {
        ContainerTestUtils.waitForAssignment(registry.getListenerContainer("producer-orders-listener"), 4);
        consumer.clear();
        stats.reset();
    }

    @Test
    void vipPartitionerIsUsedByTheTemplate() {
        List<OrderEventProducer.KeyPlacement> placed =
                producer.placement(Arrays.asList("vip-1", "vip-2", "order-1", "order-2", "order-3", null, null));

        assertThat(placed).filteredOn(p -> p.key() != null && p.key().startsWith("vip-"))
                .allSatisfy(p -> assertThat(p.partition()).isZero());
        assertThat(placed).filteredOn(p -> p.key() == null || !p.key().startsWith("vip-"))
                .allSatisfy(p -> assertThat(p.partition()).isBetween(1, 3));
    }

    @Test
    void callerAndInterceptorHeadersReachTheConsumer() {
        OrderEventProducer.Receipt r = producer.sendSync(
                new OrderEventProducer.OrderEvent("order-9", "hello", "corr-123", "OrderPaid"));

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(consumer.recent()).anySatisfy(e -> {
                    assertThat(e.offset()).isEqualTo(r.offset());
                    assertThat(e.headers())
                            .containsEntry(LabHeaders.CORRELATION_ID, "corr-123")
                            .containsEntry(LabHeaders.EVENT_TYPE, "OrderPaid")
                            .containsKey(LabHeaders.SENT_AT);
                    // DefaultKafkaProducerFactory appends "-<n>" to client.id per producer it creates.
                    assertThat(e.headers().get(LabHeaders.PRODUCER)).startsWith("kafka-lab-orders-producer-");
                    assertThat(e.latencyMs()).isNotNull().isGreaterThanOrEqualTo(0);
                }));
    }

    @Test
    void asyncSendCompletesAndInterceptorCountsAcks() {
        OrderEventProducer.Receipt r = producer.sendAsync(
                new OrderEventProducer.OrderEvent("vip-5", "async", null, null)).join();

        assertThat(r.partition()).isZero();
        assertThat(r.correlationId()).isNotBlank();
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            InterceptorStats.Snapshot s = stats.snapshot();
            assertThat(s.sent()).isEqualTo(1);
            assertThat(s.acked()).isEqualTo(1);
            assertThat(s.ackedPerPartition()).containsEntry(0, 1L);
        });
    }

    @Test
    void compressibleBenchmarkActuallyCompresses() {
        ProducerBenchmark.Result result = benchmark.run(
                new ProducerBenchmark.Request("1", null, 20, null, "gzip", null, 2_000, 500, false, true));

        assertThat(result.errors()).isZero();
        assertThat((Double) result.metrics().get("compression-rate-avg")).isLessThan(0.5);
    }

    @Test
    void idempotenceWithAcksOneIsRejectedAs400() throws Exception {
        mvc.perform(post("/kafka/producer/benchmark")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"acks\":\"1\",\"idempotence\":true,\"count\":10}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid Kafka client config"));
    }
}

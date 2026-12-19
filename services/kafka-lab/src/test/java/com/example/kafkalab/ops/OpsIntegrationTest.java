package com.example.kafkalab.ops;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;

import com.example.kafkalab.consumer.ConsumerIds;
import com.example.kafkalab.ops.AdminOpsService.LagRow;

import io.micrometer.core.instrument.MeterRegistry;

/**
 * Phase 9 against an in-JVM broker (the broker side of "ops" is real: Admin API, configs, offsets).
 * {@code @AutoConfigureObservability}: Spring Boot tests switch tracing and metrics EXPORT (Prometheus) off by
 * default — without it the Tracer is a no-op (no traceparent header) and /actuator/prometheus is 404.
 */
@SpringBootTest(properties = "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}")
@AutoConfigureMockMvc
@AutoConfigureObservability
@EmbeddedKafka(partitions = 1, kraft = true)
class OpsIntegrationTest {

    private static final Duration WAIT = Duration.ofSeconds(30);

    @Autowired AdminOpsService ops;
    @Autowired ConsumerLagMonitor lagMonitor;
    @Autowired TracingDemo tracing;
    @Autowired KafkaTemplate<String, String> template;
    @Autowired Admin admin;
    @Autowired MeterRegistry registry;
    @Autowired MockMvc mvc;

    @Test
    void clusterInfo() {
        Map<String, Object> c = ops.cluster();
        assertThat(c.get("clusterId")).isNotNull();
        assertThat((List<?>) c.get("brokers")).hasSize(1);
    }

    @Test
    @SuppressWarnings("unchecked")
    void topicLifecycle_create_describe_alter_grow_truncate_delete() throws Exception {
        String t = "lab.ops.it-" + UUID.randomUUID().toString().substring(0, 6);
        Map<String, Object> created = ops.createTopic(t, 1, (short) 1, Map.of("retention.ms", "3600000"));
        assertThat((Map<String, String>) created.get("configOverrides")).containsEntry("retention.ms", "3600000");

        assertThat(ops.alterTopicConfig(t, "max.message.bytes", "2048")).containsEntry("max.message.bytes", "2048");
        assertThat(ops.alterTopicConfig(t, "retention.ms", null)).doesNotContainKey("retention.ms");   // reverted

        for (int i = 0; i < 5; i++) {
            template.send(t, 0, "k", "v" + i).get();
        }
        Map<String, Object> truncated = ops.deleteRecords(t, 0, 2);
        assertThat(truncated.get("newBeginningOffset")).isEqualTo(2L);
        Map<String, Object> p0 = ((List<Map<String, Object>>) ops.describeTopic(t).get("partitions")).get(0);
        assertThat(p0).containsEntry("beginningOffset", 2L).containsEntry("endOffset", 5L).containsEntry("records", 3L);

        Map<String, Object> grown = ops.increasePartitions(t, 3);
        assertThat((List<?>) grown.get("partitions")).hasSize(3);
        assertThatThrownBy(() -> ops.increasePartitions(t, 2))           // can never shrink
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("400");

        ops.deleteTopic(t);
        await().atMost(WAIT).until(() -> !ops.topics(false).contains(t));
    }

    @Test
    void guardRailsAndErrorMapping() throws Exception {
        mvc.perform(post("/kafka/ops/topics").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"orders\",\"partitions\":1}"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/kafka/ops/topics/lab.ops.does-not-exist")).andExpect(status().isNotFound());
        String t = "lab.ops.dup-" + UUID.randomUUID().toString().substring(0, 6);
        ops.createTopic(t, 1, (short) 1, null);
        assertThatThrownBy(() -> ops.createTopic(t, 1, (short) 1, null)).hasMessageContaining("409");
    }

    @Test
    void lagIsEndMinusCommitted_andResetMovesIt() throws Exception {
        String t = "lab.ops.lag-" + UUID.randomUUID().toString().substring(0, 6);
        String group = "lab-ops-it-" + UUID.randomUUID().toString().substring(0, 6);
        ops.createTopic(t, 1, (short) 1, null);
        for (int i = 0; i < 5; i++) {
            template.send(t, 0, "k", "v" + i).get();
        }
        // a consumer that processed 2 records and stopped = committed offset 2
        admin.alterConsumerGroupOffsets(group, Map.of(new TopicPartition(t, 0), new OffsetAndMetadata(2))).all().get();
        assertThat(ops.lag(group)).singleElement().satisfies(r -> {
            assertThat(r.committed()).isEqualTo(2);
            assertThat(r.endOffset()).isEqualTo(5);
            assertThat(r.lag()).isEqualTo(3);
        });

        ops.resetOffsets(group, t, "latest", null);
        assertThat(ops.lag(group)).singleElement().extracting(LagRow::lag).isEqualTo(0L);
        ops.resetOffsets(group, t, "earliest", null);
        assertThat(ops.lag(group)).singleElement().extracting(LagRow::lag).isEqualTo(5L);
        ops.resetOffsets(group, t, "offset", 4L);
        assertThat(ops.lag(group)).singleElement().extracting(LagRow::lag).isEqualTo(1L);

        // the monitor publishes it as a gauge (→ /actuator/prometheus kafka_lab_consumer_lag)
        lagMonitor.refresh();
        assertThat(registry.get("kafka.lab.consumer.lag").tag("group", group).tag("topic", t).gauge().value())
                .isEqualTo(1.0);
    }

    @Test
    void resetIsRefusedWhileTheGroupHasActiveMembers() throws Exception {
        // Phase 3 group-demo listener is running → its group has members
        await().atMost(WAIT).until(() -> !((List<?>) ops.describeGroup(ConsumerIds.GROUP_DEMO_GROUP).get("members")).isEmpty());
        mvc.perform(post("/kafka/ops/groups/" + ConsumerIds.GROUP_DEMO_GROUP + "/reset")
                        .param("topic", "lab.consumer.events").param("to", "earliest"))
                .andExpect(status().isConflict());
    }

    @Test
    void healthEndpointsIncludeKafka() throws Exception {
        await().atMost(WAIT).untilAsserted(() -> mvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.components.kafkaCluster.status").value("UP"))
                .andExpect(jsonPath("$.components.kafkaCluster.details.brokers").value(1))
                .andExpect(jsonPath("$.components.kafkaListeners.status").value("UP"))
                .andExpect(jsonPath("$.components.kafkaStreams.status").value("UP")));
        mvc.perform(get("/actuator/health/readiness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.components.kafkaCluster").exists())
                .andExpect(jsonPath("$.components.kafkaStreams").exists());
        mvc.perform(get("/actuator/health/liveness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.components.kafkaCluster").doesNotExist());
    }

    @Test
    void clientMetricsTimersAndEndToEndLatencyAreRecorded() throws Exception {
        mvc.perform(post("/kafka/basic/send").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"key\":\"metrics\",\"message\":\"m1\"}"))
                .andExpect(status().is2xxSuccessful());
        await().atMost(WAIT).untilAsserted(() -> {
            assertThat(registry.find("kafka.lab.e2e.latency").tag("topic", "lab.basic.messages").timer())
                    .isNotNull().satisfies(timer -> assertThat(timer.count()).isPositive());
            assertThat(registry.find("spring.kafka.template").timers()).isNotEmpty();
            assertThat(registry.find("spring.kafka.listener").timers()).isNotEmpty();
            assertThat(registry.find("kafka.producer.record.send.total").functionCounters()).isNotEmpty();
            assertThat(registry.find("kafka.consumer.fetch.manager.records.consumed.total").functionCounters()).isNotEmpty();
        });
        String prometheus = mvc.perform(get("/actuator/prometheus")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(prometheus).contains("kafka_lab_e2e_latency_seconds", "spring_kafka_template_seconds",
                "kafka_producer_record_send_total", "application=\"kafka-lab\"");
    }

    @Test
    void traceContinuesFromProducerToConsumerThroughHeaders() throws Exception {
        TracingDemo.Result r = tracing.trace("hello");
        assertThat(r.producerTraceId()).isNotBlank();
        assertThat(r.sameTrace()).isTrue();
        assertThat(r.consumerMdcTraceId()).isEqualTo(r.producerTraceId());   // log correlation
        assertThat(r.traceparentHeader()).startsWith("00-" + r.producerTraceId() + "-");
    }
}

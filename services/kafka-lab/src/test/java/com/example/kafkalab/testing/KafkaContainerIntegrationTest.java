package com.example.kafkalab.testing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.KafkaContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import com.example.kafkalab.basic.BasicConsumer;
import com.example.kafkalab.basic.BasicProducer;
import com.example.kafkalab.basic.BasicProducer.KafkaSendException;

/**
 * Level 3: the whole app against a REAL broker in Docker — the same image as kafka-compose.yml.
 *
 * <ul>
 *   <li>{@code disabledWithoutDocker = true}: no Docker → the class is SKIPPED, not failed
 *       (so {@code mvn test} stays green on a laptop without Docker and in CI without DinD).</li>
 *   <li>{@code @Container static}: one broker for all tests of the class (started before the Spring context).</li>
 *   <li>{@code @DynamicPropertySource}: this app's factories read {@code spring.kafka.bootstrap-servers}
 *       directly, so {@code @ServiceConnection} (which only feeds Boot's auto-configuration through
 *       KafkaConnectionDetails) would NOT reach them.</li>
 * </ul>
 * Worth the extra time for what the embedded broker can't do: the real image/version, real networking
 * (pause the broker container), broker configs as in production.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest
@AutoConfigureMockMvc
class KafkaContainerIntegrationTest {

    @Container
    static final KafkaContainer KAFKA = new KafkaContainer(DockerImageName.parse("confluentinc/cp-kafka:7.6.0"))
            .withKraft();

    @DynamicPropertySource
    static void kafkaProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    }

    @Autowired MockMvc mvc;
    @Autowired BasicProducer producer;
    @Autowired BasicConsumer consumer;

    @Test
    void restSendIsConsumedThroughTheRealBroker() throws Exception {
        consumer.clear();
        mvc.perform(post("/kafka/basic/send").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"key\":\"tc-1\",\"message\":\"hello from testcontainers\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.topic").value("lab.basic.messages"));

        await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                assertThat(consumer.recent()).anySatisfy(m -> assertThat(m.value()).isEqualTo("hello from testcontainers")));
    }

    @Test
    void brokerOutage_sendTimesOut_thenRecoversWithoutRestartingTheApp() {
        producer.send("warm-up", "ok");                                   // metadata cached, connection open
        var docker = KAFKA.getDockerClient();
        docker.pauseContainerCmd(KAFKA.getContainerId()).exec();          // broker frozen: TCP open, no answers
        try {
            assertThatThrownBy(() -> producer.send("during-outage", "lost?"))
                    .isInstanceOf(KafkaSendException.class)
                    .hasMessageContaining("No ack from Kafka");
        } finally {
            docker.unpauseContainerCmd(KAFKA.getContainerId()).exec();
        }
        // same producer instance reconnects by itself; delivery.timeout.ms (120 s) was not exceeded, so the
        // "timed-out" record is usually still delivered later → the caller must treat a timeout as UNKNOWN, not failed
        await().atMost(Duration.ofSeconds(60)).ignoreExceptions()
                .until(() -> producer.send("after-outage", "ok").offset() >= 0);
    }
}

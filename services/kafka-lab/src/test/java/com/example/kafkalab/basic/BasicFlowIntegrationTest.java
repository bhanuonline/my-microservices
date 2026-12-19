package com.example.kafkalab.basic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.TopicDescription;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.ContainerTestUtils;

/**
 * Full Phase 1 round trip against an in-JVM broker (no Docker):
 * topic created by KafkaAdmin → producer sends → @KafkaListener receives.
 */
@SpringBootTest(properties = "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}")
@EmbeddedKafka(partitions = 1, kraft = true)
class BasicFlowIntegrationTest {

    @Autowired BasicProducer producer;
    @Autowired BasicConsumer consumer;
    @Autowired KafkaAdmin kafkaAdmin;
    @Autowired KafkaListenerEndpointRegistry registry;

    @BeforeEach
    void waitForPartitionsAssigned() {
        // Sending before the listener owns its partitions is fine with auto.offset.reset=earliest,
        // but waiting keeps the test deterministic. 3 partitions over 3 threads.
        ContainerTestUtils.waitForAssignment(registry.getListenerContainer("basic-listener"), 3);
        consumer.clear();
    }

    @Test
    void topicIsCreatedFromNewTopicBean() throws Exception {
        try (AdminClient admin = AdminClient.create(kafkaAdmin.getConfigurationProperties())) {
            TopicDescription d = admin.describeTopics(List.of("lab.basic.messages"))
                    .allTopicNames().get().get("lab.basic.messages");
            assertThat(d.partitions()).hasSize(3);
        }
    }

    @Test
    void sentMessageIsReceivedWithItsMetadata() {
        BasicProducer.SendReceipt receipt = producer.send("user-1", "hello kafka");

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(consumer.recent()).anySatisfy(m -> {
                    assertThat(m.value()).isEqualTo("hello kafka");
                    assertThat(m.key()).isEqualTo("user-1");
                    assertThat(m.partition()).isEqualTo(receipt.partition());
                    assertThat(m.offset()).isEqualTo(receipt.offset());
                }));
    }

    @Test
    void sameKeyAlwaysLandsOnSamePartition() {
        Set<Integer> partitions = java.util.stream.IntStream.range(0, 10)
                .mapToObj(i -> producer.send("order-42", "event-" + i).partition())
                .collect(Collectors.toSet());

        assertThat(partitions).hasSize(1);
    }
}

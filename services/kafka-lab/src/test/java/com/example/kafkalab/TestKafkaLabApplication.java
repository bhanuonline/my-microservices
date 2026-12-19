package com.example.kafkalab;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.containers.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Dev-time runner: the REAL app + a throw-away Kafka in Docker, no compose file needed.
 *
 * <pre>mvn spring-boot:test-run      (or run main() from the IDE)</pre>
 *
 * The container is a bean, so it lives and dies with the application context. {@code @TestConfiguration}
 * keeps it out of component scanning → the normal @SpringBootTest tests never start it.
 */
public class TestKafkaLabApplication {

    public static void main(String[] args) {
        SpringApplication.from(KafkaLabApplication::main).with(LocalKafka.class).run(args);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class LocalKafka {

        @Bean
        KafkaContainer kafkaContainer(DynamicPropertyRegistry properties) {
            KafkaContainer kafka = new KafkaContainer(DockerImageName.parse("confluentinc/cp-kafka:7.6.0")).withKraft();
            // Boot 3.1–3.3: register properties from a container bean (no @ServiceConnection: see
            // KafkaContainerIntegrationTest for why this app needs the plain property)
            properties.add("spring.kafka.bootstrap-servers", kafka::getBootstrapServers);
            return kafka;
        }
    }
}

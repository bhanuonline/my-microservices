package com.example.kafkalab.config;

import java.util.HashMap;
import java.util.Map;

import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;

/**
 * Producer side, built by hand (no Boot auto-config) so every setting is visible.
 *
 * <p>Flow: {@code KafkaTemplate.send()} → serializer turns key/value into bytes →
 * partitioner picks a partition (hash of key, or "sticky" batching when key is null) →
 * record is buffered in a batch → a background I/O thread sends the batch to the
 * partition's leader broker → broker acks according to {@code acks}.
 */
@Configuration
public class KafkaProducerConfig {

    /** {@code @Primary}: later phases add more factories/templates; un-qualified injection gets this one. */
    @Bean
    @Primary
    public ProducerFactory<String, String> stringProducerFactory(
            @Value("${spring.kafka.bootstrap-servers}") String bootstrapServers) {
        Map<String, Object> cfg = new HashMap<>();
        cfg.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        cfg.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        cfg.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        // Safe defaults (also the Kafka 3.x client defaults), explained in depth in Phase 2.
        cfg.put(ProducerConfig.ACKS_CONFIG, "all");                 // wait for all in-sync replicas
        cfg.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true);    // no duplicates on retry
        cfg.put(ProducerConfig.CLIENT_ID_CONFIG, "kafka-lab-basic-producer");
        return new DefaultKafkaProducerFactory<>(cfg);
    }

    /** Thread-safe; one instance is shared by the whole app. */
    @Bean
    @Primary
    public KafkaTemplate<String, String> stringKafkaTemplate(ProducerFactory<String, String> stringProducerFactory) {
        return new KafkaTemplate<>(stringProducerFactory);
    }
}

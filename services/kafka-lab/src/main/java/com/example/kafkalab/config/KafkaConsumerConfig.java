package com.example.kafkalab.config;

import java.util.HashMap;
import java.util.Map;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;

/**
 * Consumer side, built by hand.
 *
 * <p>Each {@code @KafkaListener} gets a listener container from the factory. The container
 * owns a {@code KafkaConsumer} per thread and runs the poll loop:
 * {@code poll()} → call your method for each record → commit offsets → poll again.
 * You never call {@code poll()} yourself.
 */
@Configuration
public class KafkaConsumerConfig {

    /** Shared by every String listener in the lab; per-listener differences go in {@code @KafkaListener(properties=...)}. */
    @Bean
    @Primary
    public ConsumerFactory<String, String> stringConsumerFactory(
            @Value("${spring.kafka.bootstrap-servers}") String bootstrapServers) {
        Map<String, Object> cfg = new HashMap<>();
        cfg.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        cfg.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        cfg.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        // Where a NEW group (no committed offset yet) starts reading: earliest = from the beginning.
        cfg.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        // Let the Spring container commit after the listener returns (AckMode.BATCH by default)
        // instead of the Kafka client committing on a timer. Phase 3 goes deeper.
        cfg.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        return new DefaultKafkaConsumerFactory<>(cfg);
    }

    /**
     * The bean name {@code kafkaListenerContainerFactory} is the default every
     * {@code @KafkaListener} uses when it does not name a factory.
     */
    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, String> kafkaListenerContainerFactory(
            ConsumerFactory<String, String> stringConsumerFactory, KafkaLabProperties props) {
        var factory = new ConcurrentKafkaListenerContainerFactory<String, String>();
        factory.setConsumerFactory(stringConsumerFactory);
        // N threads, each a separate consumer in the same group. Threads beyond the
        // partition count sit idle — so concurrency should be <= partitions.
        factory.setConcurrency(props.consumer().concurrency());
        return factory;
    }
}

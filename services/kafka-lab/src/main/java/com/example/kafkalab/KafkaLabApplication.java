package com.example.kafkalab;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * kafka-lab — one package per Kafka concept, each triggered by REST.
 * Phase 1: {@code basic} (topic creation, simple producer, @KafkaListener consumer).
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class KafkaLabApplication {

    public static void main(String[] args) {
        SpringApplication.run(KafkaLabApplication.class, args);
    }
}

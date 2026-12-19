package com.example.kafkalab.ops;

import java.util.HashMap;
import java.util.Map;

import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.scheduling.annotation.EnableScheduling;

import io.micrometer.core.instrument.MeterRegistry;

/** Phase 9 wiring: one long-lived Admin client, client instrumentation, scheduling for the lag monitor. */
@Configuration
@EnableScheduling
public class OpsConfig {

    public static final String TRACE_TOPIC = "lab.ops.traced";

    /**
     * {@code KafkaAdmin} creates a short-lived client per call; for frequent ops calls (lag every 10 s, REST)
     * keep ONE {@link Admin} — it is thread-safe. Short timeouts: an ops endpoint should fail fast (→ 503)
     * rather than hang for the default 60 s when the broker is down.
     */
    @Bean(destroyMethod = "close")
    public Admin opsAdmin(KafkaAdmin kafkaAdmin) {
        Map<String, Object> cfg = new HashMap<>(kafkaAdmin.getConfigurationProperties());
        cfg.put(AdminClientConfig.CLIENT_ID_CONFIG, "kafka-lab-ops");
        cfg.put(AdminClientConfig.REQUEST_TIMEOUT_MS_CONFIG, 5_000);
        cfg.put(AdminClientConfig.DEFAULT_API_TIMEOUT_MS_CONFIG, 10_000);
        return Admin.create(cfg);
    }

    /** static: a BeanPostProcessor must be created before ordinary beans (and not drag them in early). */
    @Bean
    public static KafkaInstrumentation kafkaInstrumentation(ObjectProvider<MeterRegistry> registry) {
        return new KafkaInstrumentation(registry);
    }

    @Bean
    public NewTopic tracedTopic() {
        return TopicBuilder.name(TRACE_TOPIC).partitions(3).replicas(1).build();
    }
}

package com.example.kafkalab.config;

import java.util.HashMap;
import java.util.Map;

import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.config.TopicConfig;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin;

import com.example.kafkalab.security.KafkaSecurityProperties;

/**
 * Topics as code.
 *
 * <p>On startup {@link KafkaAdmin} finds every {@link NewTopic} bean and creates the missing
 * topics. If a topic already exists with FEWER partitions it adds partitions (it never
 * removes them — Kafka cannot shrink a topic). Other settings of an existing topic are
 * not changed unless {@code setModifyTopicConfigs(true)} is set.
 */
@Configuration
public class KafkaTopicConfig {

    @Bean
    public KafkaAdmin kafkaAdmin(@Value("${spring.kafka.bootstrap-servers}") String bootstrapServers,
                                 KafkaSecurityProperties security) {
        Map<String, Object> cfg = new HashMap<>();
        cfg.put(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        cfg.putAll(security.clientConfigs());   // Phase 10: empty unless kafka-lab.security.enabled
        KafkaAdmin admin = new KafkaAdmin(cfg);
        // false (default): the app still starts when the broker is down, but topic creation is
        // skipped (it only runs at startup) — restart once Kafka is up.
        admin.setFatalIfBrokerNotAvailable(false);
        // Keep retention etc. in sync with this code if someone changed them in Kafka UI.
        admin.setModifyTopicConfigs(true);
        return admin;
    }

    @Bean
    public NewTopic basicTopic(KafkaLabProperties props) {
        KafkaLabProperties.TopicSpec spec = props.topics().basic();
        return TopicBuilder.name(spec.name())
                .partitions(spec.partitions())
                .replicas(spec.replicas())
                .config(TopicConfig.RETENTION_MS_CONFIG, String.valueOf(spec.retentionMs()))
                // "delete" = drop old segments by time/size. "compact" = keep latest value per key (Phase 7).
                .config(TopicConfig.CLEANUP_POLICY_CONFIG, TopicConfig.CLEANUP_POLICY_DELETE)
                .build();
    }
}

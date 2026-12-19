package com.example.kafkalab.producer;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.config.TopicConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;

import com.example.kafkalab.config.KafkaLabProperties;

/**
 * Phase 2 producer: every important producer setting, spelled out.
 * Injected with {@code @Qualifier("labKafkaTemplate")}.
 */
@Configuration
public class ProducerLabConfig {

    @Bean
    public NewTopic producerOrdersTopic(KafkaLabProperties props) {
        return topic(props.topics().producerOrders());
    }

    @Bean
    public NewTopic producerBenchTopic(KafkaLabProperties props) {
        return topic(props.topics().producerBench());
    }

    private static NewTopic topic(KafkaLabProperties.TopicSpec spec) {
        return TopicBuilder.name(spec.name())
                .partitions(spec.partitions())
                .replicas(spec.replicas())
                .config(TopicConfig.RETENTION_MS_CONFIG, String.valueOf(spec.retentionMs()))
                .build();
    }

    @Bean
    public InterceptorStats interceptorStats() {
        return new InterceptorStats();
    }

    /**
     * Settings shared by the lab producer and the benchmark (which overrides some of them).
     * A static helper, not a bean: a {@code Map<String, Object>} injection point would make Spring
     * collect every bean in the context by name.
     */
    public static Map<String, Object> baseProducerConfigs(String bootstrapServers) {
        Map<String, Object> cfg = new HashMap<>();
        cfg.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        cfg.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        cfg.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);

        // ── Durability ────────────────────────────────────────────────
        // acks=all: leader waits until every in-sync replica has the record.
        // Combined with topic min.insync.replicas=2 (on a 3-broker cluster) → no loss if one broker dies.
        cfg.put(ProducerConfig.ACKS_CONFIG, "all");
        // Idempotence: broker de-duplicates retries using (producerId, sequence number).
        // Requires acks=all, retries > 0, max.in.flight <= 5.
        cfg.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true);
        cfg.put(ProducerConfig.MAX_IN_FLIGHT_REQUESTS_PER_CONNECTION, 5);

        // ── Retries & timeouts ────────────────────────────────────────
        // Retry "forever", but bounded by delivery.timeout.ms (total time per record incl. retries).
        cfg.put(ProducerConfig.RETRIES_CONFIG, Integer.MAX_VALUE);
        cfg.put(ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG, 30_000);  // must be >= linger.ms + request.timeout.ms
        cfg.put(ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG, 10_000);   // one request to the broker
        cfg.put(ProducerConfig.RETRY_BACKOFF_MS_CONFIG, 100);
        // send() itself BLOCKS up to max.block.ms if metadata is unknown or the buffer is full.
        // Default 60s — lowered so "fire-and-forget" fails fast when Kafka is down.
        cfg.put(ProducerConfig.MAX_BLOCK_MS_CONFIG, 5_000);

        // ── Batching & compression (throughput vs latency) ────────────
        cfg.put(ProducerConfig.LINGER_MS_CONFIG, 5);            // wait up to 5 ms to fill a batch
        cfg.put(ProducerConfig.BATCH_SIZE_CONFIG, 32 * 1024);   // max bytes per partition batch
        cfg.put(ProducerConfig.COMPRESSION_TYPE_CONFIG, "lz4"); // whole batch compressed; broker stores it compressed
        cfg.put(ProducerConfig.BUFFER_MEMORY_CONFIG, 32L * 1024 * 1024); // total memory for unsent batches
        return cfg;
    }

    @Bean
    public ProducerFactory<String, String> labProducerFactory(
            @Value("${spring.kafka.bootstrap-servers}") String bootstrapServers, InterceptorStats stats) {
        Map<String, Object> cfg = baseProducerConfigs(bootstrapServers);
        cfg.put(ProducerConfig.CLIENT_ID_CONFIG, "kafka-lab-orders-producer");
        cfg.put(ProducerConfig.PARTITIONER_CLASS_CONFIG, VipPartitioner.class);
        cfg.put(ProducerConfig.INTERCEPTOR_CLASSES_CONFIG, List.of(AuditProducerInterceptor.class));
        // Not a Kafka setting: an object handed to the interceptor's configure().
        cfg.put(AuditProducerInterceptor.STATS_CONFIG, stats);
        return new DefaultKafkaProducerFactory<>(cfg);
    }

    @Bean
    public KafkaTemplate<String, String> labKafkaTemplate(
            @Qualifier("labProducerFactory") ProducerFactory<String, String> labProducerFactory) {
        KafkaTemplate<String, String> template = new KafkaTemplate<>(labProducerFactory);
        // Spring-level hook (in addition to the native interceptor): called for every success/failure.
        template.setProducerListener(new LoggingResultListener());
        return template;
    }
}

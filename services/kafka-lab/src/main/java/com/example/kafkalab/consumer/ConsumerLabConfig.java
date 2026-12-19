package com.example.kafkalab.consumer;

import java.util.HashMap;
import java.util.Map;

import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.CooperativeStickyAssignor;
import org.apache.kafka.common.config.TopicConfig;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.listener.ContainerProperties.AckMode;

import com.example.kafkalab.config.KafkaLabProperties;

/**
 * Phase 3 container factories. All share Phase 1's {@code stringConsumerFactory} (same client
 * settings); a factory only differs in CONTAINER behaviour: ack mode, batch, filter, rebalance hook.
 * Client-level differences per listener go in {@code @KafkaListener(properties = ...)} instead.
 */
@Configuration
public class ConsumerLabConfig {

    @Bean
    public NewTopic consumerEventsTopic(KafkaLabProperties props) {
        KafkaLabProperties.TopicSpec spec = props.topics().consumerEvents();
        return TopicBuilder.name(spec.name())
                .partitions(spec.partitions())
                .replicas(spec.replicas())
                .config(TopicConfig.RETENTION_MS_CONFIG, String.valueOf(spec.retentionMs()))
                .build();
    }

    /**
     * AckMode.RECORD: commit after EACH record — fewest duplicates after a crash, most commit traffic.
     * Cooperative-sticky assignor: incremental rebalancing — only moved partitions stop.
     */
    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, String> groupDemoFactory(
            ConsumerFactory<String, String> stringConsumerFactory, RebalanceLog rebalanceLog,
            KafkaLabProperties props) {
        // Own ConsumerFactory = shared settings + group-demo-only client settings.
        // (A first attempt via factory.getContainerProperties().setKafkaConsumerProperties(...) did not
        // take effect here — the group silently stayed on "range". A dedicated factory is explicit.)
        Map<String, Object> cfg = new HashMap<>(stringConsumerFactory.getConfigurationProperties());
        cfg.put(ConsumerConfig.PARTITION_ASSIGNMENT_STRATEGY_CONFIG, CooperativeStickyAssignor.class.getName());
        String instanceId = props.consumer().groupInstanceId();
        if (instanceId != null && !instanceId.isBlank()) {
            // Static membership: Spring appends -0, -1, ... per concurrent consumer.
            cfg.put(ConsumerConfig.GROUP_INSTANCE_ID_CONFIG, instanceId);
        }

        var factory = new ConcurrentKafkaListenerContainerFactory<String, String>();
        factory.setConsumerFactory(new DefaultKafkaConsumerFactory<>(cfg));
        factory.getContainerProperties().setAckMode(AckMode.RECORD);
        factory.getContainerProperties().setConsumerRebalanceListener(rebalanceLog);
        return factory;
    }

    /**
     * MANUAL_IMMEDIATE: the listener calls {@code ack.acknowledge()} and the offset is committed
     * right away (synchronously, on the consumer thread). MANUAL would queue it and commit with the
     * next batch commit instead.
     */
    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, String> manualAckFactory(
            ConsumerFactory<String, String> stringConsumerFactory) {
        var factory = new ConcurrentKafkaListenerContainerFactory<String, String>();
        factory.setConsumerFactory(stringConsumerFactory);
        factory.getContainerProperties().setAckMode(AckMode.MANUAL_IMMEDIATE);
        return factory;
    }

    /** Batch listener: the method gets everything one poll() returned (≤ max.poll.records). AckMode.BATCH. */
    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, String> batchFactory(
            ConsumerFactory<String, String> stringConsumerFactory) {
        var factory = new ConcurrentKafkaListenerContainerFactory<String, String>();
        factory.setConsumerFactory(stringConsumerFactory);
        factory.setBatchListener(true);
        factory.getContainerProperties().setAckMode(AckMode.BATCH);
        return factory;
    }

    /**
     * Filtering: the strategy returns {@code true} to DISCARD a record before the listener sees it.
     * {@code ackDiscarded=true}: discarded records still count as processed for commits (only matters
     * with manual ack modes; with BATCH/RECORD the offset moves on anyway).
     */
    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, String> filterFactory(
            ConsumerFactory<String, String> stringConsumerFactory, ConsumptionLog consumptionLog) {
        var factory = new ConcurrentKafkaListenerContainerFactory<String, String>();
        factory.setConsumerFactory(stringConsumerFactory);
        factory.setRecordFilterStrategy(record -> {
            boolean discard = record.value() != null && record.value().contains("ignore");
            if (discard) {
                consumptionLog.recordFiltered(ConsumerIds.FILTER);
            }
            return discard;
        });
        factory.setAckDiscarded(true);
        return factory;
    }
}

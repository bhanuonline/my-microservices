package com.example.kafkalab.streams;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.streams.StreamsBuilder;
import org.apache.kafka.streams.StreamsConfig;
import org.apache.kafka.streams.errors.StreamsUncaughtExceptionHandler.StreamThreadExceptionResponse;
import org.apache.kafka.streams.kstream.KStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;
import org.springframework.kafka.annotation.EnableKafkaStreams;
import org.springframework.kafka.annotation.KafkaStreamsDefaultConfiguration;
import org.springframework.kafka.config.KafkaStreamsConfiguration;
import org.springframework.kafka.config.StreamsBuilderFactoryBeanConfigurer;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.util.StringUtils;

import com.example.kafkalab.streams.StreamsModel.Order;

/**
 * Spring wiring for Phase 8.
 *
 * <p>{@code @EnableKafkaStreams} registers a {@code StreamsBuilderFactoryBean} ("defaultKafkaStreamsBuilder").
 * It reads OUR {@code defaultKafkaStreamsConfig} bean (Boot's own one backs off), exposes the
 * {@link StreamsBuilder} to inject, builds the topology after all beans exist and starts/stops the
 * {@code KafkaStreams} instance with the application context (SmartLifecycle).
 */
@Configuration
@EnableKafkaStreams
public class StreamsLabConfig {

    private static final Logger log = LoggerFactory.getLogger(StreamsLabConfig.class);

    @Bean(name = KafkaStreamsDefaultConfiguration.DEFAULT_STREAMS_CONFIG_BEAN_NAME)
    public KafkaStreamsConfiguration defaultKafkaStreamsConfig(
            @Value("${spring.kafka.bootstrap-servers}") String bootstrap,
            @Value("${kafka-lab.streams.application-id}") String applicationId,
            @Value("${kafka-lab.streams.state-dir:}") String stateDir,
            @Value("${kafka-lab.streams.processing-guarantee}") String guarantee,
            @Value("${kafka-lab.streams.threads}") int threads,
            @Value("${server.port:8120}") int port,
            com.example.kafkalab.security.KafkaSecurityProperties security) {
        Map<String, Object> p = new HashMap<>();
        LabTopology.commonProps().forEach((k, v) -> p.put((String) k, v));
        // application.id = consumer group id + prefix of every internal topic + state sub-directory
        p.put(StreamsConfig.APPLICATION_ID_CONFIG, applicationId);
        p.put(StreamsConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrap);
        p.put(StreamsConfig.NUM_STREAM_THREADS_CONFIG, threads);
        p.put(StreamsConfig.PROCESSING_GUARANTEE_CONFIG, guarantee);   // at_least_once | exactly_once_v2
        p.put(StreamsConfig.REPLICATION_FACTOR_CONFIG, 1);              // internal topics; 3 in production
        // Advertised to other instances via the group protocol → queryMetadataForKey() can tell WHICH
        // instance hosts a key (you then forward the interactive query there over HTTP).
        p.put(StreamsConfig.APPLICATION_SERVER_CONFIG, "localhost:" + port);
        p.put(StreamsConfig.STATE_DIR_CONFIG, resolveStateDir(stateDir));
        p.putAll(security.clientConfigs());     // Phase 10: Streams' internal clients authenticate too
        return new KafkaStreamsConfiguration(p);
    }

    /**
     * Blank → a fresh temp dir per start: two contexts in one JVM (tests) must not share a state dir
     * (the second instance would fail to lock it). Set KAFKA_STREAMS_STATE_DIR to a stable path to keep
     * RocksDB state across restarts (otherwise it is restored from the changelog topics each start).
     */
    private static String resolveStateDir(String configured) {
        if (StringUtils.hasText(configured)) {
            return configured;
        }
        try {
            return Files.createTempDirectory("kafka-lab-streams").toString();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Bean
    public StreamsBuilderFactoryBeanConfigurer streamsLifecycle(StreamsStateTracker tracker) {
        return factoryBean -> {
            // Default response is SHUTDOWN_CLIENT. REPLACE_THREAD restarts the failed stream thread
            // (its tasks are re-initialised from committed offsets + changelogs).
            factoryBean.setStreamsUncaughtExceptionHandler(ex -> {
                log.error("stream thread died, replacing it", ex);
                tracker.recordError(ex);
                return StreamThreadExceptionResponse.REPLACE_THREAD;
            });
            factoryBean.setStateListener(tracker::onChange);
        };
    }

    @Bean
    public LabTopology labTopology(Jackson2ObjectMapperBuilder jackson) {
        return new LabTopology(jackson.build());
    }

    /** Adds the processors to the shared StreamsBuilder; the factory bean builds the Topology on start. */
    @Bean
    public KStream<String, Order> validOrdersStream(StreamsBuilder builder, LabTopology topology) {
        return topology.build(builder);
    }

    /**
     * Source and sink topics must exist before the app starts (a missing SOURCE topic is fatal for
     * Streams). Internal topics (-repartition, -changelog) are created by Streams itself.
     * Joined/co-partitioned topics MUST have the same partition count: orders/payments, and the
     * repartitioned orders/customers (Streams sizes the repartition topic to match).
     */
    @Bean
    public KafkaAdmin.NewTopics streamsTopics() {
        List<NewTopic> topics = new java.util.ArrayList<>();
        for (String t : List.of(LabTopology.ORDERS, LabTopology.PAYMENTS, LabTopology.ORDERS_INVALID,
                LabTopology.ORDERS_LARGE, LabTopology.ORDERS_ENRICHED, LabTopology.ORDERS_PAID,
                LabTopology.CATEGORY_COUNTS)) {
            topics.add(TopicBuilder.name(t).partitions(3).replicas(1).build());
        }
        for (String t : List.of(LabTopology.CUSTOMERS, LabTopology.PRODUCTS, LabTopology.CUSTOMER_TOTALS)) {
            topics.add(TopicBuilder.name(t).partitions(3).replicas(1).compact().build());   // tables → compacted
        }
        return new KafkaAdmin.NewTopics(topics.toArray(NewTopic[]::new));
    }
}

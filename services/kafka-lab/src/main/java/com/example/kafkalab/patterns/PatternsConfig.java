package com.example.kafkalab.patterns;

import java.time.Duration;
import java.util.UUID;

import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.config.TopicConfig;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.listener.ConcurrentMessageListenerContainer;
import org.springframework.kafka.requestreply.ReplyingKafkaTemplate;

/** Phase 7 topics + request-reply wiring. */
@Configuration
public class PatternsConfig {

    /** Topic names (Phase 7 keeps them as constants instead of growing KafkaLabProperties further). */
    public static final class Topics {
        public static final String PRICE_REQUESTS = "lab.patterns.price-requests";
        public static final String PRICE_REPLIES = "lab.patterns.price-replies";
        public static final String PROFILES = "lab.patterns.customer-profiles";   // compacted
        public static final String ORDERING = "lab.patterns.ordering";
        public static final String ACCOUNT_EVENTS = "lab.patterns.account-events"; // event store
        public static final String SAGA = "lab.patterns.saga";

        private Topics() {
        }
    }

    @Bean
    public NewTopic priceRequestsTopic() {
        return TopicBuilder.name(Topics.PRICE_REQUESTS).partitions(3).replicas(1).build();
    }

    @Bean
    public NewTopic priceRepliesTopic() {
        return TopicBuilder.name(Topics.PRICE_REPLIES).partitions(3).replicas(1).build();
    }

    /**
     * Compacted topic: the log cleaner keeps at least the LATEST record per key (older ones are removed
     * in the background). A null value (tombstone) deletes the key after delete.retention.ms.
     * Aggressive settings so compaction is visible quickly on a dev broker:
     * <ul>
     *   <li>segment.ms 10 s — only CLOSED segments are compacted; the active one never is</li>
     *   <li>min.cleanable.dirty.ratio 0.01 — clean as soon as 1% of the log is "dirty" (default 0.5)</li>
     *   <li>delete.retention.ms 60 s — how long tombstones stay readable for slow consumers</li>
     * </ul>
     */
    @Bean
    public NewTopic profilesTopic() {
        return TopicBuilder.name(Topics.PROFILES).partitions(3).replicas(1)
                .compact()
                .config(TopicConfig.SEGMENT_MS_CONFIG, "10000")
                .config(TopicConfig.MIN_CLEANABLE_DIRTY_RATIO_CONFIG, "0.01")
                .config(TopicConfig.DELETE_RETENTION_MS_CONFIG, "60000")
                .config(TopicConfig.MIN_COMPACTION_LAG_MS_CONFIG, "0")
                .build();
    }

    @Bean
    public NewTopic orderingTopic() {
        return TopicBuilder.name(Topics.ORDERING).partitions(3).replicas(1).build();
    }

    /** Event store: events are the source of truth → keep them forever (retention.ms = -1). */
    @Bean
    public NewTopic accountEventsTopic() {
        return TopicBuilder.name(Topics.ACCOUNT_EVENTS).partitions(3).replicas(1)
                .config(TopicConfig.RETENTION_MS_CONFIG, "-1").build();
    }

    @Bean
    public NewTopic sagaTopic() {
        return TopicBuilder.name(Topics.SAGA).partitions(3).replicas(1).build();
    }

    // ── request-reply ───────────────────────────────────────────────────

    /**
     * Server side: a listener whose return value is sent as the reply ({@code @SendTo}) needs a
     * reply template on its container factory.
     */
    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, String> replyingServerFactory(
            ConsumerFactory<String, String> stringConsumerFactory, KafkaTemplate<String, String> stringKafkaTemplate) {
        var factory = new ConcurrentKafkaListenerContainerFactory<String, String>();
        factory.setConsumerFactory(stringConsumerFactory);
        factory.setReplyTemplate(stringKafkaTemplate);
        return factory;
    }

    /**
     * Client side: container on the replies topic. Group id is UNIQUE PER INSTANCE so every instance
     * gets every reply and picks its own by correlation id (others are ignored). Alternative: one
     * group + a reply-partition header per instance.
     */
    @Bean
    public ConcurrentMessageListenerContainer<String, String> priceRepliesContainer(
            ConcurrentKafkaListenerContainerFactory<String, String> kafkaListenerContainerFactory) {
        ConcurrentMessageListenerContainer<String, String> container =
                kafkaListenerContainerFactory.createContainer(Topics.PRICE_REPLIES);
        container.getContainerProperties().setGroupId("kafka-lab-price-replies-" + UUID.randomUUID());
        container.setAutoStartup(false); // started by the ReplyingKafkaTemplate
        return container;
    }

    @Bean
    public ReplyingKafkaTemplate<String, String, String> priceReplyingTemplate(
            @Qualifier("stringProducerFactory") ProducerFactory<String, String> pf,
            ConcurrentMessageListenerContainer<String, String> priceRepliesContainer) {
        var template = new ReplyingKafkaTemplate<>(pf, priceRepliesContainer);
        template.setDefaultReplyTimeout(Duration.ofSeconds(3));
        // Replies for OTHER instances' requests are normal with a shared reply topic → log at DEBUG, not ERROR.
        template.setSharedReplyTopic(true);
        return template;
    }
}

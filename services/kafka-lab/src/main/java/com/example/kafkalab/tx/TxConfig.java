package com.example.kafkalab.tx;

import java.util.Map;

import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.config.TopicConfig;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.listener.DefaultAfterRollbackProcessor;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.transaction.KafkaTransactionManager;
import org.springframework.util.backoff.FixedBackOff;

import com.example.kafkalab.config.KafkaLabProperties;
import com.example.kafkalab.producer.ProducerLabConfig;

/**
 * Phase 6 wiring.
 *
 * <p>Transactional producer = a producer with {@code transactional.id}. Spring sets it to
 * {@code transactionIdPrefix + n} per physical producer. The id lets the broker FENCE an older
 * instance with the same id (zombie fencing) and finish/abort its open transactions on restart.
 *
 * <p>NOTE: {@link KafkaTransactionManager} is created inside the container factory, NOT as a bean.
 * Boot's JDBC {@code transactionManager} is {@code @ConditionalOnMissingBean(TransactionManager)};
 * a Kafka TM bean would silently replace it and Phase 5's {@code @Transactional} wallet would run
 * in a Kafka transaction instead of a DB one.
 */
@Configuration
public class TxConfig {

    public static final String TX_ID_PREFIX = "kafka-lab-tx-";

    @Bean
    public NewTopic txEventsTopic(KafkaLabProperties p) {
        return topic(p.topics().txEvents());
    }

    @Bean
    public NewTopic txOrdersTopic(KafkaLabProperties p) {
        return topic(p.topics().txOrders());
    }

    @Bean
    public NewTopic txInvoicesTopic(KafkaLabProperties p) {
        return topic(p.topics().txInvoices());
    }

    @Bean
    public NewTopic txSemanticsTopic(KafkaLabProperties p) {
        return topic(p.topics().txSemantics());
    }

    private static NewTopic topic(KafkaLabProperties.TopicSpec spec) {
        return TopicBuilder.name(spec.name()).partitions(spec.partitions()).replicas(spec.replicas())
                .config(TopicConfig.RETENTION_MS_CONFIG, String.valueOf(spec.retentionMs())).build();
    }

    @Bean
    public ProducerFactory<String, String> txProducerFactory(@Value("${spring.kafka.bootstrap-servers}") String bootstrap) {
        Map<String, Object> cfg = ProducerLabConfig.baseProducerConfigs(bootstrap);
        cfg.put(ProducerConfig.CLIENT_ID_CONFIG, "kafka-lab-tx");
        // Max time a transaction may stay open before the broker aborts it (default 60 s).
        cfg.put(ProducerConfig.TRANSACTION_TIMEOUT_CONFIG, 30_000);
        // initTransactions() (first use of each producer) is bounded by max.block.ms. Phase 2's 5 s is
        // too tight when the broker must first create __transaction_state.
        cfg.put(ProducerConfig.MAX_BLOCK_MS_CONFIG, 30_000);
        DefaultKafkaProducerFactory<String, String> pf = new DefaultKafkaProducerFactory<>(cfg);
        pf.setTransactionIdPrefix(TX_ID_PREFIX);  // makes the factory transactional (implies idempotence)
        return pf;
    }

    /**
     * A transactional template: every send() must run inside a transaction
     * ({@code executeInTransaction}, a listener container transaction, or {@code @Transactional}
     * with a Kafka TM). Outside one it throws "No transaction is in process".
     */
    @Bean
    public KafkaTemplate<String, String> txKafkaTemplate(@Qualifier("txProducerFactory") ProducerFactory<String, String> pf) {
        return new KafkaTemplate<>(pf);
    }

    /**
     * Consume-process-produce with exactly-once:
     * the container starts a Kafka transaction BEFORE calling the listener; sends through
     * {@code txKafkaTemplate} join it; after the listener returns the container adds the consumed
     * offsets to the same transaction ({@code sendOffsetsToTransaction}) and commits.
     * → output records + input offsets become visible atomically, or not at all.
     */
    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, String> eosFactory(
            ConsumerFactory<String, String> stringConsumerFactory,
            @Qualifier("txProducerFactory") ProducerFactory<String, String> txProducerFactory) {
        var factory = new ConcurrentKafkaListenerContainerFactory<String, String>();
        factory.setConsumerFactory(stringConsumerFactory);
        // spring-kafka 3.1 API; newer versions rename it to setKafkaAwareTransactionManager(...).
        factory.getContainerProperties().setTransactionManager(new KafkaTransactionManager<>(txProducerFactory));
        // With transactions, failures go to the AfterRollbackProcessor (not the CommonErrorHandler):
        // transaction is aborted, partitions re-sought, record retried (here 3 times, 200 ms apart).
        factory.setAfterRollbackProcessor(new DefaultAfterRollbackProcessor<>(new FixedBackOff(200L, 3L)));
        return factory;
    }

    /** The same pipeline WITHOUT transactions: retries re-run the send → duplicate output. */
    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, String> atLeastOnceFactory(
            ConsumerFactory<String, String> stringConsumerFactory) {
        var factory = new ConcurrentKafkaListenerContainerFactory<String, String>();
        factory.setConsumerFactory(stringConsumerFactory);
        factory.setCommonErrorHandler(new DefaultErrorHandler(new FixedBackOff(200L, 3L)));
        return factory;
    }
}

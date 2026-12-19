package com.example.kafkalab.errors;

import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.config.TopicConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.ExponentialBackOffWithMaxRetries;
import org.springframework.util.backoff.FixedBackOff;

import com.example.kafkalab.config.KafkaLabProperties;
import com.example.kafkalab.errors.ProcessingExceptions.FatalProcessingException;

/**
 * Phase 5 wiring.
 *
 * <p><b>Blocking retries</b> ({@link DefaultErrorHandler}): on an exception the container seeks the
 * partition back to the failed record and re-polls it after the back-off. The partition does nothing
 * else meanwhile → ORDER IS KEPT, but one bad record delays everything behind it.
 * When retries are exhausted (or the exception is not retryable) the recoverer runs, here a
 * {@link DeadLetterPublishingRecoverer} → the record goes to {@code <topic>.DLT} and the offset moves on.
 */
@Configuration
public class ErrorsConfig {

    private static final Logger log = LoggerFactory.getLogger(ErrorsConfig.class);
    public static final String DLT_SUFFIX = ".DLT";

    @Bean
    public NewTopic errorsBlockingTopic(KafkaLabProperties props) {
        return topic(props.topics().errorsBlocking().name(), props.topics().errorsBlocking());
    }

    /** Same partition count as the source: the recoverer writes to the SAME partition number by default. */
    @Bean
    public NewTopic errorsBlockingDltTopic(KafkaLabProperties props) {
        return topic(props.topics().errorsBlocking().name() + DLT_SUFFIX, props.topics().errorsBlocking());
    }

    @Bean
    public NewTopic errorsNonblockingTopic(KafkaLabProperties props) {
        return topic(props.topics().errorsNonblocking().name(), props.topics().errorsNonblocking());
    }

    @Bean
    public NewTopic errorsWalletTopic(KafkaLabProperties props) {
        return topic(props.topics().errorsWallet().name(), props.topics().errorsWallet());
    }

    private static NewTopic topic(String name, KafkaLabProperties.TopicSpec spec) {
        return TopicBuilder.name(name).partitions(spec.partitions()).replicas(spec.replicas())
                .config(TopicConfig.RETENTION_MS_CONFIG, String.valueOf(spec.retentionMs())).build();
    }

    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, String> blockingRetryFactory(
            ConsumerFactory<String, String> stringConsumerFactory, KafkaTemplate<String, String> stringKafkaTemplate) {

        // Where failed records go. Explicit resolver = explicit naming (same partition as the original).
        var recoverer = new DeadLetterPublishingRecoverer(stringKafkaTemplate,
                (record, ex) -> new TopicPartition(record.topic() + DLT_SUFFIX, record.partition()));

        // 1 delivery + 3 retries, waiting 200 ms, 400 ms, 800 ms (capped at 2 s).
        // Keep the TOTAL well below max.poll.interval.ms (5 min): the consumer thread sleeps through it.
        var backOff = new ExponentialBackOffWithMaxRetries(3);
        backOff.setInitialInterval(200);
        backOff.setMultiplier(2.0);
        backOff.setMaxInterval(2_000);

        var errorHandler = new DefaultErrorHandler(recoverer, backOff);
        // Not worth retrying → straight to the DLT. (DeserializationException, MessageConversionException,
        // ClassCastException, NoSuchMethodException, ... are already in the default not-retryable list.)
        errorHandler.addNotRetryableExceptions(FatalProcessingException.class);
        // Each retry is signalled by "Seek to current after exception", logged at ERROR by default —
        // normal behaviour, not a failure. INFO keeps real errors visible.
        errorHandler.setLogLevel(KafkaException.Level.INFO);
        errorHandler.setRetryListeners((record, ex, deliveryAttempt) ->
                log.debug("retry listener: {}-{}@{} delivery {} failed: {}", record.topic(), record.partition(),
                        record.offset(), deliveryAttempt, ex.getMessage()));

        var factory = new ConcurrentKafkaListenerContainerFactory<String, String>();
        factory.setConsumerFactory(stringConsumerFactory);
        factory.setCommonErrorHandler(errorHandler);
        return factory;
    }

    /** Wallet: a few quick retries, no DLT. Redeliveries must be harmless → idempotent consumer. */
    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, String> walletFactory(
            ConsumerFactory<String, String> stringConsumerFactory) {
        var factory = new ConcurrentKafkaListenerContainerFactory<String, String>();
        factory.setConsumerFactory(stringConsumerFactory);
        var errorHandler = new DefaultErrorHandler(new FixedBackOff(200L, 3L));
        errorHandler.setLogLevel(KafkaException.Level.INFO);
        factory.setCommonErrorHandler(errorHandler);
        return factory;
    }
}

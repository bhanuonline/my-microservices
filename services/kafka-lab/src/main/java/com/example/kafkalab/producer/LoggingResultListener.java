package com.example.kafkalab.producer;

import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.support.ProducerListener;

/**
 * Spring's {@link ProducerListener}: one central place to see every send result of a template,
 * whatever the caller did with the returned future. (The default template already has a
 * {@code LoggingProducerListener} that logs errors only.)
 *
 * <p>Interceptor vs ProducerListener: the interceptor is a Kafka-client feature (works for any
 * client, can modify the record); the listener is Spring-only and just observes results.
 */
class LoggingResultListener implements ProducerListener<String, String> {

    private static final Logger log = LoggerFactory.getLogger(LoggingResultListener.class);

    @Override
    public void onSuccess(ProducerRecord<String, String> record, RecordMetadata md) {
        log.debug("[listener] ok key={} → {}-{}@{}", record.key(), md.topic(), md.partition(), md.offset());
    }

    @Override
    public void onError(ProducerRecord<String, String> record, RecordMetadata md, Exception e) {
        log.warn("[listener] FAILED key={} topic={}: {}", record.key(), record.topic(), e.toString());
    }
}

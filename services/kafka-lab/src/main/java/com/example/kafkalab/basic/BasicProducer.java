package com.example.kafkalab.basic;

import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.apache.kafka.clients.producer.RecordMetadata;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Service;

import com.example.kafkalab.config.KafkaLabProperties;

/**
 * Simplest possible producer: send a String and wait for the broker's ack.
 *
 * <p>Waiting ({@code .get()}) makes the send synchronous so the REST caller sees the
 * partition and offset. That's fine for a demo; Phase 2 shows async sends with callbacks.
 */
@Service
public class BasicProducer {

    private static final Logger log = LoggerFactory.getLogger(BasicProducer.class);
    private static final Duration SEND_TIMEOUT = Duration.ofSeconds(10);

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final String topic;

    public BasicProducer(KafkaTemplate<String, String> kafkaTemplate, KafkaLabProperties props) {
        this.kafkaTemplate = kafkaTemplate;
        this.topic = props.topics().basic().name();
    }

    /**
     * @param key may be null. Same key → same partition → order kept for that key.
     *            Null key → the producer spreads records across partitions.
     */
    public SendReceipt send(String key, String message) {
        try {
            SendResult<String, String> result = kafkaTemplate.send(topic, key, message)
                    .get(SEND_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
            RecordMetadata md = result.getRecordMetadata();
            log.debug("Sent key={} → {}-{}@{}", key, md.topic(), md.partition(), md.offset());
            return new SendReceipt(md.topic(), md.partition(), md.offset(), key, md.timestamp());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new KafkaSendException("Interrupted while sending to " + topic, e);
        } catch (ExecutionException e) {
            throw new KafkaSendException("Broker rejected the record: " + e.getCause().getMessage(), e.getCause());
        } catch (TimeoutException e) {
            throw new KafkaSendException("No ack from Kafka within " + SEND_TIMEOUT.toSeconds()
                    + "s — is the broker running on the bootstrap address?", e);
        }
    }

    /** Where the record landed. (topic, partition, offset) uniquely identifies a record. */
    public record SendReceipt(String topic, int partition, long offset, String key, long timestamp) {
    }

    public static class KafkaSendException extends RuntimeException {
        public KafkaSendException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}

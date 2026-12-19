package com.example.kafkalab.producer;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.apache.kafka.clients.producer.ProducerInterceptor;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;

/**
 * Native Kafka producer interceptor ({@code interceptor.classes}).
 *
 * <ul>
 *   <li>{@link #onSend} runs on the CALLER's thread, before serialization and partitioning.
 *       It may change the record (here: adds two headers).</li>
 *   <li>{@link #onAcknowledgement} runs on the producer's I/O thread when the broker acks
 *       or the send fails. Keep it fast — slow code here delays every other callback.</li>
 * </ul>
 *
 * <p>Typical uses: audit headers, tracing context, metrics. Exceptions thrown here are
 * logged and swallowed by Kafka; they never fail the send.
 */
public class AuditProducerInterceptor implements ProducerInterceptor<String, String> {

    /** Config key used to pass the Spring-managed {@link InterceptorStats} into this Kafka-created object. */
    public static final String STATS_CONFIG = "kafka-lab.interceptor.stats";

    private InterceptorStats stats;
    private String clientId;

    @Override
    public void configure(Map<String, ?> configs) {
        // Kafka passes the whole producer config map, including non-Kafka keys we put there.
        this.stats = (InterceptorStats) configs.get(STATS_CONFIG);
        // e.g. "kafka-lab-orders-producer-1": Spring's DefaultKafkaProducerFactory appends -<n>
        // to the configured client.id for each physical producer it creates.
        this.clientId = String.valueOf(configs.get("client.id"));
    }

    @Override
    public ProducerRecord<String, String> onSend(ProducerRecord<String, String> record) {
        record.headers()
                .add(LabHeaders.SENT_AT, String.valueOf(System.currentTimeMillis()).getBytes(StandardCharsets.UTF_8))
                .add(LabHeaders.PRODUCER, clientId.getBytes(StandardCharsets.UTF_8));
        if (stats != null) {
            stats.onSend();
        }
        return record;
    }

    @Override
    public void onAcknowledgement(RecordMetadata metadata, Exception exception) {
        if (stats == null) {
            return;
        }
        if (exception == null) {
            stats.onAck(metadata.partition());
        } else {
            stats.onFailure();
        }
    }

    @Override
    public void close() {
    }
}

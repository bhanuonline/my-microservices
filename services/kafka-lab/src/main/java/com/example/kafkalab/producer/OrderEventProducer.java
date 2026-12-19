package com.example.kafkalab.producer;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Service;

import com.example.kafkalab.basic.BasicProducer.KafkaSendException;
import com.example.kafkalab.config.KafkaLabProperties;

/**
 * The three ways to send, plus headers and partition inspection.
 *
 * <pre>
 * sync            send().get()           caller waits for the ack     → simplest, slowest (1 round trip per record)
 * async           send().whenComplete()  caller gets a future         → fast, result handled in a callback
 * fire-and-forget send(), ignore result  caller never learns failures → fastest, can silently lose data
 * </pre>
 *
 * <p>Important: even an "async" {@code send()} can BLOCK the caller up to {@code max.block.ms}
 * (waiting for topic metadata or for space in {@code buffer.memory}).
 */
@Service
public class OrderEventProducer {

    private static final Logger log = LoggerFactory.getLogger(OrderEventProducer.class);
    private static final long SYNC_TIMEOUT_MS = 10_000;

    private final KafkaTemplate<String, String> template;
    private final String topic;

    public OrderEventProducer(@Qualifier("labKafkaTemplate") KafkaTemplate<String, String> template,
                              KafkaLabProperties props) {
        this.template = template;
        this.topic = props.topics().producerOrders().name();
    }

    // ── sync ────────────────────────────────────────────────────────────
    public Receipt sendSync(OrderEvent event) {
        ProducerRecord<String, String> record = toRecord(event);
        try {
            return Receipt.of(template.send(record).get(SYNC_TIMEOUT_MS, TimeUnit.MILLISECONDS), event.correlationId());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new KafkaSendException("Interrupted while sending", e);
        } catch (ExecutionException e) {
            throw new KafkaSendException("Send failed: " + e.getCause().getMessage(), e.getCause());
        } catch (TimeoutException e) {
            throw new KafkaSendException("No ack within " + SYNC_TIMEOUT_MS + " ms", e);
        }
    }

    // ── async ───────────────────────────────────────────────────────────
    /** Returns at once; the future completes on the producer's I/O thread when the broker acks. */
    public CompletableFuture<Receipt> sendAsync(OrderEvent event) {
        return template.send(toRecord(event))
                .handle((result, ex) -> {
                    if (ex != null) {
                        throw new KafkaSendException("Async send failed: " + ex.getMessage(), ex);
                    }
                    return Receipt.of(result, event.correlationId());
                });
    }

    // ── fire-and-forget ─────────────────────────────────────────────────
    /** Caller gets nothing back. We still log the outcome — never truly ignore failures in real code. */
    public void fireAndForget(OrderEvent event) {
        template.send(toRecord(event)).whenComplete((result, ex) -> {
            if (ex != null) {
                log.error("fire-and-forget LOST correlationId={}: {}", event.correlationId(), ex.getMessage());
            }
        });
    }

    // ── partitioning ────────────────────────────────────────────────────
    /** Sends one record per key (null = no key) and reports where each landed. */
    public List<KeyPlacement> placement(List<String> keys) {
        List<CompletableFuture<KeyPlacement>> futures = new ArrayList<>();
        for (String key : keys) {
            OrderEvent e = OrderEvent.of(key, "placement-check", "PlacementCheck");
            futures.add(sendAsync(e).thenApply(r -> new KeyPlacement(key, r.partition())));
        }
        return futures.stream().map(CompletableFuture::join).toList();
    }

    // ── sync vs async timing ────────────────────────────────────────────
    public Timing compareSyncAndAsync(int count) {
        long t0 = System.nanoTime();
        for (int i = 0; i < count; i++) {
            sendSync(OrderEvent.of("timing-" + i, "sync-" + i, "Timing"));
        }
        long syncMs = (System.nanoTime() - t0) / 1_000_000;

        long t1 = System.nanoTime();
        List<CompletableFuture<Receipt>> futures = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            futures.add(sendAsync(OrderEvent.of("timing-" + i, "async-" + i, "Timing")));
        }
        CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).join();
        long asyncMs = (System.nanoTime() - t1) / 1_000_000;

        return new Timing(count, syncMs, asyncMs);
    }

    private ProducerRecord<String, String> toRecord(OrderEvent event) {
        // partition = null → let the partitioner (VipPartitioner) decide.
        ProducerRecord<String, String> record = new ProducerRecord<>(topic, null, event.key(), event.message());
        record.headers()
                .add(LabHeaders.CORRELATION_ID, event.correlationId().getBytes(StandardCharsets.UTF_8))
                .add(LabHeaders.EVENT_TYPE, event.eventType().getBytes(StandardCharsets.UTF_8));
        return record;
    }

    // ── types ───────────────────────────────────────────────────────────
    public record OrderEvent(String key, String message, String correlationId, String eventType) {
        public OrderEvent {
            correlationId = (correlationId == null || correlationId.isBlank()) ? UUID.randomUUID().toString() : correlationId;
            eventType = (eventType == null || eventType.isBlank()) ? "OrderCreated" : eventType;
        }

        static OrderEvent of(String key, String message, String eventType) {
            return new OrderEvent(key, message, null, eventType);
        }
    }

    public record Receipt(String topic, int partition, long offset, String key, String correlationId, long timestamp) {
        static Receipt of(SendResult<String, String> result, String correlationId) {
            RecordMetadata md = result.getRecordMetadata();
            return new Receipt(md.topic(), md.partition(), md.offset(), result.getProducerRecord().key(),
                    correlationId, md.timestamp());
        }
    }

    public record KeyPlacement(String key, int partition) {
    }

    /** {@code speedup} = how many times faster async was. */
    public record Timing(int count, long syncMs, long asyncMs, double speedup) {
        Timing(int count, long syncMs, long asyncMs) {
            this(count, syncMs, asyncMs, asyncMs == 0 ? syncMs : Math.round(syncMs * 10.0 / asyncMs) / 10.0);
        }
    }
}

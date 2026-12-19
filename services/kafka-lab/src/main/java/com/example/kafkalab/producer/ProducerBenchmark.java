package com.example.kafkalab.producer;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.Metric;
import org.apache.kafka.common.MetricName;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.example.kafkalab.config.KafkaLabProperties;

/**
 * Throughput lab: build a short-lived raw {@link KafkaProducer} with the settings from the
 * request, send N records, and report time plus the producer's own metrics.
 *
 * <p>Uses the plain Kafka client (no KafkaTemplate) on purpose — this is what Spring wraps.
 */
@Service
public class ProducerBenchmark {

    /** Producer metrics worth looking at (group "producer-metrics"). */
    private static final List<String> METRICS = List.of(
            "batch-size-avg",          // bytes per batch → grows with linger.ms / batch.size
            "records-per-request-avg", // records per request to the broker
            "compression-rate-avg",    // compressed/uncompressed size; 1.0 = no compression
            "record-queue-time-avg",   // ms a record waited in the buffer (≈ linger cost)
            "request-latency-avg",     // ms per broker round trip (higher with acks=all)
            "record-retry-total",
            "record-error-total");

    private static final long MAX_TOTAL_BYTES = 200L * 1024 * 1024;
    private static final AtomicInteger RUN = new AtomicInteger();

    private final String bootstrapServers;
    private final String topic;
    private final Map<String, Object> security;

    public ProducerBenchmark(@Value("${spring.kafka.bootstrap-servers}") String bootstrapServers,
                             KafkaLabProperties props,
                             com.example.kafkalab.security.KafkaSecurityProperties security) {
        this.bootstrapServers = bootstrapServers;
        this.topic = props.topics().producerBench().name();
        this.security = security.clientConfigs();   // Phase 10: raw client → add security explicitly
    }

    public Result run(Request req) {
        int count = req.count() == null ? 20_000 : req.count();
        int payloadBytes = req.payloadBytes() == null ? 200 : req.payloadBytes();
        if (count < 1 || payloadBytes < 1 || (long) count * payloadBytes > MAX_TOTAL_BYTES) {
            throw new IllegalArgumentException("count and payloadBytes must be >= 1 and count*payloadBytes <= 200 MB");
        }

        Map<String, Object> cfg = configFor(req);
        String payload = payload(payloadBytes, Boolean.TRUE.equals(req.randomPayload()));
        AtomicLong errors = new AtomicLong();
        AtomicReference<String> firstError = new AtomicReference<>();

        // ConfigException (e.g. idempotence=true with acks=1) is thrown right here → HTTP 400.
        try (KafkaProducer<String, String> producer = new KafkaProducer<>(cfg)) {
            long start = System.nanoTime();
            for (int i = 0; i < count; i++) {
                String key = Boolean.FALSE.equals(req.keyed()) ? null : "key-" + (i % 100);
                producer.send(new ProducerRecord<>(topic, key, payload), (md, ex) -> {
                    if (ex != null) {
                        errors.incrementAndGet();
                        firstError.compareAndSet(null, ex.toString());
                    }
                });
            }
            producer.flush(); // block until every buffered record is acked (or failed)
            long elapsedMs = Math.max(1, (System.nanoTime() - start) / 1_000_000);

            Map<String, Object> effective = new LinkedHashMap<>();
            for (String k : List.of(ProducerConfig.ACKS_CONFIG, ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG,
                    ProducerConfig.LINGER_MS_CONFIG, ProducerConfig.BATCH_SIZE_CONFIG,
                    ProducerConfig.COMPRESSION_TYPE_CONFIG, ProducerConfig.MAX_IN_FLIGHT_REQUESTS_PER_CONNECTION)) {
                effective.put(k, cfg.getOrDefault(k, "(client default)"));
            }

            double recordsPerSec = count * 1000.0 / elapsedMs;
            double mbPerSec = (double) count * payloadBytes / (1024 * 1024) * 1000.0 / elapsedMs;
            return new Result(count, payloadBytes, elapsedMs, round(recordsPerSec), round(mbPerSec),
                    errors.get(), firstError.get(), effective, metrics(producer.metrics()));
        }
    }

    private Map<String, Object> configFor(Request req) {
        Map<String, Object> cfg = ProducerLabConfig.baseProducerConfigs(bootstrapServers);
        cfg.putAll(security);
        cfg.put(ProducerConfig.CLIENT_ID_CONFIG, "kafka-lab-bench-" + RUN.incrementAndGet());
        if (req.acks() != null) cfg.put(ProducerConfig.ACKS_CONFIG, req.acks());
        if (req.lingerMs() != null) cfg.put(ProducerConfig.LINGER_MS_CONFIG, req.lingerMs());
        if (req.batchSize() != null) cfg.put(ProducerConfig.BATCH_SIZE_CONFIG, req.batchSize());
        if (req.compression() != null) cfg.put(ProducerConfig.COMPRESSION_TYPE_CONFIG, req.compression());
        // Not given → remove our explicit value so the CLIENT default logic applies:
        // idempotence is on by default, but silently turned off if acks != all.
        // Given explicitly as true with acks=1/0 → ConfigException (good demo).
        if (req.idempotence() != null) {
            cfg.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, req.idempotence());
        } else {
            cfg.remove(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG);
        }
        if (req.maxInFlight() != null) {
            cfg.put(ProducerConfig.MAX_IN_FLIGHT_REQUESTS_PER_CONNECTION, req.maxInFlight());
        } else {
            cfg.remove(ProducerConfig.MAX_IN_FLIGHT_REQUESTS_PER_CONNECTION);
        }
        return cfg;
    }

    /** Repetitive JSON-ish text compresses well; random bytes don't (try randomPayload=true). */
    private static String payload(int size, boolean random) {
        StringBuilder sb = new StringBuilder(size);
        if (random) {
            ThreadLocalRandom r = ThreadLocalRandom.current();
            while (sb.length() < size) sb.append((char) ('!' + r.nextInt(90)));
        } else {
            String unit = "{\"orderId\":\"ORD-1001\",\"status\":\"CREATED\",\"amount\":99.50},";
            while (sb.length() < size) sb.append(unit);
        }
        sb.setLength(size);
        return sb.toString();
    }

    private static Map<String, Object> metrics(Map<MetricName, ? extends Metric> all) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (String name : METRICS) {
            all.entrySet().stream()
                    .filter(e -> e.getKey().group().equals("producer-metrics") && e.getKey().name().equals(name))
                    .findFirst()
                    .ifPresent(e -> out.put(name, e.getValue().metricValue() instanceof Double d ? round(d) : e.getValue().metricValue()));
        }
        return out;
    }

    private static double round(double v) {
        return Double.isFinite(v) ? Math.round(v * 100) / 100.0 : -1;
    }

    /** Every field is optional. {@code keyed} defaults to true (100 distinct keys). */
    @io.swagger.v3.oas.annotations.media.Schema(name = "BenchmarkRequest")   // unique OpenAPI name (simple names clash across packages)
    public record Request(String acks, Boolean idempotence, Integer lingerMs, Integer batchSize, String compression,
                          Integer maxInFlight, Integer count, Integer payloadBytes, Boolean randomPayload, Boolean keyed) {
    }

    @io.swagger.v3.oas.annotations.media.Schema(name = "BenchmarkResult")   // unique OpenAPI name (simple names clash across packages)
    public record Result(int count, int payloadBytes, long elapsedMs, double recordsPerSec, double mbPerSec,
                         long errors, String firstError, Map<String, Object> config, Map<String, Object> metrics) {
    }
}

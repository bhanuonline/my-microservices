package com.example.kafkalab.ops;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;

/**
 * Distributed tracing through Kafka.
 *
 * <pre>
 * [observation "lab.ops.trace-demo"]  traceId T, span A
 *    └─ KafkaTemplate.send (observation on) → span B "lab.ops.traced send"  → header traceparent: 00-T-B-01
 *          ⋯ broker ⋯
 *       listener container (observation on) extracts traceparent → span C "lab.ops.traced receive", parent B
 *          └─ listener code: tracer.currentSpan() = C, MDC traceId = T  → log lines carry T
 * </pre>
 *
 * Without observation enabled, the trace would END at the producer and the consumer would start a new one.
 * Spans are exported to Zipkin (management.zipkin.tracing.endpoint) when it is running.
 */
@Component
public class TracingDemo {

    private static final Logger log = LoggerFactory.getLogger(TracingDemo.class);

    private final KafkaTemplate<String, String> template;
    private final Tracer tracer;
    private final ObservationRegistry observations;
    private final Map<String, CompletableFuture<ConsumerSide>> pending = new ConcurrentHashMap<>();

    public TracingDemo(KafkaTemplate<String, String> template, Tracer tracer, ObservationRegistry observations) {
        this.template = template;
        this.tracer = tracer;
        this.observations = observations;
    }

    public Result trace(String message) throws Exception {
        String id = UUID.randomUUID().toString();
        CompletableFuture<ConsumerSide> received = new CompletableFuture<>();
        pending.put(id, received);
        Observation observation = Observation.start("lab.ops.trace-demo", observations);
        String producerTraceId;
        try (Observation.Scope scope = observation.openScope()) {
            producerTraceId = traceId(tracer.currentSpan());
            log.info("sending traced message {}", id);       // log line carries [kafka-lab,<traceId>,<spanId>]
            template.send(OpsConfig.TRACE_TOPIC, id, message).get(10, TimeUnit.SECONDS);
        } finally {
            observation.stop();
        }
        try {
            ConsumerSide c = received.get(15, TimeUnit.SECONDS);
            return new Result(producerTraceId, c.traceId(), c.mdcTraceId(), c.traceparentHeader(),
                    producerTraceId != null && producerTraceId.equals(c.traceId()));
        } finally {
            pending.remove(id);
        }
    }

    @KafkaListener(id = "ops-trace", groupId = "lab-ops-trace", topics = OpsConfig.TRACE_TOPIC)
    public void onTraced(ConsumerRecord<String, String> record) {
        Header h = record.headers().lastHeader("traceparent");
        String traceparent = h == null ? null : new String(h.value(), StandardCharsets.UTF_8);
        log.info("received traced message {}", record.key());
        CompletableFuture<ConsumerSide> f = pending.get(record.key());
        if (f != null) {
            f.complete(new ConsumerSide(traceId(tracer.currentSpan()), MDC.get("traceId"), traceparent));
        }
    }

    private static String traceId(Span span) {
        return span == null ? null : span.context().traceId();
    }

    record ConsumerSide(String traceId, String mdcTraceId, String traceparentHeader) {
    }

    /** {@code traceparent} = version-traceId-parentSpanId-flags (W3C Trace Context). */
    @io.swagger.v3.oas.annotations.media.Schema(name = "TraceResult")   // unique OpenAPI name (simple names clash across packages)
    public record Result(String producerTraceId, String consumerTraceId, String consumerMdcTraceId,
                         String traceparentHeader, boolean sameTrace) {
    }
}

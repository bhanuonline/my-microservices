package com.example.kafkalab.producer;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Phase 2 endpoints — producer deep dive.
 *
 * <pre>
 * POST   /kafka/producer/send/sync             {"key":"vip-7","message":"hi","eventType":"OrderCreated"}
 * POST   /kafka/producer/send/async            same body; servlet thread is released while waiting
 * POST   /kafka/producer/send/fire-and-forget  same body; 202 immediately
 * POST   /kafka/producer/partitioning          {"keys":["vip-1","order-1","order-1",null]}
 * POST   /kafka/producer/compare-sync-async?count=200
 * POST   /kafka/producer/benchmark             {"acks":"1","lingerMs":20,"compression":"zstd","count":50000}
 * GET    /kafka/producer/interceptor/stats     DELETE to reset
 * GET    /kafka/producer/received              DELETE to clear
 * </pre>
 */
@RestController
@RequestMapping("/kafka/producer")
public class ProducerLabController {

    private final OrderEventProducer producer;
    private final ProducerBenchmark benchmark;
    private final InterceptorStats stats;
    private final ProducerLabConsumer consumer;

    public ProducerLabController(OrderEventProducer producer, ProducerBenchmark benchmark,
                                 InterceptorStats stats, ProducerLabConsumer consumer) {
        this.producer = producer;
        this.benchmark = benchmark;
        this.stats = stats;
        this.consumer = consumer;
    }

    @PostMapping("/send/sync")
    public OrderEventProducer.Receipt sendSync(@Valid @RequestBody SendRequest req) {
        return producer.sendSync(req.toEvent());
    }

    /** Spring MVC completes the HTTP response when the future completes (async servlet). */
    @PostMapping("/send/async")
    public CompletableFuture<OrderEventProducer.Receipt> sendAsync(@Valid @RequestBody SendRequest req) {
        return producer.sendAsync(req.toEvent());
    }

    @PostMapping("/send/fire-and-forget")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Map<String, String> fireAndForget(@Valid @RequestBody SendRequest req) {
        OrderEventProducer.OrderEvent event = req.toEvent();
        producer.fireAndForget(event);
        return Map.of("status", "accepted", "correlationId", event.correlationId());
    }

    @PostMapping("/partitioning")
    public List<OrderEventProducer.KeyPlacement> partitioning(@RequestBody PartitioningRequest req) {
        if (req.keys() == null || req.keys().isEmpty() || req.keys().size() > 500) {
            throw new IllegalArgumentException("keys: 1..500 entries (null entries = no key)");
        }
        return producer.placement(req.keys());
    }

    @PostMapping("/compare-sync-async")
    public OrderEventProducer.Timing compare(@RequestParam(defaultValue = "200") int count) {
        if (count < 1 || count > 5_000) {
            throw new IllegalArgumentException("count: 1..5000");
        }
        return producer.compareSyncAndAsync(count);
    }

    @PostMapping("/benchmark")
    public ProducerBenchmark.Result benchmark(@RequestBody(required = false) ProducerBenchmark.Request req) {
        return benchmark.run(req == null
                ? new ProducerBenchmark.Request(null, null, null, null, null, null, null, null, null, null)
                : req);
    }

    @GetMapping("/interceptor/stats")
    public InterceptorStats.Snapshot interceptorStats() {
        return stats.snapshot();
    }

    @DeleteMapping("/interceptor/stats")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void resetInterceptorStats() {
        stats.reset();
    }

    @GetMapping("/received")
    public List<ProducerLabConsumer.ReceivedEvent> received() {
        return consumer.recent();
    }

    @DeleteMapping("/received")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void clearReceived() {
        consumer.clear();
    }

    @io.swagger.v3.oas.annotations.media.Schema(name = "ProducerSendRequest")   // unique OpenAPI name (simple names clash across packages)
    public record SendRequest(String key, @NotBlank String message, String correlationId, String eventType) {
        OrderEventProducer.OrderEvent toEvent() {
            return new OrderEventProducer.OrderEvent(key, message, correlationId, eventType);
        }
    }

    public record PartitioningRequest(List<String> keys) {
    }
}

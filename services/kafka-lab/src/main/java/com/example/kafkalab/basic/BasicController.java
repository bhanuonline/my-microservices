package com.example.kafkalab.basic;

import java.util.List;
import java.util.stream.IntStream;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Phase 1 endpoints.
 *
 * <pre>
 * POST   /kafka/basic/send      {"key":"user-1","message":"hello"}   → where it landed
 * POST   /kafka/basic/send-many {"key":null,"count":9}               → see partition spread
 * GET    /kafka/basic/received                                       → what the listener got
 * DELETE /kafka/basic/received                                       → clear that list
 *
 * Send failures → 503 via web/GlobalErrorHandler.
 * </pre>
 */
@RestController
@RequestMapping("/kafka/basic")
public class BasicController {

    private final BasicProducer producer;
    private final BasicConsumer consumer;

    public BasicController(BasicProducer producer, BasicConsumer consumer) {
        this.producer = producer;
        this.consumer = consumer;
    }

    @PostMapping("/send")
    public BasicProducer.SendReceipt send(@Valid @RequestBody SendRequest request) {
        return producer.send(request.key(), request.message());
    }

    /** Send {@code count} numbered messages with the same key (or none) to compare partition placement. */
    @PostMapping("/send-many")
    public List<BasicProducer.SendReceipt> sendMany(@RequestBody SendManyRequest request) {
        int count = Math.max(1, Math.min(request.count() == null ? 5 : request.count(), 100));
        return IntStream.rangeClosed(1, count)
                .mapToObj(i -> producer.send(request.key(), "msg-" + i))
                .toList();
    }

    @GetMapping("/received")
    public List<BasicConsumer.ReceivedMessage> received() {
        return consumer.recent();
    }

    @DeleteMapping("/received")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void clearReceived() {
        consumer.clear();
    }

    @io.swagger.v3.oas.annotations.media.Schema(name = "BasicSendRequest")   // unique OpenAPI name (simple names clash across packages)
    public record SendRequest(String key, @NotBlank String message) {
    }

    /** {@code key} null = no key (spread across partitions). {@code count} 1..100, default 5. */
    public record SendManyRequest(String key, Integer count) {
    }
}

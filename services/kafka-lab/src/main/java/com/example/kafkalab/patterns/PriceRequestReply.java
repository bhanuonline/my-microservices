package com.example.kafkalab.patterns;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.http.HttpStatus;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.requestreply.KafkaReplyTimeoutException;
import org.springframework.kafka.requestreply.ReplyingKafkaTemplate;
import org.springframework.kafka.requestreply.RequestReplyFuture;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.SendTo;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/**
 * Request-reply over Kafka (synchronous call semantics on an async transport).
 *
 * <pre>
 * client  sendAndReceive(record)  → adds headers kafka_replyTopic + kafka_correlationId → lab.patterns.price-requests
 * server  @KafkaListener + @SendTo → return value is sent to the reply topic, correlation id copied
 * client  reply container (lab.patterns.price-replies) matches the correlation id → completes the future
 * </pre>
 *
 * Use sparingly: it couples caller and callee in time like HTTP, but adds broker hops. Good when both
 * sides already speak Kafka, or the server side must scale by partitions.
 */
@Component
public class PriceRequestReply {

    private final ReplyingKafkaTemplate<String, String, String> template;
    private final AtomicBoolean replyContainerReady = new AtomicBoolean();

    public PriceRequestReply(ReplyingKafkaTemplate<String, String, String> priceReplyingTemplate) {
        this.template = priceReplyingTemplate;
    }

    // ── server ──────────────────────────────────────────────────────────
    /** "sku|qty" → "sku|qty|unitPrice|total". A sku starting with "slow" answers after 4 s (> 3 s timeout). */
    @KafkaListener(id = "price-server", groupId = "lab-price-server", topics = PatternsConfig.Topics.PRICE_REQUESTS,
            containerFactory = "replyingServerFactory")
    @SendTo // no topic given → use the request's kafka_replyTopic header
    public String price(String request) throws InterruptedException {
        String[] p = request.split("\\|");
        String sku = p[0];
        int qty = Integer.parseInt(p[1]);
        if (sku.startsWith("slow")) {
            Thread.sleep(4_000);
        }
        BigDecimal unit = BigDecimal.valueOf(Math.abs(sku.hashCode() % 9_000) + 100, 2); // deterministic fake price
        return sku + "|" + qty + "|" + unit + "|" + unit.multiply(BigDecimal.valueOf(qty));
    }

    // ── client ──────────────────────────────────────────────────────────
    public Quote quote(String sku, int qty) {
        if (replyContainerReady.compareAndSet(false, true)) {
            // A reply sent before the reply container owns its partitions would be missed.
            try {
                template.waitForAssignment(Duration.ofSeconds(15));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "interrupted");
            }
        }
        long start = System.nanoTime();
        RequestReplyFuture<String, String, String> future =
                template.sendAndReceive(new ProducerRecord<>(PatternsConfig.Topics.PRICE_REQUESTS, sku, sku + "|" + qty));
        try {
            ConsumerRecord<String, String> reply = future.get(5, TimeUnit.SECONDS);
            String[] p = reply.value().split("\\|");
            byte[] corr = reply.headers().lastHeader(KafkaHeaders.CORRELATION_ID).value();
            return new Quote(p[0], Integer.parseInt(p[1]), new BigDecimal(p[2]), new BigDecimal(p[3]),
                    java.util.HexFormat.of().formatHex(corr), (System.nanoTime() - start) / 1_000_000);
        } catch (ExecutionException e) {
            if (e.getCause() instanceof KafkaReplyTimeoutException) {
                throw new ResponseStatusException(HttpStatus.GATEWAY_TIMEOUT, "No reply within 3 s for " + sku);
            }
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, e.getCause().getMessage());
        } catch (TimeoutException e) {
            throw new ResponseStatusException(HttpStatus.GATEWAY_TIMEOUT, "No reply for " + sku);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "interrupted");
        }
    }

    public record Quote(String sku, int qty, BigDecimal unitPrice, BigDecimal total, String correlationId, long latencyMs) {
    }
}

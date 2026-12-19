package com.example.kafkalab.tx;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import org.springframework.http.HttpStatus;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.example.kafkalab.config.KafkaLabProperties;

/**
 * Phase 6 endpoints — delivery guarantees & transactions.
 *
 * <pre>
 * POST /kafka/tx/produce?mode=plain|commit|abort|slow-commit&count=3&delayMs=3000
 * GET  /kafka/tx/seen?run=...             what read_committed vs read_uncommitted observers saw
 * POST /kafka/tx/orders                   {"orders":["ORD-1","ORD-2-fail"]}  → both invoice pipelines
 * GET  /kafka/tx/invoices?order=ORD-2-fail
 * POST /kafka/tx/semantics/{mode}         at-most-once | at-least-once | at-least-once-idempotent
 * DELETE /kafka/tx/log
 * </pre>
 */
@RestController
@RequestMapping("/kafka/tx")
public class TxController {

    private final TxProducerService producer;
    private final TxLog txLog;
    private final DeliverySemanticsDemo semantics;
    private final KafkaTemplate<String, String> plainTemplate;
    private final String ordersTopic;

    public TxController(TxProducerService producer, TxLog txLog, DeliverySemanticsDemo semantics,
                        KafkaTemplate<String, String> plainTemplate, KafkaLabProperties props) {
        this.producer = producer;
        this.txLog = txLog;
        this.semantics = semantics;
        this.plainTemplate = plainTemplate;
        this.ordersTopic = props.topics().txOrders().name();
    }

    @PostMapping("/produce")
    public TxProducerService.Result produce(@RequestParam String mode,
                                            @RequestParam(defaultValue = "3") int count,
                                            @RequestParam(defaultValue = "3000") long delayMs) {
        if (count < 1 || count > 100) {
            throw new IllegalArgumentException("count: 1..100");
        }
        return producer.produce(mode, count, delayMs);
    }

    @GetMapping("/seen")
    public Map<String, Object> seen(@RequestParam(required = false) String run) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (String obs : List.of(IsolationObservers.EVENTS_COMMITTED, IsolationObservers.EVENTS_UNCOMMITTED)) {
            List<TxLog.Seen> seen = txLog.seen(obs).stream()
                    .filter(s -> run == null || s.value().startsWith(run)).toList();
            out.put(obs, Map.of("count", seen.size(), "records", seen.size() > 50 ? seen.subList(seen.size() - 50, seen.size()) : seen));
        }
        return out;
    }

    /** Orders go in with a plain (committed) send, so both pipelines read them. */
    @PostMapping("/orders")
    public Map<String, Object> orders(@RequestBody(required = false) OrdersRequest req) {
        List<String> orders = req == null || req.orders() == null || req.orders().isEmpty()
                ? List.of("ORD-" + shortId(), "ORD-" + shortId() + "-fail") : req.orders();
        List<CompletableFuture<?>> fs = new ArrayList<>();
        for (String o : orders) {
            fs.add(plainTemplate.send(ordersTopic, o, o));
        }
        CompletableFuture.allOf(fs.toArray(CompletableFuture[]::new)).join();
        return Map.of("orders", orders);
    }

    /** Invoice counts per pipeline as seen by each observer. EOS + read_committed must be exactly 1. */
    @GetMapping("/invoices")
    public Map<String, Object> invoices(@RequestParam String order) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (String pipeline : List.of("eos", "alo")) {
            String prefix = "INV|" + pipeline + "|" + order;
            out.put(pipeline, Map.of(
                    "read_committed", txLog.count(IsolationObservers.INVOICES_COMMITTED, prefix),
                    "read_uncommitted", txLog.count(IsolationObservers.INVOICES_UNCOMMITTED, prefix)));
        }
        return out;
    }

    @PostMapping("/semantics/{mode}")
    public DeliverySemanticsDemo.Result semantics(@PathVariable String mode) {
        return semantics.run(mode);
    }

    @DeleteMapping("/log")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void clear() {
        txLog.clear();
    }

    private static String shortId() {
        return UUID.randomUUID().toString().substring(0, 6);
    }

    public record OrdersRequest(List<String> orders) {
    }
}

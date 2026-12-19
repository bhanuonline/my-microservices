package com.example.kafkalab.serde;

import java.util.List;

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
 * Phase 4 endpoints — serialization.
 *
 * <pre>
 * POST   /kafka/serde/orders/flow?orderId=ORD-1     created, paid, shipped, cancelled (type in __TypeId__ header)
 * POST   /kafka/serde/payments/flow                 AUTHORIZED + FAILED (type inside the JSON)
 * POST   /kafka/serde/raw   {"target":"orders","typeId":"orderCreated","payload":"{...}"}   hand-made bytes
 * GET    /kafka/serde/received                      DELETE /kafka/serde/log clears both lists
 * GET    /kafka/serde/poison-pills
 * </pre>
 */
@RestController
@RequestMapping("/kafka/serde")
public class SerdeController {

    private final SerdeProducer producer;
    private final SerdeLog serdeLog;

    public SerdeController(SerdeProducer producer, SerdeLog serdeLog) {
        this.producer = producer;
        this.serdeLog = serdeLog;
    }

    @PostMapping("/orders/flow")
    public List<SerdeProducer.Sent> orderFlow(@RequestParam(required = false) String orderId) {
        return producer.orderFlow(orderId);
    }

    @PostMapping("/payments/flow")
    public List<SerdeProducer.Sent> paymentFlow(@RequestParam(required = false) String orderId) {
        return producer.paymentFlow(orderId);
    }

    @PostMapping("/raw")
    public SerdeProducer.Sent raw(@Valid @RequestBody RawRequest req) {
        return producer.raw(req.target(), req.key(), req.typeId(), req.payload());
    }

    @GetMapping("/received")
    public List<SerdeLog.Received> received() {
        return serdeLog.received();
    }

    @GetMapping("/poison-pills")
    public List<SerdeLog.PoisonPill> poisonPills() {
        return serdeLog.poisonPills();
    }

    @DeleteMapping("/log")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void clear() {
        serdeLog.clear();
    }

    /** {@code typeId}: value for the __TypeId__ header (orders only; payments ignore it). */
    public record RawRequest(@NotBlank String target, String key, String typeId, @NotBlank String payload) {
    }
}

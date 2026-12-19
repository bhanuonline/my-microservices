package com.example.kafkalab.streams;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.example.kafkalab.streams.StreamsModel.Customer;
import com.example.kafkalab.streams.StreamsModel.CustomerTotals;
import com.example.kafkalab.streams.StreamsModel.Order;
import com.example.kafkalab.streams.StreamsModel.Payment;
import com.example.kafkalab.streams.StreamsModel.Product;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Phase 8 endpoints — Kafka Streams.
 *
 * <pre>
 * POST /kafka/streams/customers        {customerId,name,tier}           → table input
 * POST /kafka/streams/products         {productId,name,category}        → global table input
 * POST /kafka/streams/orders           {orderId?,customerId,productId,quantity,amount}  (?copies=2 → duplicate)
 * POST /kafka/streams/orders/raw       any text (poison pill)
 * POST /kafka/streams/payments         {orderId,amount}
 * POST /kafka/streams/seed             sample customers, products, orders, payments
 * GET  /kafka/streams/outputs          what the topology wrote to its output topics
 * GET  /kafka/streams/customers/{id}/totals   interactive query (+ which host/partition owns the key)
 * GET  /kafka/streams/customers/totals        interactive query, whole store
 * GET  /kafka/streams/categories/{c}/counts?minutes=10   windowed store query
 * GET  /kafka/streams/customers/{id} | /products/{id}    table / global-table store lookups
 * GET  /kafka/streams/state            state, transitions, threads + tasks
 * GET  /kafka/streams/topology         Topology#describe()
 * </pre>
 */
@RestController
@RequestMapping("/kafka/streams")
public class StreamsController {

    private final KafkaTemplate<String, String> template;
    private final ObjectMapper mapper;
    private final StreamsQueryService query;
    private final StreamsStateTracker tracker;
    private final StreamsOutputLog outputs;

    public StreamsController(KafkaTemplate<String, String> template, ObjectMapper mapper, StreamsQueryService query,
                             StreamsStateTracker tracker, StreamsOutputLog outputs) {
        this.template = template;
        this.mapper = mapper;
        this.query = query;
        this.tracker = tracker;
        this.outputs = outputs;
    }

    // ── inputs ──────────────────────────────────────────────────────────
    @PostMapping("/customers")
    public Customer customer(@RequestBody Customer c) {
        send(LabTopology.CUSTOMERS, c.customerId(), c);
        return c;
    }

    @PostMapping("/products")
    public Product product(@RequestBody Product p) {
        send(LabTopology.PRODUCTS, p.productId(), p);
        return p;
    }

    @PostMapping("/orders")
    public Order order(@RequestBody Order o, @RequestParam(defaultValue = "1") int copies) {
        Order order = o.orderId() != null ? o
                : new Order("o-" + UUID.randomUUID().toString().substring(0, 8), o.customerId(), o.productId(),
                o.quantity(), o.amount());
        for (int i = 0; i < Math.min(copies, 5); i++) {
            send(LabTopology.ORDERS, order.orderId(), order);   // key = orderId (dedupe + payment join)
        }
        return order;
    }

    @PostMapping(value = "/orders/raw", consumes = MediaType.ALL_VALUE)
    public Map<String, String> rawOrder(@RequestBody String body) {
        template.send(LabTopology.ORDERS, "raw-" + UUID.randomUUID(), body).join();
        return Map.of("sent", body);
    }

    @PostMapping("/payments")
    public Payment payment(@RequestBody Payment p) {
        Payment payment = p.paymentId() != null ? p
                : new Payment("pay-" + UUID.randomUUID().toString().substring(0, 8), p.orderId(), p.amount());
        send(LabTopology.PAYMENTS, payment.orderId(), payment);  // key = orderId (co-partitioned with orders)
        return payment;
    }

    @PostMapping("/seed")
    public Map<String, Object> seed() {
        customer(new Customer("c1", "Asha", "GOLD"));
        customer(new Customer("c2", "Ravi", "SILVER"));
        product(new Product("p-book", "Kafka: The Definitive Guide", "books"));
        product(new Product("p-tv", "55\" TV", "electronics"));
        product(new Product("p-pen", "Pen", "stationery"));
        List<Order> placed = List.of(
                order(new Order(null, "c1", "p-book", 1, new BigDecimal("45")), 1),
                order(new Order(null, "c1", "p-tv", 1, new BigDecimal("650")), 1),
                order(new Order(null, "c2", "p-pen", 3, new BigDecimal("6")), 1),
                order(new Order(null, "c2", "p-book", 1, new BigDecimal("45")), 2));   // duplicate → deduped
        payment(new Payment(null, placed.get(1).orderId(), new BigDecimal("650")));
        return Map.of("orders", placed, "note", "last order sent twice; c1's TV order paid");
    }

    // ── outputs + interactive queries ───────────────────────────────────
    @GetMapping("/outputs")
    public Map<String, List<String>> outputs() {
        return outputs.snapshot();
    }

    @GetMapping("/customers/{id}/totals")
    public Map<String, Object> totals(@PathVariable String id) {
        Map<String, Object> result = query.customerTotals(id);
        if (result.get("totals") == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "no orders for customer " + id
                    + " (key would live on partition " + result.get("partition") + ")");
        }
        return result;
    }

    @GetMapping("/customers/totals")
    public List<CustomerTotals> allTotals() {
        return query.allCustomerTotals();
    }

    @GetMapping("/categories/{category}/counts")
    public List<Map<String, Object>> categoryCounts(@PathVariable String category,
                                                    @RequestParam(defaultValue = "10") int minutes) {
        return query.categoryCounts(category, minutes);
    }

    @GetMapping("/customers/{id}")
    public Customer customerById(@PathVariable String id) {
        Customer c = query.customer(id);
        if (c == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "customer " + id + " not in the table");
        }
        return c;
    }

    @GetMapping("/products/{id}")
    public Product productById(@PathVariable String id) {
        Product p = query.product(id);
        if (p == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "product " + id + " not in the global table");
        }
        return p;
    }

    @GetMapping("/state")
    public Map<String, Object> state() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("state", query.state());
        out.put("threads", query.threads());
        out.put("transitions", tracker.transitions());
        out.put("threadErrors", tracker.errors());
        return out;
    }

    @GetMapping(value = "/topology", produces = MediaType.TEXT_PLAIN_VALUE)
    public String topology() {
        return query.topology();
    }

    private void send(String topic, String key, Object value) {
        if (key == null) {
            throw new IllegalArgumentException("key field missing for " + topic);
        }
        try {
            template.send(topic, key, mapper.writeValueAsString(value)).join();
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException(e);
        }
    }
}

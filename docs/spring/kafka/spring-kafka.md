# Kafka with Spring (Spring Kafka / Spring Cloud Stream) – Senior Interview Q&A

Related: [Outbox pattern](../../microservices/concepts/outbox-pattern.md) · [Saga orchestration](../../microservices/concepts/saga-orchestration.md) · [Transactions](../transaction/spring-transaction.md) · [Question bank](../spring-senior-interview-questions.md)

Running example: `order-service` publishes `OrderCreated`; `payment-service` consumes it and publishes `PaymentSucceeded` / `PaymentFailed`.

---

## Q0. Refresher – the mental model you need for every answer

```
 Producer (order-service)  key = orderId  →  hash(key) % partitions  →  same key, same partition
        │
        ▼
 Topic "order-created"  (replication.factor = 3, min.insync.replicas = 2)
 ┌──────────────────────────────────────────────────┐
 │ P0 │ 0 │ 1 │ 2 │ 3 │ 4 │ 5 │ ...  → offsets     │  leader on broker 1, replicas on 2,3
 │ P1 │ 0 │ 1 │ 2 │ 3 │ ...                         │  leader on broker 2
 │ P2 │ 0 │ 1 │ 2 │ ...                             │  leader on broker 3
 └──────────────────────────────────────────────────┘
        │
        ▼
 Consumer group "payment-service" (3 pods)
   pod-1 ← P0      pod-2 ← P1      pod-3 ← P2      (1 partition → max 1 consumer in a group)
   each pod commits "I processed up to offset N" in __consumer_offsets
```

Five facts that answer most questions:
1. **Ordering is only per partition.**
2. **Parallelism = number of partitions** (extra consumers sit idle).
3. **Offsets are committed by the consumer**; whatever isn't committed is re-delivered after a crash/rebalance.
4. Kafka keeps messages (retention) – consuming doesn't delete them.
5. Different consumer groups each get **all** messages (pub/sub); consumers in one group **share** them (queue).

---

## Q1. ⭐ At-most-once vs at-least-once vs exactly-once – how do you get each?

```
 AT-MOST-ONCE                       AT-LEAST-ONCE  (default with Spring Kafka)
 commit offset ─► process           process ─► commit offset
 crash after commit → message LOST  crash before commit → message REDELIVERED (duplicate)
```

| Semantics | How | Use when |
|---|---|---|
| At-most-once | commit before processing / `acks=0` | metrics, logs – loss is acceptable |
| **At-least-once** | `acks=all`, retries, commit **after** processing | default for business events + **idempotent consumer** |
| Exactly-once (Kafka → Kafka) | idempotent producer + **Kafka transactions** + `read_committed` | stream processing: consume → transform → produce |
| "Effectively once" (Kafka → DB / HTTP) | at-least-once + idempotent consumer (Q2) | almost every microservice |

### Producer side – don't lose or duplicate on send
```properties
spring.kafka.producer.acks=all                      # wait for all in-sync replicas
spring.kafka.producer.properties.enable.idempotence=true   # default true since Kafka 3.0 – no dups on retry
spring.kafka.producer.properties.max.in.flight.requests.per.connection=5   # ≤5 keeps ordering with idempotence
spring.kafka.producer.properties.delivery.timeout.ms=120000
# topic: replication.factor=3, min.insync.replicas=2
```

### Exactly-once for consume → produce
```properties
spring.kafka.producer.transaction-id-prefix=payment-tx-     # Boot creates KafkaTransactionManager
spring.kafka.consumer.isolation-level=read_committed         # downstream ignores aborted messages
```
```java
@KafkaListener(topics = "order-created")
public void on(OrderCreated e) {
    kafkaTemplate.send("payment-requested", e.orderId(), toRequest(e));
}   // consumed offset + produced message are committed ATOMICALLY in one Kafka transaction
```

⚠️ Kafka transactions cover **only Kafka**. If the listener also writes to Postgres or calls a
payment gateway, that side effect is outside the transaction → you still need idempotency (Q2, Q7).

---

## Q2. ⭐ How do you build an idempotent consumer?

Duplicates **will** happen: producer retries, consumer crash before commit, rebalances, replays.

```
 OrderCreated(eventId=e-42) delivered twice
        │
        ▼
 ┌──────────────── one DB transaction ─────────────────┐
 │ INSERT INTO processed_event(event_id) VALUES ('e-42')│ ── 2nd time: unique violation → skip
 │ business change (create payment row)                 │
 └──────────────────────────────────────────────────────┘
        │
 commit DB tx → then Kafka offset is committed
```

```java
@KafkaListener(topics = "order-created", groupId = "payment-service")
@Transactional
public void on(OrderCreated e) {
    try {
        processedEventRepo.saveAndFlush(new ProcessedEvent(e.eventId()));  // PK = eventId
    } catch (DataIntegrityViolationException dup) {
        log.info("duplicate {}, skipping", e.eventId());
        return;
    }
    paymentService.createPayment(e);                 // same DB transaction
}
```

Other idempotency techniques:
| Technique | Example |
|---|---|
| Natural idempotency | `UPDATE order SET status='PAID' WHERE id=? AND status='PENDING'` |
| Upsert | `INSERT ... ON CONFLICT (order_id) DO NOTHING` |
| Version / sequence check | ignore events with `version <= stored version` |
| Idempotency key to external API | pass `eventId` as `Idempotency-Key` to the payment gateway |

Key points interviewers look for: **the dedup record and the business change in the same DB
transaction**, a **unique constraint** (not just `existsById` – race between two consumers after a
rebalance), and a **retention/cleanup** policy for the dedup table.

---

## Q3. ⭐ Retries, dead-letter topics and poison pills – how does Spring Kafka handle failures?

### Blocking retries + DLT (`DefaultErrorHandler`)
```java
@Bean
DefaultErrorHandler kafkaErrorHandler(KafkaTemplate<Object, Object> template) {
    var recoverer = new DeadLetterPublishingRecoverer(template,
            (rec, ex) -> new TopicPartition(rec.topic() + ".DLT", rec.partition()));
    var backOff = new ExponentialBackOffWithMaxRetries(3);
    backOff.setInitialInterval(1_000);
    backOff.setMultiplier(2.0);
    var handler = new DefaultErrorHandler(recoverer, backOff);
    handler.addNotRetryableExceptions(ValidationException.class);   // bad data → straight to DLT
    return handler;      // Boot wires a CommonErrorHandler bean into the listener container factory
}
```

```
 P0: [m10][m11 ✘][m12][m13]
        │
        ▼ m11 fails → retry 1s → 2s → 4s ... partition P0 is BLOCKED meanwhile
        ▼ still failing → publish m11 to order-created.DLT (+ exception headers) → commit → m12
```
✔ keeps ordering · ✘ one bad message stalls the partition (and long back-offs can exceed `max.poll.interval.ms`).

### Non-blocking retries (`@RetryableTopic`)
```java
@RetryableTopic(attempts = "4",
                backoff = @Backoff(delay = 1_000, multiplier = 2),
                exclude = ValidationException.class)
@KafkaListener(topics = "order-created")
public void on(OrderCreated e) { paymentService.createPayment(e); }

@DltHandler
public void dlt(OrderCreated e, @Header(KafkaHeaders.EXCEPTION_MESSAGE) String error) {
    alerting.notify(e, error);     // park it, alert, allow manual replay
}
```
```
 order-created ──✘──► order-created-retry-0 (1s) ──✘──► -retry-1 (2s) ──✘──► -retry-2 (4s) ──✘──► order-created-dlt
       │ main topic keeps flowing ✔
```
✔ main partition never blocked · ✘ **ordering is lost** for the retried message.

| Choose | When |
|---|---|
| Blocking (`DefaultErrorHandler`) | order matters (account balance updates, state machines) |
| Non-blocking (`@RetryableTopic`) | independent events, transient downstream outages |

### Poison pill – message that can't even be deserialized
Without handling, the consumer fails in `poll()` forever on the same offset. Fix:
```properties
spring.kafka.consumer.value-deserializer=org.springframework.kafka.support.serializer.ErrorHandlingDeserializer
spring.kafka.consumer.properties.spring.deserializer.value.delegate.class=org.springframework.kafka.support.serializer.JsonDeserializer
```
The bad record reaches the error handler as a `DeserializationException` (not retryable) → DLT.

**DLT ops:** monitor DLT size, alert on it, and have a **replay tool** (re-publish to the main topic after the fix).

---

## Q4. ⭐ How does Kafka guarantee ordering, and what breaks it?

Ordering is guaranteed **only within a partition** → give related events the **same key**.

```java
kafkaTemplate.send("order-events", order.getId().toString(), event);  // all events of an order → same partition
```
```
 key=order-7: Created ─► Paid ─► Shipped   all in P2, consumed in this order ✔
 key=null:    spread across partitions     → Shipped may be processed before Paid ✘
```

What breaks ordering:
| Cause | Fix |
|---|---|
| No key / wrong key (e.g. customerId for order events) | key by the entity whose order matters |
| **Increasing partition count** → `hash(key) % n` changes | over-provision partitions up front; migrate via new topic |
| Non-blocking retries (Q3) | blocking retries for ordered flows |
| Processing records of one partition in parallel (own thread pool) | keep per-partition sequential, or use a key-ordered parallel consumer (Confluent Parallel Consumer) |
| Producer retries without idempotence & in-flight > 1 | `enable.idempotence=true` |

`concurrency` in Spring Kafka = number of consumer threads **per pod**:
```
 6 partitions, 3 pods × concurrency 2 = 6 consumers ✔
 6 partitions, 3 pods × concurrency 4 = 12 consumers → 6 idle ✘
```

---

## Q5. ⭐ What is a consumer group rebalance? Why is it a problem and how do you reduce it?

A rebalance reassigns partitions when a consumer **joins, leaves, crashes, or is considered dead**.

```
 Eager rebalance (old default)            Cooperative-sticky (incremental)
 ─────────────────────────────            ──────────────────────────────────
 ALL consumers revoke ALL partitions      only the partitions that must move are revoked
 → whole group stops ("stop-the-world")   → others keep consuming
```

Two "considered dead" timers – the #1 source of rebalance storms:
```
 session.timeout.ms (45s default)     ← heartbeat thread stops (pod crash, long GC)
 max.poll.interval.ms (5 min default) ← time between poll() calls exceeded:
                                         max.poll.records (500) × slow processing (1s each) = 500s ✘
                                         → consumer kicked out → its uncommitted records
                                           re-delivered to another pod → duplicates → it rejoins → loop
```

Fixes:
```properties
spring.kafka.consumer.max-poll-records=50                     # smaller batches
spring.kafka.consumer.properties.max.poll.interval.ms=600000  # or more time
spring.kafka.consumer.properties.partition.assignment.strategy=org.apache.kafka.clients.consumer.CooperativeStickyAssignor
spring.kafka.consumer.properties.group.instance.id=${HOSTNAME}  # static membership: pod restart within
                                                                 # session timeout → NO rebalance
```
Also: keep blocking-retry back-off shorter than `max.poll.interval.ms`, and handle graceful shutdown
so pods leave the group cleanly (Spring stops containers on context close). Newer Kafka (4.x) adds the
broker-driven "consumer" rebalance protocol (KIP-848) that removes most stop-the-world pauses.

---

## Q6. How are offsets committed in Spring Kafka? What happens if the app crashes mid-batch?

Spring Kafka sets `enable.auto.commit=false` and commits itself according to `AckMode`:

| AckMode | Commits | Note |
|---|---|---|
| **BATCH** (default) | after all records from one `poll()` are processed | fewer commits |
| RECORD | after each record | more commits, fewer re-deliveries |
| MANUAL / MANUAL_IMMEDIATE | when you call `ack.acknowledge()` | async handoff, custom logic |
| TIME / COUNT | after time / N records | |

```
 poll() returns offsets 100..149, AckMode=BATCH
 processed 100..129 ✔, pod crashes at 130
 last committed = 100 → new owner re-processes 100..149 → 100..129 are DUPLICATES
```
That's why **at-least-once + idempotent consumer** (Q2) is the standard answer.

Manual ack example:
```java
@KafkaListener(topics = "order-created", properties = "enable.auto.commit=false")
public void on(OrderCreated e, Acknowledgment ack) {
    process(e);
    ack.acknowledge();
}
// spring.kafka.listener.ack-mode=manual
```
⚠️ Never ack before the work is durably done (e.g. ack, then hand off to `@Async` → crash = lost message).

---

## Q7. ⭐ How do you update the DB and publish to Kafka atomically? (dual-write problem)

```java
@Transactional
public void placeOrder(Order o) {
    orderRepo.save(o);
    kafkaTemplate.send("order-created", event(o));   // ✘ not part of the DB transaction
}
```
```
 Case A: send ✔, DB commit ✘   → consumers process an order that doesn't exist
 Case B: DB commit ✔, send ✘ / crash before send → order exists, nobody is told
```
Even `@TransactionalEventListener(AFTER_COMMIT)` only fixes case A — a crash after commit still loses the event.

### Fix: Transactional Outbox
```
 ┌──────────── one DB transaction ─────────────┐
 │ INSERT orders (...)                          │
 │ INSERT outbox (id, aggregate_id, type, json) │
 └──────────────────────────────────────────────┘
                   │
   Relay: poller (@Scheduled + SELECT ... FOR UPDATE SKIP LOCKED)
       or CDC: Debezium reads the DB WAL/binlog → Kafka
                   │
                   ▼
            Kafka topic  → consumers (idempotent, because the relay is at-least-once)
```
| Relay | Pros | Cons |
|---|---|---|
| Polling publisher | simple, no extra infra | polling load, latency, must handle multi-pod (SKIP LOCKED / ShedLock) |
| CDC (Debezium) | near real-time, no polling, ordered from WAL | Kafka Connect infra to operate |

Details for this project: [outbox-pattern.md](../../microservices/concepts/outbox-pattern.md).

Why not a shared transaction? Kafka can't join an XA/2PC transaction with your DB, and
`ChainedKafkaTransactionManager` (deprecated) is only "best-effort" – it commits one after the other.

---

## Q8. How do you evolve event schemas without breaking consumers?

Producers and consumers deploy **independently** → old and new versions co-exist.

| Compatibility | Means | Safe changes |
|---|---|---|
| **BACKWARD** (Schema Registry default) | new consumers can read old data | add optional field with default, remove field |
| FORWARD | old consumers can read new data | add field, remove optional field |
| FULL | both | add/remove optional fields with defaults |

```
 v1 OrderCreated {orderId, amount}
 v2 OrderCreated {orderId, amount, currency = "USD"}  ✔ optional + default
 v2' rename amount → total                             ✘ breaking → new field + deprecate, or new topic/event type
```

Options:
- **Avro / Protobuf + Schema Registry** – compatibility checked at publish/CI time (best for many teams).
- **JSON** – flexible but no enforcement; use contract tests and tolerant readers
  (`@JsonIgnoreProperties(ignoreUnknown = true)`).
- Spring `JsonSerializer` adds a `__TypeId__` header with the producer's class name → consumers in
  other services break on package names. Use type mappings or `spring.json.use.type.headers=false`
  with a fixed `spring.json.value.default.type`.

---

## Q9. How do you monitor consumer lag and scale consumers?

```
 Partition P0:  log-end-offset = 10,500   committed offset = 10,000   → LAG = 500
```
- Metrics: Micrometer `kafka.consumer.fetch.manager.records.lag.max` (per consumer), or broker-side
  tools (Burrow, Kafka Exporter for Prometheus, Confluent Control Center).
- Alert on **lag growing over time**, not a single value.
- Scale: more pods up to **partition count** (KEDA can autoscale on lag in Kubernetes).
  Beyond that → more partitions (ordering impact, Q4) or faster processing (batching, async I/O).

Lag spike causes checklist: slow downstream (DB/HTTP), rebalance storm (Q5), blocking retries on a
poison message (Q3), GC pauses, too-small `max.poll.records` with high per-poll latency.

---

## Q10. Producer – how do you send reliably and handle the result?

```java
public CompletableFuture<SendResult<String, OrderCreated>> publish(OrderCreated e) {
    return kafkaTemplate.send("order-created", e.orderId(), e)        // async
        .whenComplete((res, ex) -> {
            if (ex != null) log.error("send failed {}", e.orderId(), ex);   // → retry / outbox stays PENDING
            else log.debug("sent to {}-{}@{}", res.getRecordMetadata().topic(),
                           res.getRecordMetadata().partition(), res.getRecordMetadata().offset());
        });
}
```
- `send()` is **asynchronous** – an exception is not thrown at the call site; ignoring the future = silent loss.
- `.get()` makes it synchronous (simpler, slower; fine for an outbox relay).
- Throughput knobs: `linger.ms` (5–20 ms), `batch.size`, `compression.type=lz4|zstd`.

---

## Q11. Spring Kafka vs Spring Cloud Stream – which and why?

```
 Spring Cloud Stream  (functional: Supplier / Function / Consumer + bindings in YAML)
          │  binder abstraction (Kafka, RabbitMQ, ...)
          ▼
 Spring Kafka  (KafkaTemplate, @KafkaListener, error handlers, transactions)
          ▼
 Apache Kafka client
```

```java
// Spring Cloud Stream
@Bean
public Consumer<OrderCreated> orderCreated() { return paymentService::createPayment; }
```
```yaml
spring.cloud.stream.bindings.orderCreated-in-0:
  destination: order-created
  group: payment-service
```

| Spring Cloud Stream | Spring Kafka |
|---|---|
| Broker-agnostic, less code, config-driven | Full control of Kafka features |
| Good for simple pipelines / many similar services | Better for EOS, custom error handling, batch listeners, headers |
| Extra abstraction to debug | What most teams use for complex flows |

---

## Q12. How do you test Kafka code?

```java
@SpringBootTest
@Testcontainers
class PaymentListenerIT {
    @Container @ServiceConnection
    static KafkaContainer kafka = new KafkaContainer(DockerImageName.parse("apache/kafka:3.8.0"));

    @Autowired KafkaTemplate<String, Object> template;
    @Autowired PaymentRepository payments;

    @Test
    void createsPaymentOnce_evenIfDuplicated() {
        var e = new OrderCreated("e-1", "order-1", new BigDecimal("10"));
        template.send("order-created", e.orderId(), e);
        template.send("order-created", e.orderId(), e);          // duplicate

        await().atMost(Duration.ofSeconds(10))
               .untilAsserted(() -> assertThat(payments.countByOrderId("order-1")).isEqualTo(1));
    }
}
```
- `@EmbeddedKafka` – fast, in-JVM; Testcontainers – real broker, closer to prod.
- Async → use **Awaitility**, never `Thread.sleep`.
- Test the unhappy paths: poison message ends up in DLT, duplicate is ignored, retry then succeed.

---

## Q13. Event design – what makes a good event?

| Topic | Guidance |
|---|---|
| Event vs command | Event = fact in past tense (`OrderCreated`), many listeners. Command = request (`ChargePayment`), one handler. |
| Thin vs fat event | Thin (ids only) → consumers call back (coupling, load). Fat (state carried) → autonomous consumers, bigger payloads. Usually: carry what consumers need. |
| Envelope | `eventId` (dedup), `type`, `version`, `occurredAt`, `aggregateId` (= key), `correlationId` / trace headers |
| Key | aggregate id → ordering per aggregate |
| Topic design | per aggregate/event type; avoid one giant "events" topic; plan partitions for peak throughput |
| Tracing | `kafkaTemplate.setObservationEnabled(true)` + container `observationEnabled` → `traceparent` header propagated |

---

## Q14. ⭐ Troubleshooting tree

```
 Messages not consumed / lag growing
   ├─ Consumer in the group at all?        kafka-consumer-groups --describe --group payment-service
   ├─ Constant rebalancing in logs?        max.poll.interval.ms / slow processing (Q5)
   ├─ Stuck on the same offset?            poison pill / blocking retry loop (Q3)
   ├─ More consumers than partitions?      idle consumers (Q4)
   └─ Downstream slow?                     DB/HTTP latency, Hikari pool (see JPA Q11)

 Duplicates
   └─ expected with at-least-once → idempotent consumer (Q2); check rebalances / crash mid-batch (Q6)

 Lost messages
   ├─ Producer: acks≠all, send() future ignored, dual write without outbox (Q1, Q7, Q10)
   ├─ Consumer: acked before processing / @Async handoff (Q6)
   └─ Topic: retention expired before consumption, unclean.leader.election.enable=true

 Out-of-order processing
   └─ key, partition count change, non-blocking retries, parallel processing (Q4)

 Deserialization / ClassNotFound on __TypeId__
   └─ ErrorHandlingDeserializer + type mapping (Q3, Q8)
```

---

### Interview one-liner
Kafka gives ordering per partition and at-least-once delivery when you commit after processing, so
every consumer must be **idempotent** (dedup table or natural idempotency in the same DB transaction).
Exactly-once only exists for Kafka-to-Kafka via transactions; for DB + Kafka I use the **Outbox
pattern** (polling or Debezium CDC). Failures go through `DefaultErrorHandler` with back-off and a
**DLT** (or `@RetryableTopic` when ordering doesn't matter), poison pills are caught with
`ErrorHandlingDeserializer`, and I watch **consumer lag** and **rebalances** (`max.poll.interval.ms`,
cooperative-sticky, static membership) in production.

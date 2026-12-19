# Phase 6 — Delivery guarantees & transactions

Code: `services/kafka-lab/src/main/java/com/example/kafkalab/tx/`

| File | What it shows |
|------|---------------|
| `TxConfig.java` | Transactional producer factory (`transactionIdPrefix`), `txKafkaTemplate`, EOS container factory with `KafkaTransactionManager` (**not a bean**, see §6) + `DefaultAfterRollbackProcessor` |
| `TxProducerService.java` | `executeInTransaction`: commit, abort, slow commit (open transaction), plain |
| `IsolationObservers.java` | Identical consumers with `read_committed` vs `read_uncommitted` on events and invoices |
| `InvoicePipelines.java` | Consume-process-produce: **EOS** (transactional) vs **at-least-once** (plain), both crash once after sending |
| `DeliverySemanticsDemo.java` | Deterministic raw-consumer simulation: at-most-once / at-least-once / at-least-once + idempotent |
| `TxLog.java` | What each observer saw and when |

Test: `TxIntegrationTest` (7 scenarios). For the test broker, `__transaction_state` must be allowed to use replication factor 1, as `kafka-compose.yml` already does for Docker.

## 1. The three guarantees

| Guarantee | How you get it | Failure effect |
|---|---|---|
| **At-most-once** | Commit offset **before** processing (or `acks=0`, or fire-and-forget) | Crash → record **lost** |
| **At-least-once** | Commit offset **after** processing (Spring's default) + producer retries | Crash → record **processed again** |
| **Exactly-once** | Kafka transactions for Kafka → Kafka, **or** at-least-once + idempotent processing for external side effects | Neither lost nor duplicated (in effect) |

`POST /kafka/tx/semantics/{mode}`: 10 records, `max.poll.records=3`, consumer #1 "crashes" at r5, and consumer #2 resumes from the committed offset.

```
at-most-once              r5: 0 times   (committed, then crashed before processing)   → LOST
at-least-once             r4, r5: 2 times (poll [r4,r5,r6] never committed)           → DUPLICATES
at-least-once-idempotent  all: 1 time   (r4, r5 redelivered but skipped by dedupe)    → effectively once
```

**Exactly-once delivery** in general is impossible over an unreliable network. What Kafka offers is **exactly-once processing within Kafka** (read → process → write), plus whatever idempotence you build on the outside.

## 2. Transactional producer

```java
pf.setTransactionIdPrefix("kafka-lab-tx-");        // → transactional.id per producer; implies idempotence
template.executeInTransaction(ops -> {
    ops.send(topic, k, v1);
    ops.send(topic, k, v2);
    return null;                                   // normal return → commitTransaction()
});                                                // exception      → abortTransaction()
```

What happens underneath:
1. `initTransactions()` (once per producer): the **transaction coordinator** (a broker, chosen by hash of `transactional.id` over `__transaction_state`) assigns producer ID + **epoch**. Any older producer with the same `transactional.id` is **fenced**: its next call fails with `ProducerFencedException`. That stops **zombie** instances.
2. `beginTransaction()` → sends go to the partitions as usual, marked as transactional. Partitions are registered with the coordinator.
3. `commitTransaction()` / `abortTransaction()` → the coordinator writes a COMMIT/ABORT **control record (marker)** into every involved partition. **A marker takes an offset**, which is why offsets of transactional topics have gaps.

Rules and limits:
- A transactional template **refuses** to send outside a transaction: "No transaction is in process". `allowNonTransactional=true` changes that.
- `transaction.timeout.ms` (lab 30 s, default 60 s): an open transaction older than this is aborted by the broker. It must be ≤ the broker's `transaction.max.timeout.ms` (15 min).
- `initTransactions()` is bounded by `max.block.ms`. The lab's 5 s from Phase 2 was too short on a fresh broker and caused a "Timeout ... awaiting InitProducerId". It's 30 s for the transactional factory.
- Transactions cost throughput: extra coordinator round trips and markers. Batch several records per transaction.

## 3. `isolation.level`

| | `read_uncommitted` (client default) | `read_committed` |
|---|---|---|
| Committed transactional records | ✔ | ✔ |
| Aborted transactional records | ✔ **(sees them!)** | ✘ filtered |
| Records of an **open** transaction | ✔ immediately | ✘ waits |
| Non-transactional records | ✔ | ✔ (but only up to the LSO) |

**LSO (Last Stable Offset)** = the first offset of the oldest still-open transaction. A `read_committed` consumer can't read past it, so one long-open transaction **delays everything behind it in that partition**, even non-transactional records. The lab's `slow-commit` test shows `read_committed` receiving records about 2 s later than `read_uncommitted`.

Exactly-once pipelines need **`read_committed` on every consumer downstream** of transactional producers. Otherwise they read aborted data.

## 4. Consume-process-produce (exactly-once in Kafka)

```
container: beginTransaction()
  listener: txTemplate.send(invoices, ...)        ← joins the container's transaction
container: producer.sendOffsetsToTransaction(consumed offsets, consumer group metadata)
container: commitTransaction()                    ← invoice + input offset become visible TOGETHER
on exception: abortTransaction() → AfterRollbackProcessor seeks back → record retried
```

Lab result for an order that crashes **after** its invoice reached the broker:

| Pipeline | read_committed sees | read_uncommitted sees |
|---|---|---|
| `eos` (transactional) | **1** invoice | 2 (one of them aborted) |
| `alo` (at-least-once) | **2** invoices (duplicate) | 2 |

Spring details:
- Container factory: `containerProperties.setTransactionManager(new KafkaTransactionManager<>(txProducerFactory))`. This is spring-kafka 3.1; later versions use `setKafkaAwareTransactionManager`.
- The listener's template must use the **same producer factory** as the transaction manager, so its sends join the transaction.
- With transactions, failures go to the **`AfterRollbackProcessor`**, not the `CommonErrorHandler`. The lab uses `DefaultAfterRollbackProcessor(FixedBackOff(200, 3))`.
- EOS mode V2 (`exactly_once_v2`, KIP-447) is the default: one transactional producer per consumer thread, with fencing through consumer group metadata.

**What EOS does not cover**: anything outside Kafka. A DB write, an email or an HTTP call inside the listener is **not** rolled back when the Kafka transaction aborts. For those, use idempotence (Phase 5) or the outbox.

## 5. The dual-write problem and the outbox pattern

```java
@Transactional
void placeOrder(Order o) {
    orderRepo.save(o);                  // DB
    kafkaTemplate.send("orders", ...);  // Kafka   ← two systems, no shared transaction
}
```

| Failure | Result |
|---|---|
| DB commits, Kafka send fails or app crashes | Order exists, **event lost** |
| Kafka sent, DB rolls back | **Ghost event** for an order that doesn't exist |

There is **no** distributed transaction between a DB and Kafka. XA isn't supported, and chaining transaction managers is "best effort" (deprecated in Spring Kafka 3).

**Transactional outbox**:
```
@Transactional:  INSERT order  +  INSERT outbox_event(payload, PENDING)     ← one DB transaction
relay (poller or CDC):  read PENDING → publish to Kafka → mark SENT
```
- The event exists **if and only if** the order exists.
- The relay is **at-least-once**: it can crash after publishing but before `SENT`, so consumers must be idempotent (Phase 5).
- Relay options: **polling** (simple, adds latency and DB load) or **CDC**, i.e. Debezium reading the DB log (low latency, more infrastructure; the outbox event router SMT).

**In this repo**: `services/order-service/.../outbox/OutboxRelay.java` (also user-service and product-service) polls `outbox_events` and publishes each batch with `kafkaTemplate.executeInTransaction(...)`, so a batch becomes visible all at once to `read_committed` consumers. Its own comment notes that the DB and Kafka transactions are still separate, so consumers dedupe. `observability/debezium` is the CDC alternative, selected with the `docker-cdc` profile and `outbox.polling-enabled=false`. That service also uses `@Transactional("transactionManager")`, because a `kafkaTransactionManager` bean exists there: the same trap as §6.

## 6. Gotchas found while building this

1. **A `KafkaTransactionManager` `@Bean` replaces Boot's JDBC transaction manager.** `DataSourceTransactionManagerAutoConfiguration` is `@ConditionalOnMissingBean(TransactionManager.class)`, so every plain `@Transactional` would then run a Kafka transaction. The lab creates the Kafka transaction manager inside the container factory, and a test checks that the default is still JDBC. If you need both as beans, name them and use `@Transactional("transactionManager")`.
2. **Single broker + transactions** → `__transaction_state` needs `transaction.state.log.replication.factor=1` and `min.isr=1`.
3. **`initTransactions()` vs `max.block.ms`**: a low `max.block.ms` fails the first transaction on a fresh cluster.
4. **An abort can make a sent record vanish without a trace**: if the record is still in the producer buffer (`linger.ms`), it never reaches the broker. The lab's EOS listener `join()`s the send so the "crash after write" case is visible.
5. `setKafkaAwareTransactionManager` doesn't exist in spring-kafka 3.1. Use `setTransactionManager`.

## 7. Try it

```bash
T=localhost:8120/kafka/tx

curl -s -XPOST "$T/produce?mode=commit&count=3"  | jq   # offsets contiguous inside the tx
curl -s -XPOST "$T/produce?mode=abort&count=3"   | jq '.run'
curl -s "$T/seen?run=abort-xxxxxx" | jq '.[] | .count' # read_committed 0, read_uncommitted 3
curl -s -XPOST "$T/produce?mode=slow-commit&count=2&delayMs=5000" &
sleep 1; curl -s "$T/seen" | jq '.[] | .count'         # uncommitted already has them, committed not yet
# Kafka UI → lab.tx.events → offsets: gaps where commit/abort markers are

curl -s -XPOST $T/orders -H 'Content-Type: application/json' -d '{"orders":["ORD-1","ORD-2-fail"]}'
curl -s "$T/invoices?order=ORD-2-fail" | jq             # eos: committed 1 / uncommitted 2 ; alo: 2 / 2

curl -s -XPOST $T/semantics/at-most-once  | jq '{lost, duplicated}'
curl -s -XPOST $T/semantics/at-least-once | jq '{lost, duplicated, timeline}'
curl -s -XPOST $T/semantics/at-least-once-idempotent | jq '{lost, duplicated}'
```

## 8. Interview answers (short)

**Does Kafka support exactly-once?** Yes, for read → process → write within Kafka: idempotent producer + transactions + `read_committed` consumers, and the consumed offsets committed inside the producer's transaction. Side effects outside Kafka need idempotence or the outbox.

**What does `transactional.id` do?** It identifies a producer across restarts. On `initTransactions()` the coordinator bumps the epoch, fences older instances (zombies) and completes or aborts their open transactions.

**What is a zombie producer?** An old instance that's still alive (GC pause, network partition) after a replacement took over. Without fencing, both would write. Epoch fencing makes the old one fail with `ProducerFencedException`.

**Why do transactional topics have offset gaps?** Commit and abort markers are control records. They take an offset but are never delivered to applications.

**`read_committed` vs `read_uncommitted`?** Committed reading skips aborted records and waits at the LSO for open transactions. Uncommitted sees everything immediately, including aborted data. The Java client default is `read_uncommitted`.

**How does a consume-process-produce transaction commit the input?** `sendOffsetsToTransaction(offsets, groupMetadata)` writes the consumer offsets into `__consumer_offsets` as part of the producer's transaction. Output and input progress commit atomically.

**Can a Kafka transaction include a DB write?** No. There's no 2PC with databases. Use the outbox pattern (DB → outbox → Kafka) with idempotent consumers, or idempotent sinks.

**What is the dual-write problem?** Writing to two systems (DB + Kafka) without a shared transaction, so a failure in between leaves them inconsistent. Solved by writing only to the DB (outbox) and deriving the event from it.

**Polling outbox vs CDC?** Polling is simple, but adds latency and DB load and needs cleanup. CDC (Debezium) tails the DB log with low latency and no polling queries, but you run Kafka Connect and Debezium. Both are at-least-once.

**Cost of transactions?** Extra round trips to the coordinator, markers in every partition, and `read_committed` consumers delayed by open transactions. Mitigate by batching many records per transaction and keeping transactions short.

## Rapid fire

- Spring's default consumer semantics? **At-least-once** (commit after the listener returns).
- Java client default `isolation.level`? **read_uncommitted.**
- Default `transaction.timeout.ms`? **60 s** (broker max 15 min).
- Internal topic for transaction state? **`__transaction_state`.**
- Exception for a fenced producer? **`ProducerFencedException`.**
- EOS mode default in Spring Kafka 3? **V2** (KIP-447).
- Who handles listener failures when a Kafka transaction manager is set? **`AfterRollbackProcessor`.**
- Does `acks=all` alone give exactly-once? **No.** It gives no loss on broker failure; duplicates are still possible.
- Does the idempotent producer need transactions? **No.** Transactions require idempotence; idempotence doesn't require transactions.

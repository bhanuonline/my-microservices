# Phase 7: Advanced patterns

Code: `services/kafka-lab/src/main/java/com/example/kafkalab/patterns/`

| File | Pattern |
|------|---------|
| `PatternsConfig.java` | Topics (one of them compacted), the replying server factory, the reply container and `ReplyingKafkaTemplate` |
| `PriceRequestReply.java` | **Request-reply**: a `@SendTo` server and a `ReplyingKafkaTemplate` client with a timeout that maps to 504 |
| `ProfileTable.java` | **Log compaction**: a compacted topic used as a table, tombstones, and a raw "what is physically in the log" inspector |
| `OrderingLab.java` | **Ordering**: per-key order is kept, and an async hand-off breaks it |
| `AccountEventSourcing.java` | **Event sourcing + CQRS**: a command side that appends events, and a projector that keeps a read model and can rebuild it |
| `ChoreographySaga.java` | **Choreography saga**: inventory, payment and order react to each other's events, with compensation |
| `PatternsController.java` | `/kafka/patterns/**` |

Test: `PatternsIntegrationTest` (8 scenarios). At the end of Phase 7 the whole suite had 46 tests, and they passed on 2 runs in a row (current total: [12-cheatsheet.md](12-cheatsheet.md#test-suite)).

---

## 1. Request-reply over Kafka

```
client ──(price-requests, headers: kafka_replyTopic, kafka_correlationId)──► server (@KafkaListener + @SendTo)
client ◄────────────────(price-replies, same correlationId header)───────────────┘
```

* `ReplyingKafkaTemplate.sendAndReceive(record)` adds `KafkaHeaders.REPLY_TOPIC` and a random `CORRELATION_ID`. It returns a `RequestReplyFuture` that completes when a reply with that id arrives on the reply container.
* The server returns a value. Because of `@SendTo` with no topic, the value goes to the topic named in the request's reply-topic header, and the correlation id is copied back. The factory needs `setReplyTemplate(...)`.
* Timeout (`defaultReplyTimeout` 3 s) → `KafkaReplyTimeoutException` → **504**. Try `sku=slow-1`: the server sleeps 4 s.

**Scaling the client is the hard part.** Every client instance must receive the replies to *its own* requests:

| Option | How | Trade-off |
|---|---|---|
| **Unique group per instance** (used here) | Every instance reads all reply partitions and drops unknown correlation ids (`sharedReplyTopic=true` keeps that quiet) | Simple. Every instance reads every reply |
| Fixed reply partition per instance | Set the `REPLY_PARTITION` header, and give each instance its own assigned partition | Efficient, but needs a stable instance → partition mapping |
| Reply topic per instance | `replies.<instance>` | Many topics; clean-up needed |

**When not to use it:** if the caller can't do anything until the answer arrives, HTTP or gRPC is simpler. Request-reply over Kafka is worth it when you want the request to be durable and buffered, the server is consumer-scaled, or the transport is Kafka anyway. One flow in Spring Kafka needs no Kafka-specific client code: `AggregatingReplyingKafkaTemplate` collects replies from several servers (scatter-gather).

## 2. Log compaction: a topic as a table

`lab.patterns.customer-profiles`: `cleanup.policy=compact`, `segment.ms=10000`, `min.cleanable.dirty.ratio=0.01`, `delete.retention.ms=60000`.

* Compaction keeps **at least the latest record per key**. Only **closed** segments are compacted; the active segment never is. So in a fresh topic you still see every version until the segment rolls (after `segment.ms` or `segment.bytes`) **and** the dirty ratio is past `min.cleanable.dirty.ratio`.
* **Tombstone** = key + `null` value means "delete this key". The tombstone itself is kept for `delete.retention.ms`, so consumers that are behind still see the delete; after that it is removed too.
* Offsets don't change: compaction leaves gaps in the offsets, and consumers must not assume `offset+1`.
* `min.compaction.lag.ms` guarantees a minimum time before a record can be compacted away. `max.compaction.lag.ms` forces compaction of keys that would otherwise wait.
* Order within a key is kept; compaction only removes older versions.

The lab's `ProfileTable` reads the topic from the beginning when partitions are assigned (`ConsumerSeekAware.onPartitionsAssigned → seekToBeginning`). Its `Map` is a hand-built KTable, which is what Phase 8 will do properly.

```
PUT  /profiles/c1  "gold"    PUT /profiles/c1 "platinum"    DELETE /profiles/c2
GET  /profiles             → {"c1":"platinum"}                      (materialized table)
GET  /profiles/inspect     → recordsPerKey {c1:2, c2:2}, tombstones 1 (before the cleaner runs)
                             recordsPerKey {c1:1, c2:1}, tombstones 1 (after compaction; tombstone still inside delete.retention.ms)
```

The test asserts the **table** and the latest state, and accepts 1–2 records per key. It doesn't wait for the log cleaner, because its timing depends on the broker, and asserting it would make the test flaky.

Real uses include: `__consumer_offsets` (compacted), Kafka Connect config, offset and status topics, CDC "latest row" topics, Streams changelogs, and reference data caches.

## 3. Ordering

Kafka's **only** ordering guarantee is **within one partition**. With a key, all records for that key go to the same partition, so they stay in order per key.

`POST /kafka/patterns/ordering?keys=6&perKey=40&mode=sync|async`, with the listener running 3 threads:

| mode | perKeyOrderViolations | why |
|---|---|---|
| `sync` | **0** | One partition is handled by one container thread, in offset order |
| `async` | usually **> 0** | The listener passes each record to a thread pool, which runs them in any order. Offsets are also committed before the work has been done |

`globalOrderDiffersFromSendOrder` is usually `true` in both modes: there's no order across partitions.

Things that break order (common interview topic):

1. **Retries with `max.in.flight > 1` and no idempotence**: batch 1 fails, batch 2 succeeds, then batch 1 is retried and lands after batch 2. Idempotence (the default since Kafka 3.0) keeps order with up to 5 in flight, because the broker checks sequence numbers.
2. **Adding partitions** changes `hash(key) % n`. Old records of a key stay where they were, and new ones go to a different partition. Over-partition from the start, or migrate with a new topic.
3. **Async processing in the consumer**, as shown above. If you need parallelism, partition the work *by key* (for example the Confluent Parallel Consumer with key ordering, or one single-threaded queue per key hash).
4. **Non-blocking retries** (`@RetryableTopic`, from Phase 5): a failed record moves to a retry topic while later records with the same key carry on.
5. **Different keys for one entity**, such as an `orderId` key on one event and a `customerId` key on another.

## 4. Event sourcing + CQRS

```
POST /accounts/a1/open           → event OPENED     v1
POST /accounts/a1/deposit?amount=100 → DEPOSITED 100 v2
POST /accounts/a1/withdraw?amount=30 → WITHDRAWN 30  v3
POST /accounts/a1/withdraw?amount=500 → 409 "insufficient funds"   (no event written)
GET  /accounts/a1 → writeModel {balance 70, v3}, readModel {balance 70, v3, history[3]}
POST /accounts/projection/rebuild → read model rebuilt from the log
```

* **Events are facts** and are written in the past tense. A rejected command produces no event.
* **The write model** checks commands against the current aggregate state. The event is appended first (with `send().join()`), and only then is the in-memory state changed. In a real system with several writers you also need optimistic concurrency, so that only one writer can append version N+1. Kafka has no "append if offset is X". Typical answers: a single writer per key (route commands by key), or an event store such as EventStoreDB, or a DB plus an outbox, with Kafka used to distribute.
* **The read model** is a separate consumer group. It skips any `version <= current`, which makes it **idempotent** under redelivery and overlapping replays. It is **eventually consistent**: a read right after a write may not see that write yet (the test uses `await`).
* **Rebuild**: stop the container, delete the group's offsets (`Admin.deleteConsumerGroups`), clear the read model, and start again. With no committed offsets, `auto.offset.reset=earliest` replays everything.
  * Why not a runtime `seekToBeginning()`? The lab tried it first. With concurrency 3, a seek queued during a rebalance is **dropped** for partitions that moved to another consumer: `IllegalStateException: No current assignment for partition`. The rebuild then silently did nothing. Resetting the offsets doesn't depend on timing.
  * Production alternative: **blue/green projections**. A new group id (and a new table) builds next to the old one, and reads switch over once it has caught up.
* Retention: the event topic uses `retention.ms=-1`, which keeps events forever. A compacted topic would be wrong for this, because it would delete history. Long-lived aggregates use **snapshots** (the state at version N) and replay only the events after N.

Compare with the repo: `services/order-query/.../OrderProjector` is a CQRS read side. It has its own group (`order-query-projector`) and upserts into Elasticsearch by id, so it's idempotent.

## 5. Choreography saga

```
POST /saga/orders?sku=SKU-1&amount=50     → CONFIRMED
     order → ORDER_PLACED, inventory → STOCK_RESERVED, payment → PAYMENT_COMPLETED, order → ORDER_CONFIRMED
POST /saga/orders?sku=oos-1&amount=50     → CANCELLED (payment never involved)
     order → ORDER_PLACED, inventory → STOCK_REJECTED, order → ORDER_CANCELLED
POST /saga/orders?sku=SKU-2&amount=5000   → CANCELLED, reservation RELEASED
     ..., payment → PAYMENT_FAILED, inventory → STOCK_RELEASED (compensation), order → ORDER_CANCELLED
GET  /saga/orders/{id}                    → status, reservation, timeline
```

* Each participant is its own **consumer group** on one topic keyed by `orderId`, so every event for an order is in order. Each participant reacts only to the events it cares about.
* **Compensation** is a new forward action (`STOCK_RELEASED`), not a rollback. It must be **idempotent**: the lab uses `replace(id, RESERVED, RELEASED)`. It also must not fail for business reasons.
* No ACID across services. In between, the system is visibly "pending" (that is the trade-off in ACD without the I). Counter-measures: semantic locks (a `PENDING` status), commutative updates, and re-reading values before acting on them.
* Each participant's "update my DB + publish my event" must be atomic. Use the **outbox** (Phase 6), or the lab's event-first approach with an idempotent consumer.

### Choreography vs orchestration

| | Choreography (this lab) | Orchestration (repo: `order-service` `OrderSagaOrchestrator` → `payment.commands` / `payment.replies`) |
|---|---|---|
| Control | Spread across services; each reacts to events | A central orchestrator sends commands and waits for replies |
| Coupling | Services know event types, not each other | Participants know only their commands; the orchestrator knows the flow |
| Visibility | The flow only exists across the code; needs tracing or a timeline | The flow is in one place, as a state machine you can query |
| Changes | Adding a step can touch several services | Change the orchestrator |
| Risk | Cyclic dependencies; hard to tell when it's done | The orchestrator becomes a "god service" and a single point of failure (keep it stateless + persisted) |
| Good for | 2–4 steps, simple flows | Many steps, branches, timeouts, human steps (or use Temporal or Camunda) |

---

## Curl experiments

```bash
B=http://localhost:8120/kafka/patterns
curl "$B/price?sku=ABC&qty=3"
curl -i "$B/price?sku=slow-ABC"                               # 504 after 3 s
curl -X PUT -H 'Content-Type: text/plain' -d gold "$B/profiles/c1"
curl -X PUT -H 'Content-Type: text/plain' -d platinum "$B/profiles/c1"
curl -X PUT -H 'Content-Type: text/plain' -d x "$B/profiles/c2"; curl -X DELETE "$B/profiles/c2"
curl "$B/profiles"; curl "$B/profiles/inspect"              # repeat after ~30 s to see compaction
curl -X POST "$B/ordering?keys=6&perKey=40&mode=sync"
curl -X POST "$B/ordering?keys=6&perKey=40&mode=async"      # violations > 0
curl -X POST "$B/accounts/a1/open"; curl -X POST "$B/accounts/a1/deposit?amount=100"
curl -X POST "$B/accounts/a1/withdraw?amount=30"; curl -i -X POST "$B/accounts/a1/withdraw?amount=500"   # 409
curl "$B/accounts/a1"; curl -X POST "$B/accounts/projection/rebuild"; curl "$B/accounts/a1"
curl -X POST "$B/saga/orders?sku=SKU-2&amount=5000"         # → orderId, then:
curl "$B/saga/orders/<orderId>"
```

Kafka UI (http://localhost:8085): open `lab.patterns.price-requests` and look at the `kafka_replyTopic` / `kafka_correlationId` headers. On `lab.patterns.saga`, filter by key to see one order's full event story.

---

## Interview answers

**Q: How do you do request-reply with Kafka, and should you?**
Use a `ReplyingKafkaTemplate`: it sets reply-topic and correlation-id headers, the server answers with `@SendTo`, and the client matches the reply to the request by correlation id, with a timeout. The difficulty is routing replies when you run several client instances: use a group per instance, a fixed reply partition, or a reply topic per instance. I use it when the request should be durable or buffered, or when Kafka is the only transport. Otherwise synchronous HTTP is simpler, and asynchronous events with no reply are better.

**Q: What is log compaction and when do you use it?**
A cleanup policy that keeps at least the last value per key, instead of deleting by time. A null value is a tombstone; it removes the key after `delete.retention.ms`. Only closed segments are compacted, and only once the dirty ratio is high enough. So you will see duplicates, and consumers must handle them by key. It's used for state: changelogs, CDC, config, `__consumer_offsets`, and cache bootstrap. It isn't for event histories.

**Q: How does Kafka guarantee ordering?**
Only within a partition. Same key gives the same partition, which gives per-key order. On the producer, idempotence keeps order even with retries and up to 5 in-flight batches. Order is broken by: adding partitions, async or parallel processing inside the consumer, non-blocking retry topics, and using inconsistent keys. If you need global order, use one partition, which limits throughput.

**Q: Explain event sourcing with Kafka. Is Kafka an event store?**
State is derived from an append-only log of facts. Commands are checked and then become events, and projections build read models. Kafka works well as the log and for distributing events: replay, retention forever, partitioned by aggregate. It's weak as a primary event store, because there's no per-key "append if version = N" (optimistic concurrency) and no efficient "load events of aggregate X". Common setup: an event store or database with an outbox for writes, and Kafka for distribution and projections.

**Q: How do you rebuild a read model?**
Make projections idempotent (version check or upsert). Then either reset the group's offsets (with the projector stopped) and replay, or build a new projection under a new group id next to the old one and switch reads over (blue/green). Don't use a runtime seek during rebalances, because it can be lost.

**Q: Choreography vs orchestration saga?**
Choreography: services react to each other's events, so there is no central brain. It suits short flows, but the flow can't be seen in one place. Orchestration: a coordinator sends commands and holds the state machine, which makes it easier to understand, add timeouts and change. Either way, every step is a local transaction plus an event (outbox), every compensation is idempotent, and in between the system is visibly "pending".

## Rapid fire

| Q | A |
|---|---|
| Header that says where to reply? | `kafka_replyTopic` (`KafkaHeaders.REPLY_TOPIC`); match with `kafka_correlationId` |
| Reply timeout exception | `KafkaReplyTimeoutException` |
| Scatter-gather in Spring Kafka | `AggregatingReplyingKafkaTemplate` |
| Tombstone | key + null value |
| Is the active segment compacted? | No |
| What controls how soon compaction runs | `min.cleanable.dirty.ratio`, `segment.ms`/`segment.bytes`, `min/max.compaction.lag.ms` |
| How long tombstones are kept | `delete.retention.ms` (default 1 day) |
| Does compaction change offsets? | No; it leaves gaps |
| Ordering scope | Per partition |
| Max in-flight that keeps order with idempotence | ≤ 5 |
| Adding partitions to a keyed topic | Remaps keys, which breaks per-key order across the change |
| Global order | Only with 1 partition |
| Event naming | Past tense: `FundsWithdrawn` |
| Rejected command | Produces no event; error to caller (409) |
| Read model consistency | Eventual |
| Projection idempotency | Skip `version ≤ current`, or upsert by id |
| Retention for an event-sourced topic | `retention.ms=-1` (not compaction) |
| Compensation must be | Idempotent and never business-fail |
| Saga isolation | None (ACD); use semantic locks / pending states |
| Atomic "DB + publish" | Outbox (or CDC with Debezium) |
| Partition key for a saga topic | The saga/order id |

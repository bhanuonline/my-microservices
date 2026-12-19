# Phase 8: Kafka Streams

Code: `services/kafka-lab/src/main/java/com/example/kafkalab/streams/`

| File | What it shows |
|------|---------------|
| `LabTopology.java` | The whole topology as a plain class, with no Spring, so it can be tested: stateless ops, joins, aggregation, windowing and suppress |
| `DedupeProcessor.java` | **Processor API**: a `FixedKeyProcessor` with a state store and a stream-time punctuator |
| `StreamsModel.java` | JSON records: Order, Payment, Customer, Product, EnrichedOrder, CustomerTotals, PaidOrder |
| `StreamsLabConfig.java` | `@EnableKafkaStreams`, the `defaultKafkaStreamsConfig` bean, the uncaught-exception handler, the state listener and the topics |
| `StreamsQueryService.java` | **Interactive queries**: key-value, window and global stores, plus `queryMetadataForKey` |
| `StreamsStateTracker.java` / `StreamsOutputLog.java` | Lifecycle transitions, and a plain consumer on the output topics |
| `StreamsController.java` | `/kafka/streams/**` |

Tests:
* `LabTopologyTest`: 9 tests with **`TopologyTestDriver`**. There's no broker and timestamps are chosen by the test, so the results are deterministic.
* `StreamsIntegrationTest`: 3 tests that run the real Spring-managed `KafkaStreams` against the embedded broker.

At the end of Phase 8 the whole suite had 58 tests, and they passed on 2 runs in a row (current total: [12-cheatsheet.md](12-cheatsheet.md#test-suite)).

---

## 1. What Kafka Streams is

A **library**, not a cluster: you run it inside your own app (here, the Spring Boot app). It reads topics, processes them and writes topics. Scaling means starting more instances with the same `application.id`. Underneath it's a consumer group: partitions are spread across instances and threads, so **max parallelism = number of input partitions**.

| Concept | Meaning |
|---|---|
| `application.id` | Consumer group id + prefix of internal topics + state sub-directory |
| Topology | A DAG of processors. It splits into **sub-topologies** wherever there is a repartition topic |
| Task | One sub-topology × one partition. The unit of parallelism, and it owns its state stores |
| Stream thread | Runs N tasks (`num.stream.threads`; 2 here) |
| State store | Local RocksDB (or in-memory), **backed by a compacted `-changelog` topic** |
| Repartition topic | `<app>-<name>-repartition`, written whenever the key changes before a key-based operation |
| Stream time | The highest record timestamp seen by a task. It drives windows, grace, suppress and punctuators |

`GET /kafka/streams/topology` prints `Topology#describe()`: sub-topologies, sources, processors, stores and sinks. `GET /kafka/streams/state` shows threads with their tasks and partitions.

## 2. The lab topology

```
lab.streams.orders (key orderId)
   │ processValues(DedupeProcessor, store order-dedupe)            Processor API
   │ split ─► invalid ─► lab.streams.orders.invalid
   ▼ valid
   ├─ filter(amount ≥ 500).mapValues ─► lab.streams.orders.large  stateless
   ├─ join(payments, ±5 min, grace 30 s) ─► lab.streams.orders.paid    KStream–KStream
   └─ leftJoin(products GlobalKTable)                               no co-partitioning
        selectKey(customerId) → (repartition)                       key change
        leftJoin(customers KTable)                                  KStream–KTable
        ─► lab.streams.orders.enriched
        ├─ groupByKey.aggregate ─► store customer-totals ─► lab.streams.customer-totals
        └─ groupBy(category) → (repartition) .windowedBy(1 min, grace 10 s).count
             ─► store category-counts ─► suppress(untilWindowCloses) ─► lab.streams.category-counts
```

## 3. Stateless operations

`filter`, `mapValues`, `map`, `flatMap`, `selectKey`, `peek`, `split().branch()`, `merge`, `to`.

* **`mapValues` vs `map`**: `map` *may* change the key, so Streams marks the stream "repartition required". The next key-based operation (join, groupByKey) then adds a repartition topic. Prefer `mapValues` / `processValues` whenever the key doesn't change. That's why the dedupe is a `FixedKeyProcessor`.
* `split()` replaced the deprecated `branch()`. Each record goes to the **first** branch it matches, and `defaultBranch` catches the rest.

## 4. KStream vs KTable vs GlobalKTable

| | KStream | KTable | GlobalKTable |
|---|---|---|---|
| Semantics | Every record is an event (insert) | Changelog: latest value per key (upsert); `null` = delete | Same as a KTable |
| Data per instance | Its partitions | Its partitions | **All** partitions (full copy) |
| Join needs co-partitioning | (stream-stream) yes | yes | **no**, and you can join on any field (key mapper) |
| Backed by | – | Its input topic (source table) or a changelog | Its input topic |
| Use for | Facts / events | Entity state, aggregates | Small reference data (products, countries) |

## 5. Joins

| Join | Windowed? | Lab | Notes |
|---|---|---|---|
| KStream–KStream | **Yes** (`JoinWindows`) | order ⋈ payment within ±5 min | Both sides are buffered in window stores. A payment 6 min later → no result (tested). Since 3.1, `leftJoin`/`outerJoin` emit the unmatched record only after the window closes, so there are no early spurious results |
| KStream–KTable | No | order ⋈ customer | Looks up the table **as it is now**; **not retroactive**: a later table update doesn't re-emit old orders (tested: GOLD → PLATINUM). Only the stream side triggers output |
| KStream–GlobalKTable | No | order ⋈ product by `productId` | No co-partitioning or repartition. Every instance stores the whole table |
| KTable–KTable | No | – | Output updates when either side changes. A foreign-key join is possible (`KTable#join(other, fkExtractor, …)`) |

**Co-partitioning** (needed for KStream-KStream, KStream-KTable and KTable-KTable joins): both sides must have the **same key, the same partition count and the same partitioner**. Streams checks the partition counts at startup and fails if they differ. After `selectKey`, Streams creates a repartition topic with the right size automatically.

## 6. Stateful: aggregations and state stores

* `groupByKey()` (no repartition, if the key didn't change) vs `groupBy(...)` (always a repartition).
* `count`, `reduce`, `aggregate(initializer, aggregator, Materialized)`. The result is a **KTable**, backed by a **state store**: RocksDB plus a changelog topic.
* **Fault tolerance**: after a crash or a move to another instance, the store is **restored by replaying its changelog**. That can take minutes for big stores. Mitigations: `num.standby.replicas` (warm copies on other instances), and a stable `state.dir` so restarts only replay what's missing. The lab uses a random temp dir per start (because of tests), so it restores every time.
* **Record cache**: with the default 10 MB `statestore.cache.max.bytes`, KTable updates to the same key are merged until commit, so downstream sees fewer updates. The lab sets it to 0 so every update is visible; the test expects 2 totals records for 2 orders.
* `commit.interval.ms`: 30 s by default (at-least-once), 100 ms with EOS. The lab uses 100 ms.

## 7. Windowing

| Window | Lab | Use |
|---|---|---|
| Tumbling `TimeWindows.ofSizeAndGrace(1m, 10s)` | orders per category per minute | Fixed, non-overlapping |
| Hopping `.advanceBy(...)` | – | Overlapping ("last 5 min, every 1 min") |
| Sliding `SlidingWindows` | – | Records within X of each other |
| Session `SessionWindows.ofInactivityGapAndGrace` | – | Activity bursts per user |

* Windows are based on **event time** (the record timestamp), and **stream time** only moves forward with new records.
* **Grace**: late records are still accepted until `window end + grace`. After that they're dropped (tested: o5 at +50 s arriving after a +65 s record is counted; o7 arriving after the window closed is not).
* **`suppress(untilWindowCloses)`**: emit **one final** result per window instead of every update. Output only appears once stream time ≥ end + grace (tested). The trade-off is latency, plus memory for the buffer (`BufferConfig.unbounded()` or bounded with `shutDownWhenFull` or `emitEarlyWhenFull`).
* The window store keeps closed windows for `withRetention(1h)`, so `GET /categories/{c}/counts` can show both the current window (not yet suppressed) and history.

## 8. Processor API (`DedupeProcessor`)

* For things the DSL can't express: custom state logic, TTL, punctuation, looking back at your own history.
* `FixedKeyProcessor` + `processValues` keeps the key, so there's no repartition. `Processor` + `process` may change it.
* `context.getStateStore(name)`; the store is added with `builder.addStateStore(Stores.keyValueStoreBuilder(...))` and connected by name.
* `context.schedule(interval, STREAM_TIME | WALL_CLOCK_TIME, punctuator)`. Stream time doesn't advance on an idle partition; wall-clock time does.
* Dedupe needs the input **keyed by the dedupe id**, because state is per task (partition). Tested: duplicate within 10 min → dropped; same id after the TTL → accepted.

## 9. Interactive queries

```
GET /kafka/streams/customers/c1/totals   → {"totals":{orders,totalSpend,tier}, "partition":1, "activeHost":"localhost:8120"}
GET /kafka/streams/customers/totals      → whole store (iterate + CLOSE the iterator)
GET /kafka/streams/categories/books/counts?minutes=10
GET /kafka/streams/customers/c1          → KTable source store
GET /kafka/streams/products/p-book       → GlobalKTable store
```

* `streams.store(StoreQueryParameters.fromNameAndType(name, QueryableStoreTypes.keyValueStore()))` gives a **read-only** view of the **local** store.
* With several instances, each holds only its partitions. Set `application.server=host:port`. Then `queryMetadataForKey(store, key, serializer)` returns the instance that holds the key (`activeHost`, plus standby hosts), and you forward the HTTP call to it. Use `metadataForAllStreamsClients()` for fan-out queries.
* While rebalancing or restoring, you get `InvalidStateStoreException` → the lab returns **503**; the client retries. `StoreQueryParameters.enableStaleStores()` lets you read from standbys and restoring stores.
* This is CQRS without a database: the read model is the state store.

## 10. Errors and guarantees

| Where | Setting / handler | Lab |
|---|---|---|
| Deserialization (poison pill) | `default.deserialization.exception.handler`: `LogAndFail` (default) / `LogAndContinue` / custom (e.g. send to a DLQ) | LogAndContinue (tested: `{oops` skipped, app stays RUNNING) |
| Production (sink write) | `default.production.exception.handler` | default (fail) |
| Processing (your code throws) | Not caught by Streams → `StreamsUncaughtExceptionHandler`: `REPLACE_THREAD` / `SHUTDOWN_CLIENT` / `SHUTDOWN_APPLICATION` | REPLACE_THREAD (note: a record that always fails will fail forever → catch inside the processor and route to a DLQ topic) |
| Guarantee | `processing.guarantee=at_least_once` (default) or **`exactly_once_v2`** | at_least_once (property `kafka-lab.streams.processing-guarantee`) |

`exactly_once_v2` puts consume → state-store update → produce → offset commit into **one Kafka transaction** per task (Phase 6). It needs brokers ≥ 2.5, and RF 3 / min ISR 2 for `__transaction_state` in production. Cost: higher latency (commit 100 ms) and a little throughput.

Spring (`StreamsBuilderFactoryBean`): starts and stops `KafkaStreams` with the context, and exposes `getKafkaStreams()` and `getTopology()`. `StreamsBuilderFactoryBeanConfigurer` sets the handlers and the state listener. Boot backs off from its own config because we define `defaultKafkaStreamsConfig`.

## 11. Testing

| Tool | Speed | Covers |
|---|---|---|
| **`TopologyTestDriver`** (`kafka-streams-test-utils`) | ms, no broker | Topology logic, timestamps you control (windows, grace, suppress, join windows, punctuators), store contents (`getKeyValueStore`, `getWindowStore`) |
| Embedded broker / Testcontainers | seconds | Config, serdes on a real wire, internal topic creation, rebalancing, IQ, Spring wiring |

TTD processes each record synchronously when you call `pipeInput`, so there's no `await`. It doesn't simulate multiple partitions or rebalances; caching is flushed per record. The lab tests run topology logic with TTD and wiring with the embedded broker.

---

## Curl experiments

```bash
B=http://localhost:8120/kafka/streams
curl -X POST $B/seed
curl $B/outputs | jq                       # enriched, large, paid, totals...
curl $B/customers/c1/totals                # IQ + which host/partition
curl $B/customers/totals
curl "$B/categories/books/counts?minutes=10"
curl -X POST -H 'Content-Type: application/json' $B/customers -d '{"customerId":"c1","name":"Asha","tier":"PLATINUM"}'
curl -X POST -H 'Content-Type: application/json' "$B/orders?copies=3" \
     -d '{"customerId":"c1","productId":"p-book","quantity":1,"amount":45}'   # dedupe: counted once, tier now PLATINUM
curl -X POST -H 'Content-Type: text/plain' $B/orders/raw -d '{oops'          # skipped; app stays RUNNING
curl $B/state | jq; curl $B/topology
# wait > 70 s, then: final per-minute counts appear in lab.streams.category-counts
```

In Kafka UI, look at the internal topics `kafka-lab-streams-*-repartition` and `*-changelog`, and at the consumer group `kafka-lab-streams`.

---

## Interview answers

**Q: Kafka Streams vs a plain consumer/producer vs Flink/Spark?**
Streams is a library inside your service: it handles partition assignment, local fault-tolerant state, joins, windows, exactly-once and interactive queries, with no extra cluster. Plain clients are enough for stateless "consume, call, produce". Flink is a separate cluster with richer event-time features, very large state and many sources and sinks. Choose it for big, cross-system analytics. Streams fits best when the processing is Kafka in, Kafka out, run as microservices.

**Q: KStream vs KTable vs GlobalKTable?**
A stream is a sequence of facts. A table holds the latest value per key, with null meaning delete, and is partitioned. A GlobalKTable is fully copied to every instance, so it doesn't need co-partitioning and can be joined on a foreign key. Use it for small reference data only.

**Q: What is co-partitioning and when is a repartition topic created?**
For joins, both sides must have the same key, partition count and partitioner, so matching keys are in the same task. When the key is changed (`selectKey`, `map`, `groupBy`) before a key-based operation, Streams writes to an internal `-repartition` topic, which means an extra network hop and storage. Use `mapValues` and `groupByKey` when you can.

**Q: How is state fault tolerant?**
Every store has a compacted changelog topic. On failover, the new owner replays the changelog to rebuild the store. Standby replicas keep warm copies; a persistent `state.dir` avoids full restores on restart. With EOS, the store updates, outputs and offsets are committed together.

**Q: Explain windowing, grace and suppress.**
Windows group records by event time: tumbling, hopping, sliding or session. Stream time advances only with records. Records that arrive late but within the grace period still count; after end + grace, they are dropped. By default every update to a window is emitted. `suppress(untilWindowCloses)` emits one final result per window, at the cost of latency and buffer memory.

**Q: What are interactive queries and how do they work with multiple instances?**
Reading the app's local state stores directly, for example from a REST endpoint. Each instance holds only its partitions. With `application.server` set, `queryMetadataForKey` tells you which host holds the key, and you forward the request there. During a rebalance you get `InvalidStateStoreException`, so retry.

**Q: How do you handle errors in Streams?**
Deserialization: a deserialization exception handler, LogAndContinue or a DLQ. Production: a production exception handler. Processing exceptions: catch them in your code and route to a DLQ topic. Otherwise the uncaught handler decides whether to replace the thread or shut down. A record that always fails will kill a replaced thread again.

**Q: How do you test a Streams app?**
`TopologyTestDriver` for logic, with piped records, controlled timestamps and assertions on output topics and stores. Then a few integration tests with an embedded broker or Testcontainers for configuration, serdes and interactive queries.

## Rapid fire

| Q | A |
|---|---|
| Max parallelism | Number of input partitions (tasks) |
| `application.id` is used for | Group id, internal topic prefix, state dir |
| Default state store | RocksDB + changelog topic |
| `mapValues` vs `map` | `map` can change the key, which triggers a repartition |
| Repartition topic suffix | `-repartition` |
| Changelog topic cleanup policy | compact (windowed: compact,delete) |
| Is a KStream–KTable join retroactive? | No; the stream side triggers it |
| Join that doesn't need co-partitioning | KStream–GlobalKTable |
| Windowed join type | KStream–KStream |
| Late record after grace | Dropped (metric `dropped-records`) |
| Emit only the final window result | `suppress(untilWindowCloses(...))` |
| Stream time advances when | A record with a higher timestamp arrives |
| Punctuation types | STREAM_TIME, WALL_CLOCK_TIME |
| Keep the key in the Processor API | `FixedKeyProcessor` + `processValues` |
| EOS setting | `processing.guarantee=exactly_once_v2` |
| Default deserialization handler | `LogAndFailExceptionHandler` |
| Thread died → | `StreamsUncaughtExceptionHandler` (REPLACE_THREAD / SHUTDOWN_CLIENT / SHUTDOWN_APPLICATION) |
| IQ during rebalance | `InvalidStateStoreException` |
| Find the instance for a key | `queryMetadataForKey` + `application.server` |
| Warm failover | `num.standby.replicas` |
| Fewer downstream KTable updates | Record cache (`statestore.cache.max.bytes`) + commit interval |
| Test without a broker | `TopologyTestDriver` |
| Spring entry point | `@EnableKafkaStreams` → `StreamsBuilderFactoryBean` |

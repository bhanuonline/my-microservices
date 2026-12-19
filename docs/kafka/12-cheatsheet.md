# Phase 12: Cheat-sheet, Postman and the final state

This page is for revision: one place with every phase's essentials, key configs and their defaults, what the common exceptions mean, and the 30 questions you are most likely to be asked. Each answer links to the phase doc that explains it in depth.

## Docs index

| # | Doc | Read it for |
|---|---|---|
| 1 | [01-basics.md](01-basics.md) | Topics, partitions, offsets, `KafkaAdmin`/`NewTopic`, `KafkaTemplate`, `@KafkaListener` |
| 2 | [02-producer.md](02-producer.md) | Keys and partitioning, sync vs async, acks/retries/idempotence, batching and compression, headers, interceptors |
| 3 | [03-consumer.md](03-consumer.md) | Groups, rebalancing, commit modes, seek/replay, batch, pause/resume, filtering |
| 4 | [04-serialization.md](04-serialization.md) | JSON with type headers, sealed hierarchies, poison pills, Avro and Schema Registry (concept) |
| 5 | [05-error-handling.md](05-error-handling.md) | `DefaultErrorHandler`, back-off, retryable vs fatal, DLT, `@RetryableTopic`, replay, idempotent consumer |
| 6 | [06-transactions.md](06-transactions.md) | Delivery semantics, transactions, `read_committed`, consume-process-produce, outbox |
| 7 | [07-patterns.md](07-patterns.md) | Request-reply, compaction, ordering, event sourcing/CQRS, saga |
| 8 | [08-kafka-streams.md](08-kafka-streams.md) | KStream/KTable, joins, windows, dedupe, interactive queries, EOS |
| 9 | [09-admin-ops.md](09-admin-ops.md) | Admin API, lag, metrics, tracing, health |
| 10 | [10-security.md](10-security.md) | SASL/SCRAM, TLS/mTLS, ACLs, the JDK 23+ SASL problem |
| 11 | [11-testing.md](11-testing.md) | Mocks, `TopologyTestDriver`, `@EmbeddedKafka`, secured test kit, Testcontainers |
| 12 | this page | Revision, Postman, final test status |

Older notes in this folder (`kafka.md`, `producer.md`, `consumer.md`, the `*.html` explainers …) predate the lab and stay as background reading.

---

## Postman

Files: `services/kafka-lab/postman/` (see the README there).

* **137 requests** in folders `0. Health & API docs` and `1. Basics` … `10. Security`, using the example values from the phase docs.
* Every request checks its expected status. Some deliberately expect errors: 400 for an invalid producer config, 409 for an overdraw, 504 for a request-reply timeout.
* Values are passed from request to request: `{{txRun}}`, `{{sagaOrderId}}`, `{{brokerId}}`, timestamps. Run a folder top to bottom in the Collection Runner.
* Folder 10 needs `kafka-secure-compose.yml` and profile `secure`. On the plain broker, its ACL calls answer 409 "no authorizer" (accepted as expected).

Two tests keep it honest, with no Postman or Node needed:

| Test | Checks |
|---|---|
| `PostmanCoverageTest` | Every endpoint in the live `/v3/api-docs` has a request in the collection. Add a controller method without a Postman request and the build fails |
| `PostmanCollectionRunTest` | Starts the app on a random port with an embedded broker and sends **all 137 requests in order**, following the captured variables. Every one must return its expected status |

What they found when first run:
* The transactional ACL grant returned **500** (NullPointerException) when `topic` was missing. All grant and deny endpoints now return **400** with "*field* is required".
* **Swagger showed wrong schemas**: springdoc names schemas by simple class name, so three different `SendRequest` records (basic, producer, errors) and several `Result`/`Event`/`Snapshot` records were merged into one. Each now has `@Schema(name = "…")`.
* A broker's id is environment-specific: 1 in `kafka-compose.yml`, 0 in the embedded broker. The collection now reads it from `GET /kafka/ops/cluster`.

---

## One screen per phase

**Basics.** A topic is a set of partitions. A partition is an ordered, append-only log; an offset is a position in it. Order is guaranteed only *within* a partition. Replication factor = copies; the leader serves reads and writes; ISR = the replicas that have caught up. A consumer group shares partitions: one partition belongs to at most one member, so members beyond the partition count sit idle.

**Producer.** Partition = `hash(key) % partitions`; no key means the sticky partitioner. `acks=all` + `min.insync.replicas=2` + RF 3 → no data loss when one broker fails. Idempotence (the default since 3.0) removes duplicates caused by retries within a session. `linger.ms` and `batch.size` trade latency for throughput; compression is per batch (zstd or lz4). `send()` is async, and `.get()` makes it sync.

**Consumer.** Poll loop. The group coordinator assigns partitions; a rebalance happens on join, leave, a missed session timeout, or exceeding `max.poll.interval.ms`. Commit after processing gives at-least-once. With the cooperative-sticky assignor, a rebalance only moves the partitions it has to. Static membership (`group.instance.id`) survives rolling restarts. Seek with `seekToBeginning`, `seek(offset)` or `offsetsForTimes`.

**Serialization.** Producer and consumer must agree on the format. Spring's JSON type headers, or `@JsonTypeInfo` for sealed hierarchies. `ErrorHandlingDeserializer` turns poison pills into handled errors instead of an endless loop. Contract evolution belongs to Avro or Protobuf with a Schema Registry and `BACKWARD` compatibility.

**Error handling.** `DefaultErrorHandler` = retry in place with back-off, then the recoverer sends to the DLT. Exceptions that won't succeed on retry are marked not retryable. `@RetryableTopic` = non-blocking retries through retry topics; it gives up ordering. Replay the DLT after the fix. Consumers must be idempotent (dedupe by event id), because at-least-once *will* deliver duplicates.

**Transactions.** A `transactional.id` gives atomic writes across partitions and fences zombie producers. Consumers with `read_committed` never see aborted data. Consume-process-produce with `sendOffsetsToTransaction` = exactly-once *inside Kafka*. Side effects outside Kafka (DB, HTTP) still need the outbox pattern or idempotency.

**Patterns.** Request-reply with a correlation id and a reply topic (use it sparingly). Compaction keeps the latest value per key, and a tombstone deletes the key → good for table-like topics. Ordering: one key per entity, and with retries enabled set `max.in.flight ≤ 5` plus idempotence. Event sourcing: the log is the truth and projections can be rebuilt. Choreography saga: services react to events, and compensations undo earlier steps.

**Streams.** A KStream is the event stream; a KTable is the latest value per key (changelog); a GlobalKTable is fully replicated on each instance. Joins need co-partitioned inputs. Windows use event time with a grace period; `suppress` emits only final results. State lives in RocksDB and is backed by changelog topics. Interactive queries plus `application.server` route to the instance that owns a key. EOS v2 is `processing.guarantee=exactly_once_v2`.

**Admin & ops.** The Admin API manages topics, configs, partitions, groups, offsets and ACLs. Lag = log end offset − committed offset; alert on lag *growth*, not on its absolute value. Expose Micrometer metrics and observation (tracing headers flow through Kafka), and health checks that tell readiness apart from liveness.

**Security.** TLS for encryption; SASL (SCRAM, OAUTHBEARER) or mTLS for authentication; ACLs for authorization (DENY wins, super users bypass them, prefixed ACLs follow naming conventions). Least privilege, ACLs as code, secrets in a vault.

**Testing.** Pure unit tests, then mock clients, `TopologyTestDriver`, `@EmbeddedKafka`, the secured test kit, and finally Testcontainers. Most tests belong at the bottom of that list. Wait for partition assignment and use Awaitility instead of sleeping.

---

## Configs worth knowing (Kafka 3.6 defaults)

**Producer**

| Config | Default | Note |
|---|---|---|
| `acks` | `all` (since 3.0) | `0` = fire and forget, `1` = leader only |
| `enable.idempotence` | `true` (since 3.0) | Needs `acks=all`, `retries>0`, `max.in.flight ≤ 5` (tested: 400 otherwise) |
| `retries` | `2147483647` | Bounded in practice by `delivery.timeout.ms` |
| `delivery.timeout.ms` | `120000` | Total time for a send, retries included. After a *caller* timeout the record may still arrive |
| `request.timeout.ms` | `30000` | Per request |
| `max.block.ms` | `60000` | How long `send()` may block on metadata or a full buffer |
| `linger.ms` | `0` (`5` in 4.0) | Wait to fill batches |
| `batch.size` | `16384` | Bytes per partition batch |
| `buffer.memory` | `33554432` | Total unsent bytes |
| `compression.type` | `none` | `zstd`/`lz4` in production |
| `max.in.flight.requests.per.connection` | `5` | |
| `transaction.timeout.ms` | `60000` | ≤ the broker's `transaction.max.timeout.ms` (15 min) |

**Consumer**

| Config | Default | Note |
|---|---|---|
| `auto.offset.reset` | `latest` | Only applies when the group has no committed offset. The lab uses `earliest` |
| `enable.auto.commit` | `true` | Spring's container sets `false` unless configured, and commits itself (`AckMode.BATCH`) |
| `max.poll.records` | `500` | |
| `max.poll.interval.ms` | `300000` | Exceed it → the member is kicked out and the group rebalances |
| `session.timeout.ms` | `45000` (since 3.0) | Heartbeat-based liveness |
| `heartbeat.interval.ms` | `3000` | ≈ 1/3 of the session timeout |
| `isolation.level` | `read_uncommitted` | `read_committed` for transactional producers |
| `partition.assignment.strategy` | `[Range, CooperativeSticky]` | Remove `Range` to finish the move to cooperative rebalancing |
| `group.instance.id` | none | Static membership |
| `fetch.min.bytes` / `fetch.max.wait.ms` | `1` / `500` | Throughput vs latency |

**Broker / topic**

| Config | Default | Note |
|---|---|---|
| `retention.ms` | 7 days | `-1` = forever |
| `cleanup.policy` | `delete` | `compact` for tables, or `compact,delete` |
| `min.insync.replicas` | `1` | Set 2 with RF 3 |
| `unclean.leader.election.enable` | `false` | `true` = availability over durability |
| `default.replication.factor` / `num.partitions` | `1` / `1` | Set both explicitly per topic |
| `message.max.bytes` | ≈1 MB | Must match the producer's `max.request.size` and the consumer's `max.partition.fetch.bytes` |
| `auto.create.topics.enable` | `true` | Turn it off in production |
| `offsets.retention.minutes` | 7 days | After that an idle group's offsets are gone, and `auto.offset.reset` applies |

---

## Exceptions: what they mean

| Exception | Meaning | What to do |
|---|---|---|
| `TimeoutException` (send) | No ack in time: broker down or slow, or metadata unavailable | The outcome is *unknown*. Retry idempotently ([11](11-testing.md)) |
| `RecordTooLargeException` | Larger than `max.request.size` or `message.max.bytes` | Compress, split, or use claim-check |
| `NotEnoughReplicasException` | ISR < `min.insync.replicas` with `acks=all` | Durability wins: the write is refused |
| `SerializationException` | Thrown by `send()` itself, not through the future | Fix the data or the code ([11](11-testing.md)) |
| `ConfigException` | Inconsistent client configs (for example idempotence with `acks=1`) | Fix the config ([2](02-producer.md)) |
| `CommitFailedException` | Commit after the group rebalanced | Process faster or lower `max.poll.records` ([3](03-consumer.md)) |
| `RebalanceInProgressException` | Commit during a rebalance | Retried by Spring |
| `NoOffsetForPartitionException` | `auto.offset.reset=none` and no committed offset | Intended guard ([3](03-consumer.md)) |
| `DeserializationException` | Poison pill wrapped by `ErrorHandlingDeserializer` | Goes to the DLT and is logged ([4](04-serialization.md)) |
| `ListenerExecutionFailedException` | The listener threw | The error handler decides between retry and DLT ([5](05-error-handling.md)) |
| `ProducerFencedException` | A newer instance has the same `transactional.id` | Close this producer; it's a zombie ([6](06-transactions.md)) |
| `InvalidPidMappingException` / `TransactionAbortedException` | The transaction state expired or was aborted | Restart the transaction |
| `GroupNotEmptyException` | Changing offsets of a group that has active members | Stop the consumers first ([9](09-admin-ops.md)) |
| `UnknownTopicOrPartitionException` | Metadata not propagated yet, or a typo | Wait for metadata ([9](09-admin-ops.md)) |
| `SaslAuthenticationException` / `SslAuthenticationException` | Wrong credentials, or the certificate isn't trusted | [10](10-security.md) |
| `TopicAuthorizationException` / `GroupAuthorizationException` | Missing ACL (a consumer needs a **group** ACL too) | [10](10-security.md) |
| `SecurityDisabledException` | ACL API called on a broker without an authorizer | [10](10-security.md) |
| `UnsupportedOperationException: getSubject is not supported` | kafka-clients ≤ 3.8 with SASL on JDK 23+ | Upgrade the clients, or use the lab's callback handler ([10](10-security.md)) |

---

## Top 30 interview questions

| # | Question | One-line answer | Deep dive |
|---|---|---|---|
| 1 | How does Kafka guarantee ordering? | Per partition only; same key → same partition | [2](02-producer.md), [7](07-patterns.md) |
| 2 | More consumers than partitions? | The extras sit idle; partitions cap parallelism | [3](03-consumer.md) |
| 3 | What triggers a rebalance? | Join or leave, session timeout, `max.poll.interval.ms` exceeded, subscription change | [3](03-consumer.md) |
| 4 | Eager vs cooperative rebalancing? | Eager revokes everything; cooperative only moves what must move | [3](03-consumer.md) |
| 5 | How do you avoid losing messages? | `acks=all`, RF 3, `min.insync.replicas=2`, idempotent producer, commit after processing | [2](02-producer.md) |
| 6 | How do you avoid duplicates? | Idempotent producer + idempotent consumer, or transactions inside Kafka | [5](05-error-handling.md), [6](06-transactions.md) |
| 7 | Is exactly-once real? | Yes, for read-process-write inside Kafka. External side effects need idempotency or an outbox | [6](06-transactions.md) |
| 8 | What does `read_committed` do? | Hides aborted records and waits for the transaction to complete | [6](06-transactions.md) |
| 9 | What is a zombie producer? | An old instance with the same `transactional.id`; it's fenced by the epoch | [6](06-transactions.md) |
| 10 | Poison pill? | A record that can't be deserialized; use `ErrorHandlingDeserializer` → DLT | [4](04-serialization.md) |
| 11 | Retry strategies? | Blocking back-off (keeps order) vs retry topics (non-blocking, loses order) → DLT | [5](05-error-handling.md) |
| 12 | What goes in the DLT and what next? | The record plus exception headers; fix, then replay | [5](05-error-handling.md) |
| 13 | Commit modes? | Auto, batch, record, manual (ack or nack); commit after processing | [3](03-consumer.md) |
| 14 | Replaying from a point in time? | `offsetsForTimes` + seek, or reset the group's offsets with consumers stopped | [3](03-consumer.md), [9](09-admin-ops.md) |
| 15 | What is log compaction? | Keeps the latest value per key; tombstones delete; table semantics | [7](07-patterns.md) |
| 16 | How do you evolve message schemas? | A Schema Registry with `BACKWARD` compatibility, plus optional fields with defaults | [4](04-serialization.md) |
| 17 | KStream vs KTable vs GlobalKTable? | An event stream vs the latest value per key (partitioned) vs fully replicated | [8](08-kafka-streams.md) |
| 18 | Co-partitioning? | Joined inputs need the same key and partition count, or a repartition | [8](08-kafka-streams.md) |
| 19 | Windows and late data? | Event time plus a grace period; `suppress` emits final results | [8](08-kafka-streams.md) |
| 20 | Where does Streams keep state? | RocksDB plus a changelog topic; standby replicas speed up failover | [8](08-kafka-streams.md) |
| 21 | How do you monitor consumers? | Lag (log end − committed) and its trend, rebalance rate, processing time | [9](09-admin-ops.md) |
| 22 | Tracing through Kafka? | Context travels in record headers via observation-enabled templates and listeners | [9](09-admin-ops.md) |
| 23 | How do you secure Kafka? | TLS + SASL/mTLS + ACLs, least privilege, ACLs as code | [10](10-security.md) |
| 24 | ACLs a consumer needs? | Topic READ/DESCRIBE **and** group READ | [10](10-security.md) |
| 25 | How do you test Kafka code? | The pyramid: unit → mocks → `TopologyTestDriver` → embedded broker → Testcontainers | [11](11-testing.md) |
| 26 | Flaky Kafka tests? | Wait for assignment, `earliest`, unique keys, await instead of sleep | [11](11-testing.md) |
| 27 | Request-reply over Kafka? | Possible (reply topic + correlation id); prefer async events | [7](07-patterns.md) |
| 28 | Saga: choreography vs orchestration? | Event reactions vs a central coordinator; compensations either way | [7](07-patterns.md) |
| 29 | How many partitions? | Target throughput ÷ per-consumer throughput, with headroom; adding partitions later breaks key placement | [2](02-producer.md), [9](09-admin-ops.md) |
| 30 | Outbox pattern? | Write the event to a DB table in the same DB transaction, then relay (poll or CDC) to Kafka | [6](06-transactions.md) |

---

## Test suite

Final state of `services/kafka-lab` (Spring Boot 3.2.5, kafka-clients 3.6.2, Maven on JDK 27):

| Level | Classes | Tests |
|---|---|---|
| Pure unit | `CommandProcessorTest`, `VipPartitionerTest`, `KafkaSecurityConfigTest` | 14 |
| Mock clients | `BasicProducerMockTest`, `DltReplayerMockTest` | 5 |
| `TopologyTestDriver` | `LabTopologyTest` | 9 |
| `@EmbeddedKafka` + Spring | Basic, ProducerLab, ConsumerLab, Serde, Errors, Tx, Patterns, Streams, Ops, SecurityEndpoints | 56 |
| Postman | `PostmanCoverageTest`, `PostmanCollectionRunTest` | 2 |
| Secured test kit | `SecurityIntegrationTest`, `TlsIntegrationTest` | 10 |
| Testcontainers | `KafkaContainerIntegrationTest` (skipped without Docker) | 2 |
| **Total** | | **98** (2 skipped without Docker) |

```bash
cd services/kafka-lab && mvn test      # ≈ 2.5 min
```

## Not yet verified

All of these need Docker, which wasn't running while the lab was built:
* The curl and Postman flows against the real `kafka-compose.yml` broker. `PostmanCollectionRunTest` covers the same requests against the embedded broker.
* `kafka-secure-compose.yml`, `init-acls.sh` and the `secure` profile end to end.
* `KafkaContainerIntegrationTest` and `TestKafkaLabApplication`.
* The Prometheus scrape of `kafka-lab` in `observability/prometheus.yml`.

## Still open

* **Avro + Schema Registry (Phase 4b)**: concept only, in [04-serialization.md](04-serialization.md).
* Upgrading kafka-clients to ≥ 3.9.1 removes the need for the SASL workaround (needs Spring Boot ≥ 3.4).
* `BasicProducer` maps a synchronous `SerializationException` to 503 ([11](11-testing.md)). Deciding the right status is still open.

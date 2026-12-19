# Phase 1 — Kafka basics & setup

Code: `services/kafka-lab/src/main/java/com/example/kafkalab/`

| File | What it shows |
|------|---------------|
| `config/KafkaLabProperties.java` | Topic/group settings from `application.yml` (`kafka-lab.*`) |
| `config/KafkaTopicConfig.java` | `KafkaAdmin` + `NewTopic` → topics created at startup |
| `config/KafkaProducerConfig.java` | `ProducerFactory` + `KafkaTemplate`, built by hand |
| `config/KafkaConsumerConfig.java` | `ConsumerFactory` + `ConcurrentKafkaListenerContainerFactory` |
| `basic/BasicProducer.java` | Send a String, wait for the ack, return partition/offset |
| `basic/BasicConsumer.java` | `@KafkaListener` reading the full `ConsumerRecord` |
| `basic/BasicController.java` | REST endpoints below |
| `test/.../BasicFlowIntegrationTest.java` | `@EmbeddedKafka` round trip (no Docker) |

## 1. Core vocabulary

| Term | Meaning |
|------|---------|
| **Broker** | A Kafka server. Stores partitions, serves reads/writes. Locally: one broker (`my-kafka`). |
| **KRaft** | Kafka's built-in metadata quorum (replaces ZooKeeper). Our broker is both `broker` and `controller`. |
| **Topic** | Named log of records, e.g. `lab.basic.messages`. |
| **Partition** | A topic is split into N ordered, append-only logs. Unit of **parallelism** and **ordering**. |
| **Offset** | Position of a record inside one partition. `(topic, partition, offset)` = unique id of a record. |
| **Replication factor** | Copies of each partition on different brokers. One is the **leader** (handles reads/writes), the rest are **followers**. In-sync ones form the **ISR**. |
| **Producer** | Writes records. Picks the partition (by key hash, or spreads if no key). |
| **Consumer group** | Consumers sharing a `group.id`. Each partition is read by **exactly one** consumer in the group → load is split. Different groups each get **all** records. |
| **Committed offset** | Per group + partition: "next offset to read". Stored in the internal `__consumer_offsets` topic. |
| **Retention** | Records are kept for `retention.ms` (here 1 day) whether consumed or not. Kafka is a log, not a queue. |

## 2. Message flow in this phase

```
POST /kafka/basic/send
   │
   ▼
BasicProducer ── KafkaTemplate.send(topic, key, value)
   │   StringSerializer → bytes
   │   partitioner: key != null → murmur2(key) % 3 ; key == null → sticky partition
   │   batch buffer → I/O thread → leader of that partition
   ▼
Broker: lab.basic.messages  [p0] [p1] [p2]    (acks=all → reply with partition+offset)
   │
   ▼
Listener container (3 threads, group kafka-lab-basic, 1 partition each)
   │   poll() → StringDeserializer → BasicConsumer.onMessage(record) → commit offset
   ▼
GET /kafka/basic/received
```

## 3. Key decisions in the code

- **Factories built by hand** instead of Boot auto-config, so every client setting is visible. In real services you usually put them in `spring.kafka.*` properties.
- **Topics as code** (`NewTopic` beans). `KafkaAdmin` creates missing topics at startup and can **add** partitions, never remove them. `setModifyTopicConfigs(true)` keeps retention etc. in sync with code.
- **`acks=all` + `enable.idempotence=true`** on the producer: safe defaults (Phase 2 explains them).
- **`enable.auto.commit=false`** on the consumer: the Spring container commits after the listener returns (default `AckMode.BATCH`). With Kafka auto-commit, offsets are committed on a timer, possibly before your code finished → message loss on crash.
- **`auto.offset.reset=earliest`**: a brand-new group starts from the beginning of the topic. `latest` would skip everything already there.
- **`concurrency=3` = partitions**: each thread owns one partition. A 4th thread would sit idle.
- **Sync send** (`.get(10s)`) so the REST response can show partition/offset. Blocks the HTTP thread; fine for a demo, Phase 2 shows async.

## 4. Try it

```bash
docker compose -f kafka-compose.yml up -d
cd services/kafka-lab && mvn spring-boot:run

# one message with a key
curl -s -XPOST localhost:8120/kafka/basic/send -H 'Content-Type: application/json' \
     -d '{"key":"user-1","message":"hello kafka"}'
# → {"topic":"lab.basic.messages","partition":1,"offset":0,"key":"user-1",...}

# same key 5 times → all on ONE partition, offsets increase
curl -s -XPOST localhost:8120/kafka/basic/send-many -H 'Content-Type: application/json' \
     -d '{"key":"order-42","count":5}'

# no key → spread over partitions (sticky: a batch goes to one partition, the next batch to another)
curl -s -XPOST localhost:8120/kafka/basic/send-many -H 'Content-Type: application/json' \
     -d '{"count":9}'

# what the listener received (newest first; "thread" shows which listener thread)
curl -s localhost:8120/kafka/basic/received
curl -s -XDELETE localhost:8120/kafka/basic/received
```

In Kafka UI (http://localhost:8085): **Topics → lab.basic.messages** for partitions and messages,
**Consumers → kafka-lab-basic** for the members, the partition each one owns, and lag.

Experiments:
1. Stop the app, send nothing, restart: no replays. The group's committed offsets are remembered.
2. Change `basic-group` in `application.yml` and restart: the new group reads **everything** again (`earliest`).
3. Run a second instance (`--server.port=8121`): partitions are rebalanced across both instances (6 threads, 3 partitions → 3 idle).
4. Stop Kafka and call `/send`: you get a `503` after 10 s (`Kafka send failed`).

Test: `cd services/kafka-lab && mvn test` (embedded broker, no Docker).

## 5. Interview answers (short)

**What is Kafka?** A distributed, partitioned, replicated commit log. Producers append records to topics, consumers read at their own pace by offset, and records are kept for a retention period whether or not anyone read them.

**Kafka vs a traditional queue (RabbitMQ)?** In a queue, a message is deleted after it's acknowledged. Kafka keeps the log, so many groups can read the same data independently and replay it. Ordering is per partition, and throughput scales with the number of partitions.

**How is ordering guaranteed?** Only within a partition. Give related events the same key (e.g. `orderId`) so they land on the same partition.

**How does the producer choose a partition?** An explicit partition wins. Otherwise, with a key it's `murmur2(key) % numPartitions`. Without a key it uses the sticky partitioner (fills a batch for one partition, then switches).

**Consumer group?** Consumers with the same `group.id` share the partitions: each partition goes to one consumer in the group. More consumers than partitions means idle consumers. Separate groups each get all records (pub/sub).

**Where are offsets stored?** In the internal topic `__consumer_offsets`, keyed by group + topic + partition.

**What does `auto.offset.reset` do?** It applies only when the group has no committed offset (or the offset has expired). `earliest` starts at the beginning, `latest` reads only new records, `none` throws.

**Why add partitions but never remove them?** Removing would lose data. Adding is allowed, but it changes the key → partition mapping, so ordering by key breaks across the change.

**What is `KafkaTemplate`?** Spring's thread-safe wrapper around `KafkaProducer`. `send()` returns a `CompletableFuture<SendResult>` holding the `RecordMetadata` (partition, offset, timestamp).

**What does `@KafkaListener` do under the hood?** The listener container factory creates a `ConcurrentMessageListenerContainer` with N `KafkaMessageListenerContainer`s (one consumer and thread each). Each runs a poll loop, invokes your method, and commits offsets according to the `AckMode`.

## Rapid fire

- Default partitioner when key is null (Kafka 3.x)? **Sticky / built-in uniform sticky.**
- Max useful consumers in one group? **= number of partitions.**
- Is `KafkaProducer` thread-safe? **Yes.** `KafkaConsumer`? **No.** That's why there's one consumer per thread.
- Replication factor on a single broker? **1.**
- Does consuming a message delete it? **No.** Retention decides.
- ZooKeeper in this setup? **No, KRaft.**

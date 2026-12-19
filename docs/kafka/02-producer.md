# Phase 2 — Producer deep dive

Code: `services/kafka-lab/src/main/java/com/example/kafkalab/producer/`

| File | What it shows |
|------|---------------|
| `ProducerLabConfig.java` | Every important producer setting, commented; topics `lab.producer.orders` (4 partitions) and `lab.producer.bench` |
| `VipPartitioner.java` | Custom `Partitioner`: `vip-*` → partition 0, other keys hashed over 1..3, null keys round-robin |
| `AuditProducerInterceptor.java` | Native `ProducerInterceptor`: adds `x-sent-at` / `x-producer` headers, counts acks/failures |
| `InterceptorStats.java` | Spring bean passed INTO the Kafka-created interceptor via the config map |
| `LoggingResultListener.java` | Spring `ProducerListener`: central success/error hook on the template |
| `OrderEventProducer.java` | Sync vs async vs fire-and-forget, headers, partition placement, timing |
| `ProducerBenchmark.java` | Raw `KafkaProducer` with your settings → throughput + producer metrics |
| `ProducerLabConsumer.java` | Shows partition, headers and end-to-end latency of what was sent |
| `web/GlobalErrorHandler.java` | Send failure → 503, invalid client config → 400 |

Tests: `VipPartitionerTest` (unit, fake `Cluster`), `ProducerLabIntegrationTest` (embedded broker).

## 1. What happens inside `send()`

```
caller thread                                                     producer I/O thread ("kafka-producer-network-thread")
─────────────                                                     ─────────────────────────────────────────────────────
send(record)
 ├─ interceptors.onSend()           (may change the record)
 ├─ wait for topic metadata         ← can BLOCK up to max.block.ms
 ├─ key/value serializer → bytes
 ├─ partitioner.partition()         (explicit partition wins)
 └─ RecordAccumulator.append()      ← can BLOCK if buffer.memory is full
      one deque of batches per partition
                                                                  Sender loop:
                                                                   batch is ready when batch.size is full OR linger.ms passed
                                                                   group ready batches by leader broker → one ProduceRequest each
                                                                   max.in.flight.requests.per.connection unacked requests per broker
                                                                   broker writes, replicates, replies per acks
                                                                   success → callback / future / interceptor.onAcknowledgement
                                                                   retriable error → retry (until delivery.timeout.ms)
```

`send()` is "async", but it can still block the caller for two reasons: waiting for metadata, and a full buffer.

## 2. Settings that matter

| Setting | Lab value | Meaning / trade-off |
|---|---|---|
| `acks` | `all` | `0` = don't wait (fastest, may lose). `1` = leader wrote it (lost if the leader dies before followers copy it). `all` = every ISR member has it. Pair with topic `min.insync.replicas=2` and RF 3. |
| `enable.idempotence` | `true` | Broker drops duplicate retries using (producerId, epoch, sequence per partition). Default `true` since Kafka 3.0 **unless** it conflicts with other settings. |
| `max.in.flight.requests.per.connection` | `5` | Unacked requests per broker. With idempotence, ≤ 5 keeps order. Without idempotence and >1 in flight, a retry can **reorder** records. |
| `retries` | `MAX_INT` | Effectively retry until… |
| `delivery.timeout.ms` | `30000` | …the total time per record (incl. linger, retries) is up. Must be ≥ `linger.ms + request.timeout.ms`. |
| `request.timeout.ms` | `10000` | Wait for one broker response. |
| `max.block.ms` | `5000` | Max time `send()` blocks the **caller** (metadata / full buffer). Default 60 s. |
| `linger.ms` | `5` | Wait this long to fill a batch. 0 = send ASAP. Higher → bigger batches, more throughput, more latency. (Kafka 4.0 default is 5.) |
| `batch.size` | `32 KB` | Max bytes per **partition** batch. Not a minimum: a batch can leave half empty when linger expires. |
| `compression.type` | `lz4` | Compresses whole batches. `gzip` = best ratio, most CPU. `snappy`/`lz4` = fast. `zstd` = good ratio and speed. Broker stores the batch compressed and consumers decompress, so disk and network both win. |
| `buffer.memory` | `32 MB` | Total memory for unsent batches. Full → `send()` blocks (`max.block.ms`), then throws. |
| `partitioner.class` | `VipPartitioner` | Custom placement. |
| `interceptor.classes` | `AuditProducerInterceptor` | Hooks on send and ack. |

### Idempotence rules (Kafka 3.x client)
- Explicitly `enable.idempotence=true` with `acks` ≠ `all`, `retries=0` or `max.in.flight` > 5 → **`ConfigException`** at producer creation. Try it: the benchmark returns 400.
- Not set explicitly → it is on by default, but **silently turned off** if those settings conflict.
- It covers one producer session and one partition only. Duplicates across restarts or topics need **transactions** (Phase 6) or an idempotent consumer (Phase 5).

## 3. Three ways to send

| Style | Code | Throughput | Knows about failures? |
|---|---|---|---|
| Sync | `send(r).get()` | Low: one round trip per record, no batching | Yes, immediately |
| Async | `send(r).whenComplete(cb)` | High: records are batched | Yes, in the callback (I/O thread: keep it fast, never block) |
| Fire-and-forget | `send(r)` and ignore it | Highest | **No**: silent loss. Avoid unless losing data is acceptable (metrics, logs). |

`POST /kafka/producer/compare-sync-async?count=500` shows the difference. Async is usually many times faster because records share batches.

## 4. Partitioning

| Case | Result |
|---|---|
| Partition set in `ProducerRecord` | Used as-is |
| Key present | `murmur2(keyBytes) % partitions` → same key, same partition → **per-key ordering** |
| Key null | Kafka 3.x: built-in "uniform sticky" partitioner. It fills a batch for one partition, then switches. (Old: round-robin per record → tiny batches.) |
| Custom `partitioner.class` | Your logic (`VipPartitioner`) |

Pitfalls:
- **Adding partitions changes the mapping**: old keys move, and per-key ordering breaks across the change. Size partitions up front.
- **Hot keys**: one very busy key overloads one partition. Fixes include key salting (`key + "-" + n`), which gives up per-key order.
- A custom partitioner must be **deterministic** for a given key, or ordering is lost.

## 5. Headers

Headers are key → `byte[]` metadata that travel with the record (since Kafka 0.11). Uses:
- Correlation/trace IDs (Micrometer Tracing adds `traceparent` this way, Phase 9)
- Event type, so consumers can route or skip without deserializing (Phase 4)
- Spring's own `__TypeId__` for JSON, and the DLT exception headers (Phase 5)

## 6. Interceptor vs ProducerListener vs callback

| | Level | Can modify record | Scope |
|---|---|---|---|
| `ProducerInterceptor` (`interceptor.classes`) | Kafka client | Yes (`onSend`) | Every record of that producer, any framework |
| `ProducerListener` (`template.setProducerListener`) | Spring | No | Every send through that template |
| Future/callback | Per call | No | That one send |

Note: Kafka creates the interceptor and partitioner itself, so they are **not Spring beans**. To give them a Spring object, put it in the config map. Kafka passes the whole map to `configure()`.

## 7. Try it

```bash
B=localhost:8120/kafka/producer; J='Content-Type: application/json'

curl -s -XPOST $B/send/sync  -H "$J" -d '{"key":"vip-7","message":"priority order"}'          # partition 0
curl -s -XPOST $B/send/async -H "$J" -d '{"key":"order-1","message":"hi","eventType":"OrderPaid","correlationId":"c-1"}'
curl -s -XPOST $B/send/fire-and-forget -H "$J" -d '{"message":"no key"}'                      # 202

curl -s -XPOST $B/partitioning -H "$J" -d '{"keys":["vip-1","vip-2","order-1","order-1","order-2",null,null,null]}'
curl -s $B/received            # headers incl. x-sent-at / x-producer, latencyMs
curl -s $B/interceptor/stats   # sent / acked / failed / per partition

curl -s -XPOST "$B/compare-sync-async?count=500"

# benchmark: change ONE setting at a time and compare recordsPerSec + metrics
curl -s -XPOST $B/benchmark -H "$J" -d '{"lingerMs":0,"count":50000}'
curl -s -XPOST $B/benchmark -H "$J" -d '{"lingerMs":20,"batchSize":131072,"count":50000}'
curl -s -XPOST $B/benchmark -H "$J" -d '{"compression":"none","count":50000}'
curl -s -XPOST $B/benchmark -H "$J" -d '{"compression":"zstd","count":50000}'
curl -s -XPOST $B/benchmark -H "$J" -d '{"compression":"zstd","randomPayload":true,"count":50000}'  # ratio ≈ 1
curl -s -XPOST $B/benchmark -H "$J" -d '{"acks":"0","count":50000}'
curl -s -XPOST $B/benchmark -H "$J" -d '{"acks":"1","idempotence":true}'   # 400 ConfigException
```

Things to look for:
- `linger.ms` 0 → 20: `batch-size-avg` and `records-per-request-avg` go up, and so does `record-queue-time-avg`.
- `compression-rate-avg` is about 0.1–0.3 for repetitive JSON and about 1.0 for random data.
- With one local broker, `acks=1` vs `all` barely differs, because there are no followers to wait for. On a real cluster it does.
- Stop Kafka, then `send/sync` → 503 after about 5 s (`max.block.ms`), not 60 s.

## 8. Interview answers (short)

**How do you make a producer not lose data?** Set `acks=all`, use RF 3 with `min.insync.replicas=2`, keep idempotence on with retries and a sensible `delivery.timeout.ms`, and actually handle the send result (callback or future). Never use fire-and-forget for important data. Also set `unclean.leader.election.enable=false` on the broker (the default).

**What does idempotence guarantee?** No duplicates and no reordering caused by **producer retries**, per partition and per producer session. It doesn't protect against the app sending the same business event twice, or against a restart. Those need transactions or consumer-side de-duplication.

**Why can order break with retries?** With several requests in flight, if batch 1 fails and batch 2 succeeds, retrying batch 1 puts it after batch 2. Idempotence fixes this, because the broker checks sequence numbers. Without it, set `max.in.flight=1`.

**`linger.ms` vs `batch.size`?** A batch is sent when either it reaches `batch.size` or `linger.ms` expires. `linger.ms` trades latency for throughput.

**Where does compression happen?** On the producer, per batch. The broker stores the batch as-is (unless the topic's `compression.type` differs) and consumers decompress it. So it saves network, disk and replication.

**Can `send()` block?** Yes, up to `max.block.ms`, while fetching metadata or when `buffer.memory` is full. Don't call it on a thread that must never block, like an event loop.

**How does the default partitioner work without a key?** Sticky: it fills one partition's batch, then switches (KIP-480, improved in KIP-794). This gives bigger batches than per-record round-robin.

**Custom partitioner use cases?** Priority lanes (VIP), tenant isolation, geography. Risks: skew, and a mapping that changes when partitions are added.

**Interceptor use cases?** Tracing and audit headers, metrics, auditing. Keep `onAcknowledgement` fast, because it runs on the I/O thread.

**Sync vs async in a REST call?** Sync is simple and gives a clear error to the client, but costs latency. Async with a callback is better for throughput, but you need a plan for failures (retry, outbox, alert).

## Rapid fire

- Default `acks` in Kafka 3.x? **`all`.** (It was `1` before 3.0.)
- Default `enable.idempotence` in 3.x? **`true`.**
- Max in-flight with idempotence? **5.**
- Default `linger.ms`? **0** in 3.x, **5** in 4.0.
- Default `batch.size`? **16 KB.**
- Default `max.block.ms`? **60 s.**
- Default `delivery.timeout.ms`? **120 s.**
- Is the producer thread-safe? **Yes.** Share one.
- Where do producer callbacks run? **On the producer's I/O (network) thread.**
- Compression types? **none, gzip, snappy, lz4, zstd.**
- What uniquely identifies an idempotent producer? **Producer ID + epoch.** Each partition has a sequence number.

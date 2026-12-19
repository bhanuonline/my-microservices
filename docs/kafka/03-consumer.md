# Phase 3 — Consumer deep dive

Code: `services/kafka-lab/src/main/java/com/example/kafkalab/consumer/`

All five listeners read the same topic `lab.consumer.events` (3 partitions). Each one is in its **own group**, so each gets every record.

| Listener id | Group | File | Shows |
|---|---|---|---|
| `group-demo` | `lab-consumer-group` | `GroupDemoConsumer` | concurrency/scaling, `AckMode.RECORD`, cooperative-sticky, rebalance listener, seek (beginning/end/offset/timestamp) |
| `manual-ack` | `lab-consumer-manual` | `ManualAckConsumer` | `MANUAL_IMMEDIATE`, `ack.acknowledge()`, `ack.nack()` → redelivery |
| `batch` | `lab-consumer-batch` | `BatchConsumer` | `List<ConsumerRecord>` per poll, per-listener `properties` (`max.poll.records=50`) |
| `filter` | `lab-consumer-filter` | `FilteringConsumer` | `RecordFilterStrategy` drops values containing `ignore` |
| `partition-0` | `lab-consumer-pinned` | `PinnedPartitionConsumer` | `@TopicPartition` manual assignment: no group management |

Support classes:
- `ConsumerLabConfig`: one container factory per behaviour
- `RebalanceLog`: a `ConsumerAwareRebalanceListener` plus a history of events
- `ConsumptionLog`: what each listener saw
- `ListenerControlService`: pause, resume, stop, start, scale and seek through `KafkaListenerEndpointRegistry`
- `OffsetInspector`: lag via `Admin`, plus the `auto.offset.reset` demo with a raw `KafkaConsumer` poll loop

Test: `ConsumerLabIntegrationTest` (8 scenarios, embedded broker).

## 1. The poll loop (what the container runs for you)

```java
consumer.subscribe(List.of(topic), rebalanceListener);   // join the group
while (running) {
    ConsumerRecords<K,V> records = consumer.poll(Duration.ofMillis(pollTimeout)); // fetch + heartbeat + rebalance callbacks
    for (ConsumerRecord<K,V> r : records) listener.onMessage(r);                  // YOUR code
    consumer.commitSync(offsetsOf(records));                                      // per AckMode
}
```

Spring's `ConcurrentMessageListenerContainer` creates **N** such loops (`concurrency`). Each loop is a `KafkaMessageListenerContainer` with **its own `KafkaConsumer` and thread**. `KafkaConsumer` is **not thread-safe**, which is why seek, pause and commit are always applied on the consumer thread.

## 2. Consumer groups and assignment

- One partition belongs to **at most one consumer per group**, so useful parallelism is at most the number of partitions.
- Different groups each read **everything** (pub/sub). The same group splits the work (queue semantics).
- `concurrency` = threads in **this** instance. Run 2 instances with concurrency 2 and the group has 4 members.

```
lab.consumer.events: p0 p1 p2
group-demo, concurrency 2:   consumer-0 → [p0, p1]   consumer-1 → [p2]
scale to 4:                  consumer-0 → [p0]  consumer-1 → [p1]  consumer-2 → [p2]  consumer-3 → []  ← idle
```

### Assignors (`partition.assignment.strategy`)

| Assignor | Style | Notes |
|---|---|---|
| `RangeAssignor` | Eager | Per topic, contiguous ranges. Part of the client default (`[Range, CooperativeSticky]`) |
| `RoundRobinAssignor` | Eager | Spreads all partitions evenly |
| `StickyAssignor` | Eager | Balanced and keeps previous assignment |
| `CooperativeStickyAssignor` | **Incremental** | Only partitions that move are revoked; others keep processing. **Used by `group-demo`** |

**Eager rebalance**: everyone revokes everything → stop the world → reassign.
**Cooperative (incremental)**: two rounds. Only the moved partitions are revoked, so there's much less pause.

## 3. Rebalancing

Triggers: a member joins or leaves (start, stop, scale, crash), subscribed topic partitions change, a member misses `session.timeout.ms` (heartbeats), or a member exceeds `max.poll.interval.ms` (default 5 min) between polls because processing was too slow.

| Setting | Default | Meaning |
|---|---|---|
| `heartbeat.interval.ms` | 3 s | Background heartbeats to the group coordinator |
| `session.timeout.ms` | 45 s | No heartbeat for this long → member is dead |
| `max.poll.interval.ms` | 5 min | Longest time between two `poll()`s before the member is kicked |
| `max.poll.records` | 500 | Upper bound per poll; lower it if processing is slow |

Rebalance listener callbacks (`RebalanceLog`):
`onPartitionsRevokedBeforeCommit` → Spring commits → `onPartitionsRevokedAfterCommit` → `onPartitionsAssigned`. `onPartitionsLost` means they were taken away without a clean revoke, so **don't commit**.

**Static membership** (`group.instance.id`, KIP-345): a member that restarts within `session.timeout.ms` gets its partitions back **without a rebalance**. Good for rolling deploys. Trade-off: if it really dies, its partitions sit unread until the session timeout. Enable it with `GROUP_INSTANCE_ID=kafka-lab-a` (Spring adds `-0`, `-1` per thread).

## 4. Offsets and commits

- The **committed offset** is the *next* offset to read, stored in `__consumer_offsets`.
- There's **one offset per partition**. Committing offset 10 says "0–9 are done", so Kafka has no per-message acks.
- **Lag** = log-end offset − committed offset. See `GET /groups/{group}/lag`.

| Mode | Who commits | When | Risk |
|---|---|---|---|
| `enable.auto.commit=true` | Kafka client | Every `auto.commit.interval.ms` (5 s), inside `poll()` | Commits records the app hasn't finished → loss on crash; or re-reads up to 5 s → duplicates. **Off in the lab.** |
| `AckMode.BATCH` (Spring default) | Container | After all records of a poll are processed | Crash mid-batch → the whole batch is redelivered |
| `AckMode.RECORD` | Container | After each record | Fewest duplicates, most commit traffic |
| `AckMode.TIME` / `COUNT` / `COUNT_TIME` | Container | Every N ms / N records | Fewer commits, more duplicates |
| `AckMode.MANUAL` | You (`ack.acknowledge()`) | Queued, committed with the next poll's commit | You decide when it's "done" |
| `AckMode.MANUAL_IMMEDIATE` | You | Synchronously, at once | Slower; clearest semantics |

Spring commits **after** processing, which gives **at-least-once**: a crash between processing and commit means redelivery. So consumers must be **idempotent** (Phase 5).

`ack.nack(Duration)`: the partition is re-sought to this record, the rest of the batch is discarded and re-fetched, and the consumer sleeps. The record comes back. Demo: produce a value containing `nack`.

## 5. Where does a consumer start? `auto.offset.reset`

It applies **only** when the group has no committed offset for a partition, or the committed offset is out of range because the data was deleted by retention.

| Value | Behaviour |
|---|---|
| `earliest` | From the oldest available record |
| `latest` (default) | Only records produced from now on |
| `none` | Throw `NoOffsetForPartitionException` |

`POST /offset-reset-demo?policy=...` uses a **brand-new group** each time.

## 6. Seeking and replay

| How | Where |
|---|---|
| `seekToBeginning` / `seekToEnd` / `seek(tp, offset)` / `seekToTimestamp(ms)` | `AbstractConsumerSeekAware` (`GroupDemoConsumer`). Queued and applied on the consumer thread |
| Initial offset on every start | `@TopicPartition(partitionOffsets = @PartitionOffset(partition="0", initialOffset="0"))` |
| Offline reset of a whole group (group must be **stopped**) | `kafka-consumer-groups --reset-offsets --to-earliest|--to-datetime|--shift-by ... --execute`, or Kafka UI |
| New group id | Replays everything with `earliest` |

Timestamp seek uses `offsetsForTimes`: the first offset whose timestamp is ≥ the given time.

## 7. Other features

- **Batch listener**: `factory.setBatchListener(true)` and `List<ConsumerRecord<K,V>>`. Good for bulk DB writes. One bad record affects the batch; error handling is in Phase 5.
- **`@KafkaListener(properties = {...})`**: client-property overrides for one listener only.
- **Manual assignment** (`topicPartitions`): `assign()` instead of `subscribe()`. No group, no rebalance, **no failover**.
- **Filtering**: `RecordFilterStrategy` returns `true` to **discard**. The broker still sends the data; only processing is saved. Use `ackDiscarded=true` with manual ack.
- **Pause/resume**: the consumer keeps polling and heartbeating (stays in the group, no rebalance) but gets no records. Use it for backpressure. **Stop/start** leaves the group, which causes a rebalance.

## 8. Try it

```bash
C=localhost:8120/kafka/consumer; J='Content-Type: application/json'

curl -s -XPOST $C/produce -H "$J" -d '{"count":30,"keyCount":6}'
curl -s $C/log | jq '.[] | {listenerId, received, receivedPerPartition, batches, filtered, nacked}'
#   group-demo/manual-ack/batch: 30 each · filter: 30 · partition-0: only p0's share

curl -s -XPOST $C/produce -H "$J" -d '{"values":["a","nack-me","ignore-me","b"]}'
curl -s $C/log/manual-ack | jq '.recent'    # nack-me twice: nacked=true then false
curl -s $C/log/filter     | jq '.filtered'

curl -s $C/listeners | jq '.[] | select(.id=="group-demo")'
curl -s -XPOST "$C/group-demo/scale?concurrency=4"   # one client gets []
curl -s $C/rebalances | jq '.[:6]'                    # REVOKED / ASSIGNED per thread
curl -s -XPOST "$C/group-demo/scale?concurrency=2"

curl -s -XPOST $C/listeners/group-demo/pause
curl -s -XPOST $C/produce -H "$J" -d '{"count":10}'
curl -s $C/groups/lab-consumer-group/lag | jq '.totalLag'   # 10
curl -s -XPOST $C/listeners/group-demo/resume
curl -s $C/groups/lab-consumer-group/lag | jq '{state, assignor, totalLag, members}'

curl -s -XPOST "$C/group-demo/seek?to=beginning"            # replays everything
curl -s -XPOST "$C/group-demo/seek?to=timestamp&value=$(($(date +%s)*1000 - 60000))"   # last minute
curl -s -XPOST "$C/group-demo/seek?to=offset&value=5"

curl -s -XPOST "$C/offset-reset-demo?policy=earliest"   # recordsRead = all
curl -s -XPOST "$C/offset-reset-demo?policy=latest"     # 0
curl -s -XPOST "$C/offset-reset-demo?policy=none"       # error
```

Two instances: start a second copy with `--server.port=8121`, then check `/groups/lab-consumer-group/lag` members. Partitions are split across both apps.
Static membership: start both with `GROUP_INSTANCE_ID=a` and `GROUP_INSTANCE_ID=b`, restart one quickly, and see no REVOKED/ASSIGNED on the other.

## 9. Interview answers (short)

**How do consumer groups scale?** Partitions are divided among the group's members, at most one member per partition. To scale, add consumers up to the partition count. Beyond that, add partitions.

**What triggers a rebalance, and why is it bad?** Members joining or leaving, missed heartbeats, exceeding `max.poll.interval.ms`, or partition changes. With eager assignors, all consumption stops during it. Reduce it with cooperative-sticky, static membership, sensible timeouts, and fast processing (or smaller `max.poll.records`).

**`session.timeout.ms` vs `max.poll.interval.ms`?** Session timeout detects a dead process (heartbeats come from a background thread). Max poll interval detects a stuck or slow processing loop. They are separate failure modes.

**At-least-once vs at-most-once on the consumer?** Commit **after** processing for at-least-once (possible duplicates). Commit **before** processing for at-most-once (possible loss). Exactly-once needs transactions or idempotent processing (Phase 6).

**Why not auto-commit?** It commits on a timer during `poll()`, unrelated to whether your processing finished. Async hand-off plus auto-commit loses data. Spring's container commit after the listener returns is safer.

**Manual ack gotcha?** Offsets are per partition, so acking record 10 implicitly commits records 0–9. With async processing you must commit in order, or track the lowest unfinished offset.

**How do you replay data?** Seek in code (`seekToBeginning`, `seekToTimestamp`), reset the group's offsets with `kafka-consumer-groups --reset-offsets` while it is stopped, or use a new group id with `earliest`.

**`assign()` vs `subscribe()`?** Subscribe = group management, automatic balancing and failover. Assign = you pick partitions, with no rebalances and no failover. Offsets can still be committed under a group id.

**Pause vs stop?** Pause keeps the member in the group (no rebalance) and returns no records. It's for backpressure. Stop closes the consumer and triggers a rebalance.

**How do you measure consumer health?** Consumer lag per partition (growing lag = falling behind), rebalance rate, and records consumed per second. Phase 9 adds metrics.

## Rapid fire

- Default `auto.offset.reset`? **latest.**
- Default `max.poll.records`? **500.**
- Default `max.poll.interval.ms`? **300000 (5 min).**
- Default `session.timeout.ms` (3.x)? **45 s.**
- Default assignor list (3.x)? **[RangeAssignor, CooperativeStickyAssignor].**
- Spring's default AckMode? **BATCH.**
- Where are committed offsets stored? **`__consumer_offsets`** (50 partitions by default).
- Is `KafkaConsumer` thread-safe? **No.** The exception is `wakeup()`.
- More consumers than partitions? **Extras sit idle.**
- Committed offset value = last processed offset **+ 1**.
- Group states? **Empty, PreparingRebalance, CompletingRebalance, Stable, Dead.**

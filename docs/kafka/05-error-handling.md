# Phase 5 — Error handling, DLT, retries, idempotent consumer

Code: `services/kafka-lab/src/main/java/com/example/kafkalab/errors/`

| File | What it shows |
|------|---------------|
| `ProcessingExceptions.java` | Transient (retry) vs Fatal (don't retry) |
| `Command.java` | Test message `BEHAVIOR:n:id`: `OK`, `TRANSIENT:n`, `ALWAYS`, `FATAL` |
| `CommandProcessor.java` | "Business logic": counts attempts, simulated bug that can be "fixed" |
| `ErrorsConfig.java` | `DefaultErrorHandler` + exponential back-off + `DeadLetterPublishingRecoverer` + not-retryable list |
| `BlockingRetryListener.java` | Blocking retries on `lab.errors.blocking`, DLT monitor on `lab.errors.blocking.DLT` |
| `NonBlockingRetryListener.java` | `@RetryableTopic` (retry-0/1/2 topics) + `@DltHandler` |
| `DltReplayer.java` | Re-publish a DLT to its main topic, exactly once per DLT record (own consumer group) |
| `WalletService.java` / `WalletListener.java` | Idempotent consumer: `processed_events` + balance update in one DB transaction |
| `schema.sql` | `processed_events`, `wallet_balance` (H2 in-memory) |

Test: `ErrorsIntegrationTest` (6 scenarios).

## 1. What happens when a listener throws

```
listener throws
  → container hands (records, exception) to the CommonErrorHandler (DefaultErrorHandler by default)
      classify: retryable?            (not-retryable list + your additions)
      back-off says another attempt?  → seek partition back to the failed record → re-poll later
      otherwise                       → recoverer(record, exception) → commit offset → move on
```

Spring Kafka's default is `DefaultErrorHandler` with `FixedBackOff(0, 9)`: **10 attempts, no delay, then log and skip**. The record is lost unless you configure a recoverer.

## 2. Blocking retries (`DefaultErrorHandler`)

```java
var recoverer = new DeadLetterPublishingRecoverer(template,
        (record, ex) -> new TopicPartition(record.topic() + ".DLT", record.partition()));
var backOff = new ExponentialBackOffWithMaxRetries(3);   // 200 ms, 400 ms, 800 ms
var handler = new DefaultErrorHandler(recoverer, backOff);
handler.addNotRetryableExceptions(FatalProcessingException.class);
```

- The retry is a **seek back** plus a re-poll, so **the partition is blocked** until the record succeeds or is recovered. Order is kept.
- The consumer thread waits during the back-off, so the total back-off must stay **below `max.poll.interval.ms`**, or the member is kicked out and a rebalance follows. For long back-offs, use non-blocking retries.
- Already not retryable by default: `DeserializationException`, `MessageConversionException`, `ConversionException`, `MethodArgumentResolutionException`, `NoSuchMethodException`, `ClassCastException`.
- Each retry logs `Seek to current after exception` at ERROR level by default. That's normal; the lab lowers it with `setLogLevel(INFO)`.

## 3. Dead letter topic (DLT)

`DeadLetterPublishingRecoverer` publishes the failed record **unchanged** (same key, value and headers), plus:

| Header | Content |
|---|---|
| `kafka_dlt-original-topic` / `-partition` / `-offset` / `-timestamp` | Where it came from |
| `kafka_dlt-original-consumer-group` | Which group failed |
| `kafka_dlt-exception-fqcn` / `-cause-fqcn` / `-message` / `-stacktrace` | Why |

- **Default destination**: `<topic>.DLT`, **same partition number**, so the DLT needs **at least as many partitions**, or the send fails. You can also return a negative partition to let Kafka choose.
- With `ErrorHandlingDeserializer` (Phase 4), the recoverer publishes the **original raw bytes**. That needs a template with a `ByteArraySerializer`, or a `DelegatingByTypeSerializer`.
- A DLT is not a solution, it's a **queue for humans**: alert on it, show it on a dashboard, fix the cause, then replay.

## 4. Non-blocking retries (`@RetryableTopic`)

```java
@RetryableTopic(attempts = "4", backoff = @Backoff(delay = 500, multiplier = 2.0),
                exclude = FatalProcessingException.class,
                topicSuffixingStrategy = TopicSuffixingStrategy.SUFFIX_WITH_INDEX_VALUE)
@KafkaListener(topics = "lab.errors.nonblocking")
public void onCommand(...) { ... }

@DltHandler
public void onDlt(...) { ... }
```

```
lab.errors.nonblocking          attempt 1 ─fail→ lab.errors.nonblocking-retry-0 (due +500 ms)
lab.errors.nonblocking-retry-0  attempt 2 ─fail→ -retry-1 (due +1 s)
lab.errors.nonblocking-retry-1  attempt 3 ─fail→ -retry-2 (due +2 s)
lab.errors.nonblocking-retry-2  attempt 4 ─fail→ -dlt → @DltHandler
```

- A failed record is **forwarded** to a retry topic, so the main partition keeps flowing and nothing is blocked.
- Retry topic consumers **pause the partition** until the record's due time (a header), so no thread sleeps.
- **Ordering is lost**: in the test, `OK` sent after `TRANSIENT:2` on the same key is processed **first**.
- The topics are created automatically (`numPartitions`, `replicationFactor`). Every listener gets extra containers.
- `exclude` / `include` decide which exceptions are retried. Excluded ones go straight to `-dlt`.
- If the `@DltHandler` itself fails, the default is to log and drop the record (`DltStrategy.FAIL_ON_ERROR`). `ALWAYS_RETRY_ON_ERROR` exists.

### Blocking or non-blocking?

| | Blocking (`DefaultErrorHandler`) | Non-blocking (`@RetryableTopic`) |
|---|---|---|
| Order per key | **Kept** | **Lost** during retries |
| Head-of-line blocking | Yes: one bad record stalls the partition | No |
| Long back-off (minutes) | Dangerous (`max.poll.interval.ms`) | Fine |
| Extra topics | Only `.DLT` | N retry topics + `-dlt` |
| Use for | Order-sensitive streams (account ledger, state changes) | Independent events (emails, notifications, webhooks) |

A common setup combines both: a few quick blocking retries for blips, then non-blocking or DLT for longer failures.

## 5. Replaying a DLT

`POST /kafka/errors/dlt/replay?source=blocking`:
1. A short-lived consumer in group `lab-dlt-replayer-blocking` reads the DLT from its last committed offset.
2. Each record is re-sent to the main topic. The `kafka_dlt-*` and `retry_topic-*` headers are dropped, and `x-replayed-from` is added.
3. Offsets are committed **after** sending. A crash in between means a record is replayed twice, so it relies on the idempotent consumer.

Real-world options: an ops endpoint like this, a scheduled job, or Kafka UI "produce message". Only replay **after fixing the cause**, or the record goes straight back to the DLT.

## 6. Idempotent consumer

Kafka plus Spring is **at-least-once**: a crash after processing but before the offset commit means redelivery. Producers can also send duplicates (retries without idempotence, a user double-click, upstream replays). The consumer has to make duplicates harmless.

```sql
BEGIN;
  INSERT INTO processed_events (consumer_group, event_id) VALUES (?, ?);   -- duplicate key → already done → skip
  UPDATE wallet_balance SET balance = balance + ? WHERE account_id = ?;
COMMIT;
```

- **The same transaction** holds the marker and the effect. Marking in a separate step re-opens the gap.
- The event ID must come from the **producer** (business ID or UUID set once), never generated in the consumer.
- The lab's `crashAfterCommit=true` throws **after** the DB commit. The error handler redelivers, the duplicate key is hit, the record is skipped, and the balance is still correct.
- Alternatives:
  - **Naturally idempotent** writes: `UPSERT`, "set status = PAID", or `version` / `updated_at` checks that ignore older versions.
  - **Dedupe cache** (Redis `SETNX` with TTL): faster, but not atomic with the DB write.
- Clean up old `processed_events` rows after a period longer than any possible redelivery window.

## 7. Try it

```bash
E=localhost:8120/kafka/errors; J='Content-Type: application/json'

# blocking: TRANSIENT:2 succeeds on attempt 3; OK on the same key waits for it
curl -s -XPOST $E/blocking/send -H "$J" -d '{"commands":["TRANSIENT:2","OK"],"key":"k1"}'
# non-blocking: OK overtakes; TRANSIENT retried on -retry-0, -retry-1
curl -s -XPOST $E/nonblocking/send -H "$J" -d '{"commands":["TRANSIENT:2","OK"],"key":"k1"}'
curl -s $E/log | jq '.[] | {flow, commandId, type, topic, attempt}'

# FATAL → DLT at once; ALWAYS → 4 attempts → DLT
curl -s -XPOST $E/blocking/send -H "$J" -d '{"commands":["FATAL","ALWAYS"]}'
curl -s $E/dlt | jq '.[] | {dltTopic, originalTopic, originalOffset, exception, exceptionMessage}'
# Kafka UI → lab.errors.blocking.DLT → message headers kafka_dlt-*

# fix + replay
curl -s -XPOST "$E/bug?fixed=true"
curl -s -XPOST "$E/dlt/replay?source=blocking" | jq '{replayed, values}'   # ALWAYS succeeds, FATAL goes back to the DLT
curl -s -XPOST "$E/bug?fixed=false"

# idempotent consumer: 3 copies + 1 crash-after-commit → balance changes once per event
curl -s -XPOST $E/wallet/credit -H "$J" -d '{"accountId":"acc-1","amount":50,"copies":3}'
curl -s -XPOST $E/wallet/credit -H "$J" -d '{"accountId":"acc-1","amount":25,"crashAfterCommit":true}'
curl -s $E/wallet | jq     # acc-1 = 75.00, duplicatesSkipped >= 3
```

## 8. Interview answers (short)

**What happens by default when a `@KafkaListener` throws?** `DefaultErrorHandler` retries 9 more times with no delay, then logs the record and skips it. Without a recoverer the message is effectively lost.

**Transient vs non-transient errors?** Transient (timeouts, unavailable dependency, lock) can succeed later, so retry with back-off. Non-transient (validation, parsing, a bug for this input) will never succeed, so mark it not retryable and send it straight to the DLT.

**What's a DLT and what goes in it?** A topic for records that couldn't be processed after retries. It holds the original record plus headers for the original topic, partition, offset and exception. Monitor it, fix the cause, replay.

**Blocking vs non-blocking retries?** Blocking seeks back and retries in place: order is kept, but the partition stalls and the back-off must fit in `max.poll.interval.ms`. Non-blocking forwards to delayed retry topics: no stall, but per-key order is lost. Choose by whether ordering matters.

**Why must back-off stay below `max.poll.interval.ms` for blocking retries?** The consumer doesn't call `poll()` while it waits. Exceed the limit and the broker evicts it, a rebalance happens, and the record is redelivered elsewhere.

**How do you make a consumer idempotent?** Use a unique event ID from the producer and record it in a processed-events table in the same DB transaction as the business change, skipping on duplicate key. Alternatively, write in a naturally idempotent way (upserts, version checks).

**Isn't the idempotent producer enough?** No. It only removes duplicates from the producer's own retries. Consumer redelivery after a crash, upstream double sends and replays still happen.

**How do you replay a DLT safely?** After fixing the cause, re-publish with a tool that tracks its own progress (consumer group or offsets), strip the DLT and retry headers, and rely on idempotent consumers in case something is replayed twice.

**Poison pill vs a failing record?** A poison pill can't even be deserialized (Phase 4); it's never retryable. A failing record deserializes fine, but your logic throws; it may be retryable.

## Rapid fire

- Default back-off of `DefaultErrorHandler`? **`FixedBackOff(0, 9)`**: 10 attempts.
- DLT name used by `DeadLetterPublishingRecoverer`? **`<topic>.DLT`** (`@RetryableTopic` uses **`-dlt`**).
- Which partition does a DLT record go to? **The same partition number as the original.**
- Header with the original offset? **`kafka_dlt-original-offset`.**
- `@RetryableTopic` attempts = 4 means? **1 delivery + 3 retries.**
- Can `@RetryableTopic` keep ordering? **No**, not during retries.
- Batch listener error handling? **`BatchListenerFailedException(index)`** tells the handler which record failed. Records before it are committed and the rest retried.
- How do you stop retrying a specific exception? **`addNotRetryableExceptions(...)`** or `@RetryableTopic(exclude=...)`.
- Where do failed deserializations go? To the **recoverer**, immediately; they're not retryable.

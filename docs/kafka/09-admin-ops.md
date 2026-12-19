# Phase 9: Admin and ops

Code: `services/kafka-lab/src/main/java/com/example/kafkalab/ops/`

| File | What it shows |
|------|---------------|
| `OpsConfig.java` | One long-lived `Admin` client with short timeouts; registers the instrumentation; enables scheduling |
| `AdminOpsService.java` | What the CLI tools do, through the Java Admin API: cluster, topics, configs, partitions, delete-records, offsets for a timestamp, groups, lag, offset reset. Includes safety guards and Kafka error → HTTP mapping |
| `KafkaInstrumentation.java` | A BeanPostProcessor that adds client metrics, observation (timers + tracing) and an **end-to-end latency** interceptor to every hand-built factory, template and container |
| `ConsumerLagMonitor.java` | Lag of every group every 10 s, published as the gauge `kafka_lab_consumer_lag{group,topic}` |
| `KafkaHealthIndicators.java` | `kafkaCluster`, `kafkaListeners` and `kafkaStreams` health; readiness vs liveness groups |
| `TracingDemo.java` | A trace continuing producer → broker → consumer through the W3C `traceparent` header |
| `OpsController.java` | `/kafka/ops/**` |

Test: `OpsIntegrationTest` (8 scenarios). At the end of Phase 9 the whole suite had 66 tests, and they passed on 2 runs in a row (current total: [12-cheatsheet.md](12-cheatsheet.md#test-suite)). `observability/prometheus.yml` now scrapes `kafka-lab` at `host.docker.internal:8120`.

---

## 1. The Admin API (`Admin` / `AdminClient`)

| CLI | Admin API | Lab endpoint |
|---|---|---|
| `kafka-topics --describe` | `describeTopics`, `describeConfigs`, `listOffsets` | `GET /kafka/ops/topics/{t}` (leader, replicas, ISR, under-replicated, begin/end offsets, config overrides) |
| `kafka-topics --create/--delete` | `createTopics`, `deleteTopics` | `POST/DELETE /kafka/ops/topics` (`lab.ops.*` only) |
| `kafka-topics --alter --partitions` | `createPartitions(increaseTo(n))` | `POST /topics/{t}/partitions?count=` |
| `kafka-configs --alter` | `incrementalAlterConfigs` (SET / DELETE) | `PUT/DELETE /topics/{t}/configs/{key}` |
| `kafka-delete-records` | `deleteRecords(beforeOffset)` | `POST /topics/{t}/delete-records` |
| `kafka-get-offsets --time` | `listOffsets(OffsetSpec.forTimestamp)` | `GET /topics/{t}/offsets?timestamp=` |
| `kafka-consumer-groups --list/--describe` | `listConsumerGroups`, `describeConsumerGroups`, `listConsumerGroupOffsets` | `GET /kafka/ops/groups[/{g}]` |
| `kafka-consumer-groups --reset-offsets` | `alterConsumerGroupOffsets` | `POST /groups/{g}/reset?topic=&to=` |
| `kafka-consumer-groups --delete` | `deleteConsumerGroups` | `DELETE /groups/{g}` |
| `kafka-broker-api-versions`, `kafka-metadata-quorum` | `describeCluster` | `GET /kafka/ops/cluster` |

Points worth knowing (most found while building and testing this phase):

* **Every call is asynchronous** and returns a `KafkaFuture`. Always use `get(timeout)`, and unwrap `ExecutionException.getCause()` to see the real Kafka error. The lab maps it: unknown topic or group → 404; already exists, group not empty, active members → 409; invalid → 400; timeout → 503.
* **Keep one `Admin` instance.** It is thread-safe. `KafkaAdmin` (Spring) creates a client per call, which is fine for topic creation at startup but wasteful for lag every 10 s. Use short `request.timeout.ms` and `default.api.timeout.ms`, so an ops endpoint fails fast when the broker is down.
* **Metadata is eventually consistent.** `createTopics().all()` completes when the *controller* has accepted the topic. An immediate `describeTopics` can still return `UnknownTopicOrPartition`; the lab hit this as a flaky test. `createTopic` and `increasePartitions` now wait for the metadata to show the change. Scripts that create a topic and produce to it straight away hit the same problem.
* **Partitions can only increase.** The test confirms that shrinking returns 400. Adding partitions changes `hash(key) % n`, so per-key order breaks across the change (Phase 7).
* `deleteRecords` moves the **log start offset**: earlier records become unreadable immediately, and the space is freed later. Uses: removing bad data, or GDPR deletes on non-compacted topics.
* **Offset reset needs an empty group.** Live members would overwrite the new offsets with their next commit, so the broker refuses (`UnknownMemberId` / not empty). The lab checks `members()` first and returns 409. Tested against the running Phase 3 group.
* Lag for N groups takes **2 round trips**: one batched `listConsumerGroupOffsets(Map<group,spec>)` and one batched `listOffsets`. Not 2×N calls.
* Lab safety guards: create, delete and truncate only `lab.ops.*`; alter only `lab.*`; reset or delete only groups named `lab-*`.

## 2. Consumer lag

`lag = log-end offset − committed offset` (for `read_committed` consumers, use the LSO).

| Source | Pros | Cons |
|---|---|---|
| Client metric `kafka.consumer.fetch.manager.records.lag.max` | Free, per consumer | **Disappears when the consumer is dead or stuck**, which is exactly when you need it; it also only sees partitions currently assigned |
| Measuring from outside with Admin (`ConsumerLagMonitor`) | Works for dead groups and other apps' groups | Polling cost; reflects the commit interval |
| Burrow / kafka-exporter (already in `observability/prometheus.yml`) / Kafka UI | Production-grade, sliding-window status | Another component to run |

Alert on **lag that keeps rising over time** or on **time lag** (how old the oldest unconsumed record is), not on a fixed record count. 10 000 records can be 1 s on one topic and 1 hour on another. Lag is a metric, **not** a health check.

## 3. Metrics (Micrometer → `/actuator/prometheus`)

| Family | Source | Examples |
|---|---|---|
| `kafka_producer_*` | `MicrometerProducerListener` (Kafka client metrics) | `record_send_total`, `request_latency_avg`, `record_error_total`, `buffer_available_bytes`, `batch_size_avg` |
| `kafka_consumer_*` | `MicrometerConsumerListener` | `fetch_manager_records_consumed_total`, `fetch_manager_records_lag_max`, `coordinator_rebalance_total`, `commit_latency_avg` |
| `kafka_stream_*` | Boot's `KafkaStreamsMicrometerListener` | process rate and latency, `dropped_records`, state-store metrics |
| `spring_kafka_template_seconds` | Template observation | send latency, with an `error` tag |
| `spring_kafka_listener_seconds` | Container observation | listener processing time per listener id |
| `kafka_lab_e2e_latency_seconds{topic}` | `EndToEndLatencyInterceptor` | **now − record timestamp**: the delay users actually experience (p50/p95/p99) |
| `kafka_lab_consumer_lag{group,topic}` | `ConsumerLagMonitor` | lag from outside |

Gotchas:
* **Boot only instruments the factories it auto-configures.** This lab builds every factory by hand, so nothing was measured until `KafkaInstrumentation` added the listeners. Raw `new KafkaProducer(...)` instances (the benchmark, the DLT replayer) need `KafkaClientMetrics` bound manually.
* Prometheus requires **every meter with the same name to have the same tag keys**, so every factory gets a `factory` tag.
* Don't request the `MeterRegistry` inside a BeanPostProcessor. That creates it before its own customizers run. The lab resolves it lazily, when a client is created or a record arrives.
* End-to-end latency includes clock skew between hosts. Replays and retries of old records show huge values; filter those out or tag them.

GET `/kafka/ops/metrics` gives a quick overview of the meter families plus end-to-end latency per topic.

## 4. Tracing through Kafka

```
HTTP / Observation "lab.ops.trace-demo"   traceId T
  └─ KafkaTemplate.send (observationEnabled) → span "send"   → header traceparent: 00-T-<spanId>-01
        ⋯ broker ⋯
     container (observationEnabled) extracts traceparent → span "receive" (same T)
        └─ listener: tracer.currentSpan() = T, MDC traceId = T → every log line: [kafka-lab,T,spanId]
```

* Needs `micrometer-tracing-bridge-brave` (or `-otel`), **`setObservationEnabled(true)` on templates and on container properties** (it's off by default in Spring Kafka), and a sampling probability above 0. The lab samples 100%; the default is 10%.
* Without observation, the trace **stops at the producer**, and the consumer starts a new one. That was the first test result here, before observation was enabled. Sign: no `traceparent` header on the record.
* Batch listeners get a span per batch, not per record. Records in one batch can belong to different traces.
* Spans are exported to Zipkin (`ZIPKIN_ENDPOINT`). Tests exclude `ZipkinAutoConfiguration`, because Boot 3.2 has no switch to turn off export only.
* Testing: `@SpringBootTest` **turns off tracing and metrics export by default**. Without `@AutoConfigureObservability`, the tracer does nothing (no header) and `/actuator/prometheus` returns 404. Both happened here.

## 5. Health

```
/actuator/health            → kafkaCluster (describeCluster 3 s), kafkaListeners, kafkaStreams, db, diskSpace...
/actuator/health/readiness  → readinessState + kafkaCluster + kafkaStreams
/actuator/health/liveness   → livenessState only
```

* **Readiness** answers "should I get traffic?". It's fine to include broker reachability and Streams state, so the pod is taken out of the load balancer.
* **Liveness** answers "is this process broken?". Never include external dependencies: a broker outage would make every pod restart repeatedly, and that doesn't fix the broker.
* `kafkaListeners` is DOWN only when `isInExpectedState()` is false, meaning a container stopped because of a fatal error or authorization failure. Containers stopped on purpose (Phase 3 stop endpoint, `autoStartup=false`) are reported as stopped but healthy.
* `kafkaStreams`: RUNNING or REBALANCING → UP; ERROR or NOT_RUNNING → DOWN.

## 6. Operations checklist (interview favourite)

| Watch | Why |
|---|---|
| **Under-replicated partitions** (ISR < replicas) / under-min-ISR | Data at risk; `acks=all` producers fail when ISR < `min.insync.replicas` |
| **Offline partitions** (leader = null) | Unavailable: nobody can read or write |
| Active controller count = 1 | 0 or 2 means a controller or quorum problem |
| Consumer lag (growing over time) | Consumers slower than producers, or stuck |
| Request latency (produce/fetch p99), request queue | Broker overloaded |
| Disk usage / retention | A full disk takes the broker offline |
| Rebalance rate (`coordinator_rebalance_total`) | Rebalance storms: `max.poll.interval.ms`, slow processing, deploys (use static membership and cooperative-sticky) |
| Producer `record_error_rate` / `record_retry_rate` | Delivery problems |
| ISR shrink/expand rate | Flapping replicas: network or GC |

---

## Curl experiments

```bash
O=http://localhost:8120/kafka/ops
curl $O/cluster
curl "$O/brokers/1/configs?filter=retention"
curl $O/topics/lab.consumer.events
curl -X POST -H 'Content-Type: application/json' $O/topics \
     -d '{"name":"lab.ops.demo","partitions":2,"replicationFactor":1,"configs":{"retention.ms":"3600000"}}'
curl -X PUT "$O/topics/lab.ops.demo/configs/max.message.bytes?value=2048"
curl -X DELETE $O/topics/lab.ops.demo/configs/retention.ms          # back to default
curl -X POST "$O/topics/lab.ops.demo/partitions?count=4"
curl -X POST "$O/topics/lab.ops.demo/delete-records?partition=0&beforeOffset=1"
curl "$O/topics/lab.consumer.events/offsets?timestamp=$(($(date +%s)*1000-3600000))"   # 1 h ago
curl $O/groups; curl $O/groups/lab-consumer-group
curl -i -X POST "$O/groups/lab-consumer-group/reset?topic=lab.consumer.events&to=earliest"   # 409: active
curl -X POST localhost:8120/kafka/consumer/listeners/group-demo/stop                       # Phase 3 endpoint
curl -X POST "$O/groups/lab-consumer-group/reset?topic=lab.consumer.events&to=earliest"     # now OK
curl "$O/lag?refresh=true"
curl $O/metrics
curl -X POST "$O/trace?message=hi"
curl localhost:8120/actuator/health | jq
curl localhost:8120/actuator/health/readiness
curl -s localhost:8120/actuator/prometheus | grep -E 'kafka_lab_|spring_kafka_template'
```

Grafana / Prometheus: `sum by (group) (kafka_lab_consumer_lag)`, `histogram_quantile` isn't needed because p95/p99 are published directly: `kafka_lab_e2e_latency_seconds{quantile="0.99"}`.

---

## Interview answers

**Q: How do you monitor consumer lag, and what do you alert on?**
Lag = log-end offset minus committed offset, per partition. Measure it from outside (Admin API, Burrow, kafka-exporter), because the client's own `records-lag-max` disappears when the consumer dies. Alert on lag that keeps rising or on time lag, not on a fixed number. Then check: is the consumer alive, has it hit `max.poll.interval.ms`, is it rebalancing, is a slow dependency involved, or are there too few partitions for the consumers?

**Q: How do you reset a consumer group's offsets?**
Stop every member first, because an active group rejects the reset and live consumers would overwrite it anyway. Then `kafka-consumer-groups --reset-offsets --to-earliest|--to-datetime|--shift-by --execute`, or `Admin.alterConsumerGroupOffsets`. Use `--dry-run` first. If the consumers aren't idempotent, expect reprocessing.

**Q: Which Kafka metrics matter most?**
Broker: under-replicated and offline partitions, active controller count, request latency, ISR shrinks, disk. Producer: error and retry rate, request latency, buffer usage. Consumer: lag, records consumed rate, rebalance rate, commit latency. Application: end-to-end latency (now − record timestamp) and listener processing time.

**Q: How does distributed tracing work across Kafka?**
The producer side injects the trace context into record headers (W3C `traceparent`, or B3). The consumer side extracts it and starts a child span, so the trace continues across the asynchronous gap. In Spring Kafka 3, turn on observation on both the template and the container. Without it the trace breaks at the broker.

**Q: Should Kafka connectivity be part of the health check?**
Readiness: yes, so a pod that can't reach Kafka stops getting traffic. Liveness: no, because restarting doesn't fix a broker outage and can cause restart storms. Report a listener as DOWN only when it stopped unexpectedly.

**Q: Increasing partitions: what are the risks?**
You can only increase. Keys are remapped, so per-key order breaks for new records and data for a key ends up split across old and new partitions. Keyed state (Streams stores, co-partitioned joins) can break. It also triggers a rebalance. It's better to over-partition at creation or migrate to a new topic.

## Rapid fire

| Q | A |
|---|---|
| Java class for kafka-topics / consumer-groups | `Admin` (`AdminClient`) |
| Admin results type | `KafkaFuture` (use `get(timeout)`) |
| Change a topic config at runtime | `incrementalAlterConfigs` (SET / DELETE / APPEND / SUBTRACT) |
| Revert a topic config to the broker default | `OpType.DELETE` |
| Shrink partitions? | Impossible |
| Purge old records from a delete-policy topic | `deleteRecords(beforeOffset)` |
| Offset at a point in time | `listOffsets(OffsetSpec.forTimestamp(ts))` (-1 → none, use end) |
| Reset offsets condition | Group has no active members |
| Lag formula | end offset (or LSO) − committed offset |
| Client lag metric | `records-lag-max` |
| Under-replicated means | ISR size < replica count |
| Offline partition | No leader |
| Readiness vs liveness for Kafka | Readiness only |
| Trace header | `traceparent` (W3C) or `b3` |
| Enable tracing in Spring Kafka 3 | `setObservationEnabled(true)` on template + container properties |
| Spring Kafka timers | `spring.kafka.template`, `spring.kafka.listener` |
| Bind client metrics to Micrometer | `MicrometerProducerListener` / `MicrometerConsumerListener` / `KafkaClientMetrics` |
| Streams metrics binder | `KafkaStreamsMicrometerListener` |
| Test annotation to keep tracing/metrics export on | `@AutoConfigureObservability` |
| External lag tools | Burrow, kafka-exporter, Kafka UI, Cruise Control (balancing) |

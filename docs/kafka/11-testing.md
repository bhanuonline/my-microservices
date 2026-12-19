# Phase 11: Testing Kafka applications

Phase 11 adds the missing levels of the test pyramid (Kafka mocks, Testcontainers) and reviews the test approaches the earlier phases already use.

Most new code is in `services/kafka-lab/src/test/java/com/example/kafkalab/`.

| New in Phase 11 | Level | What it shows |
|---|---|---|
| `errors/CommandProcessorTest` (5) | Pure unit | Business logic behind a listener, with no Kafka at all |
| `basic/BasicProducerMockTest` (3) | Kafka mock | `MockProducer`: happy path, a broker error injected with `errorNext`, a synchronous send error that **escapes** the producer's catch blocks |
| `errors/DltReplayerMockTest` (2) | Kafka mock | `MockConsumer` + `MockProducer` driving a raw poll loop: replay, header stripping, commit after send |
| `testing/KafkaContainerIntegrationTest` (2) | Real broker (Docker) | REST → real `cp-kafka:7.6.0` → listener; **broker outage** (container paused), then recovery |
| `TestKafkaLabApplication` | Dev runner | `mvn spring-boot:test-run` starts the app with a throw-away Kafka container. No compose file needed |
| `testing/LabTestProperties`, `testing/ReusableMockProducer` | Helpers | Properties without Spring; a MockProducer that survives `KafkaTemplate` closing it |

Production change for testability: `DltReplayer` used `new KafkaConsumer<>(cfg)`. It now calls `consumerFactory.createConsumer(group, null, null, overrides)`, so a test can inject a `MockConsumerFactory`.

Suite status at the end of Phase 11: **96 tests, 0 failures, 2 skipped**. The 2 skips are the Testcontainers tests, because Docker is not running. The suite passed on 2 runs and takes about 110 s.
> **Not verified:** `KafkaContainerIntegrationTest` and `TestKafkaLabApplication` compile but have **never run**, because Docker was down. Start Docker, then run `mvn test -Dtest=KafkaContainerIntegrationTest`.

---

## 1. The test pyramid for Kafka

```
                    ▲ slow, few
   Testcontainers   │  real image, real network, real broker configs        KafkaContainerIntegrationTest
   ─────────────────┤
   Secured test kit │  KafkaClusterTestKit with SASL/SSL/ACL overrides        Security/TlsIntegrationTest
   ─────────────────┤
   @EmbeddedKafka   │  in-JVM KRaft broker + full Spring context              *IntegrationTest (10 classes)
   ─────────────────┤
   TopologyTestDriver│ Streams topology, no broker, controlled time         LabTopologyTest
   ─────────────────┤
   Mock clients     │  MockProducer / MockConsumer (+ Spring Mock*Factory)  BasicProducerMock, DltReplayerMock
   ─────────────────┤
   Pure unit        │  logic without Kafka types                             CommandProcessor, VipPartitioner,
                    ▼ fast, many                                             KafkaSecurityConfig
```

| Tool | Gives you | Doesn't give you | Speed |
|---|---|---|---|
| Plain unit test | Business rules | Anything Kafka | µs |
| `MockProducer` / `MockConsumer` | The client API contract; error injection (`errorNext`, `sendException`, `setPollException`); full control of rebalances | Serialization on the wire, real ordering, partitions, broker behaviour, Spring listener containers | ms |
| `TopologyTestDriver` | Whole Streams topologies, state stores, **wall-clock and stream-time control** (punctuators, windows, suppress) | Threads, rebalances, real RocksDB lifecycle, EOS | ms |
| `@EmbeddedKafka` (`EmbeddedKafkaKraftBroker`) | A real Kafka protocol in the JVM; listeners, retries, DLT, transactions, consumer groups | A specific broker image or version, networking failures. SASL/SSL (forced to PLAINTEXT, see Phase 10) | seconds per context |
| `KafkaClusterTestKit` | Embedded **plus** per-node overrides (SASL, SSL, ACLs, multiple brokers) | Same as embedded; an internal Kafka API that can change between versions | seconds |
| Testcontainers | The production image and version; pausing or stopping the broker; Schema Registry and Connect containers | Speed; needs Docker (and DinD or a socket in CI) | 5–20 s startup |

Rule of thumb: put **most** tests at the bottom. Use `@EmbeddedKafka` for the Spring wiring (one test per listener style or error strategy). Use Testcontainers for the few things that need the real broker.

## 2. Mock clients: what was learned

**`MockProducer`**
```java
var mock = new MockProducer<>(autoComplete, new StringSerializer(), new StringSerializer());
var template = new KafkaTemplate<>(new MockProducerFactory<>(() -> mock));
mock.history();                       // everything sent: topic, key, value, headers
mock.errorNext(new RecordTooLargeException(..));  // with autoComplete=false: fail the oldest pending send
mock.sendException = new SerializationException(..); // make send() itself throw
```
* **Gotcha found:** `KafkaTemplate` **closes the producer after every send** unless the factory shares one producer (`DefaultKafkaProducerFactory` does). With a raw `MockProducerFactory(() -> mock)`, the second send fails with *"MockProducer is already closed"*. Fix: return a new mock each time, or ignore `close()` (`ReusableMockProducer`).
* `send()` blocks on the ack. To fail it *later*, call it on another thread, wait for `history().size() == 1`, then `errorNext(...)`.
* **Bug the mock exposed:** `BasicProducer` only translates errors that come back through the *future*. The real `KafkaProducer` reports most errors there, including buffer-full `TimeoutException`. But a `SerializationException` is thrown by `send()` itself, so the caller gets a raw Kafka exception, and `GlobalErrorHandler` maps it to 503. That is the wrong status, because it's a client bug, not an outage. The test pins this behaviour down; deciding the fix is left open.

**`MockConsumer`**
```java
consumer.schedulePollTask(() -> {               // runs INSIDE the next poll()
    consumer.updateBeginningOffsets(Map.of(tp, 0L));   // reset policy needs a position
    consumer.rebalance(List.of(tp));                   // subscribe() alone assigns nothing
    consumer.addRecord(new ConsumerRecord<>(tp.topic(), 0, 0L, "k", "v"));
});
consumer.committed(Set.of(tp));                  // assert what the code committed
consumer.setPollException(new KafkaException(..));   // fail the next poll
```
* Polls return immediately, so loops that end after N empty polls finish at once.
* Code that closes the consumer (try-with-resources) makes later assertions throw. Override `close()` in a subclass to keep it inspectable.
* `MockConsumerFactory` only helps if the code **asks a factory** for its consumer. Hidden `new KafkaConsumer<>()` calls are untestable, so pass a factory in (see `DltReplayer`).

## 3. `@EmbeddedKafka`: patterns used in Phases 1–10

```java
@SpringBootTest(properties = "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}")
@EmbeddedKafka(partitions = 1, kraft = true)
```
* **Wait for assignment before asserting:** `ContainerTestUtils.waitForAssignment(registry.getListenerContainer(id), partitions)`. Most "flaky Kafka tests" are tests that produce before the group has its partitions (or without `auto.offset.reset=earliest`).
* **Assert asynchronously:** Awaitility `await().atMost(..).untilAsserted(..)`. Never use `Thread.sleep`.
* **Isolate by data, not by context:** unique keys or ids per test (UUIDs, as in Phase 5's command ids), and `clear()` on in-memory logs in `@BeforeEach`. Recreating contexts costs seconds.
* **Context caching:** Spring reuses a context only when the configuration is *identical*. Different `@EmbeddedKafka` attributes, `@MockBean`s or properties mean one more context and one more broker. The 10 integration classes here share a few configurations. A shared meta-annotation (`@KafkaLabIntegrationTest`) would make that explicit.
* **Broker settings for tests:** `brokerProperties = {"transaction.state.log.replication.factor=1", "transaction.state.log.min.isr=1"}` for transactions (Phase 6). The defaults expect 3 brokers.
* **Read what was produced:** `KafkaTestUtils.consumerProps(...)` plus `getRecords(consumer)` / `getSingleRecord`, or a raw consumer with `read_committed` (Phase 6).
* **Slow tests:** `ConsumerLabIntegrationTest` (≈32 s) and `ErrorsIntegrationTest` (≈24 s) take half the suite. The time goes to real waiting: back-off delays, rebalance timeouts, session timeouts. Shrink back-offs through properties in tests rather than deleting the scenarios.

## 4. Streams: `TopologyTestDriver` (Phase 8)

* `createInputTopic` / `createOutputTopic` with serdes; `pipeInput(key, value, timestamp)` controls **stream time**.
* `advanceWallClockTime(..)` fires `WALL_CLOCK_TIME` punctuators. Windows and `suppress` close when *stream time* passes the grace period: send a later record.
* `getKeyValueStore(name)` inspects state directly.
* Caching (`statestore.cache.max.bytes`) must be 0 in tests, or updates are de-duplicated and assertions miss records (`LabTopology.commonProps()`).
* Use one `StreamsIntegrationTest` with a real embedded broker for interactive queries and state. Everything else uses the driver.

## 5. Secured brokers in tests (Phase 10)

`EmbeddedKafkaKraftBroker` forces `EXTERNAL:PLAINTEXT`. `KafkaClusterTestKit` with `brokerNodes().get(0).propertyOverrides()` can run SASL_PLAINTEXT with SCRAM and ACLs, or SSL with `ssl.client.auth=required`. The TLS test **runs the same `gen-certs.sh`** used for Docker, so the script itself is tested too.

## 6. Testcontainers

```java
@Testcontainers(disabledWithoutDocker = true)     // skip, don't fail, without Docker
@SpringBootTest
class KafkaContainerIntegrationTest {
    @Container static final KafkaContainer KAFKA =
        new KafkaContainer(DockerImageName.parse("confluentinc/cp-kafka:7.6.0")).withKraft();

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        r.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    }
}
```
* **`@ServiceConnection` trap:** it publishes a `KafkaConnectionDetails` bean that only Boot's **auto-configured** Kafka beans read. This lab builds its own factories from `${spring.kafka.bootstrap-servers}`, so a service connection would silently leave them pointing at `localhost:9092`. Use `@DynamicPropertySource`.
* **One container per class**: `static` `@Container`. **One per JVM**: a singleton holder class with a static `start()`, inherited by all tests. Add `.withReuse(true)` plus `testcontainers.reuse.enable=true` in `~/.testcontainers.properties` to keep it **between** runs during development.
* **Outage test:** `docker pause` freezes the broker with the TCP connection still open. The 10 s timeout in `BasicProducer.send` fires (`KafkaSendException`). After unpausing, the *same* producer recovers. Because `delivery.timeout.ms` (120 s) hadn't expired, the "failed" record may still arrive later. **A timeout means the outcome is UNKNOWN**, so callers retry with idempotent keys, not "send it again blindly".
* Other containers for the full picture: `confluentinc/cp-schema-registry` (Avro, Phase 4b), `Network.newNetwork()` for broker + registry, and Toxiproxy for latency or packet loss.
* CI: needs a Docker socket (GitHub Actions `ubuntu-latest` has one). On Kubernetes runners use DinD, or a Testcontainers Cloud style remote Docker.

**Dev loop without compose** (`TestKafkaLabApplication`):
```java
SpringApplication.from(KafkaLabApplication::main).with(LocalKafka.class).run(args);
// LocalKafka: @Bean KafkaContainer + DynamicPropertyRegistry → spring.kafka.bootstrap-servers
```
```bash
cd services/kafka-lab && mvn spring-boot:test-run      # app on :8120 + fresh Kafka container
```

## 7. What to test at which level

| Concern | Level |
|---|---|
| Mapping, validation, idempotency rules, saga decisions | Unit |
| Producer error translation, headers set, key choice, poll-loop commit order | Mock clients |
| Streams joins, windows, dedupe, punctuators | `TopologyTestDriver` |
| `@KafkaListener` config, error handler, retry topics, DLT, transactions, concurrency, rebalances | `@EmbeddedKafka` |
| Auth and ACLs | Secured test kit, or Testcontainers with the secure compose settings |
| Image upgrades, broker outages, compatibility with Schema Registry or Connect | Testcontainers |
| Message **contracts** between teams | Schema Registry compatibility checks (`BACKWARD`) in CI, or consumer-driven contract tests (Pact supports Kafka messages) |
| Throughput and latency | Not unit tests: Phase 2's benchmark, `kafka-producer-perf-test`, k6/xk6-kafka |

---

## Commands

```bash
cd services/kafka-lab
mvn test                                                   # all 96 (2 skipped without Docker)
mvn test -Dtest='*MockTest,CommandProcessorTest'           # the fast layer, < 1 s of test time
mvn test -Dtest=LabTopologyTest                            # Streams, no broker
mvn test -Dtest='Security*Test,TlsIntegrationTest'         # secured brokers
mvn test -Dtest=KafkaContainerIntegrationTest              # needs Docker running
mvn spring-boot:test-run                                   # app + Kafka container
```

---

## Interview answers

**Q: How do you test a Kafka consumer in Spring Boot?**
Keep the listener thin and unit-test the logic it delegates to. Test the wiring once with `@EmbeddedKafka`: wait for partition assignment, produce, and assert with Awaitility. Cover the error handler, retries and DLT there too, with short back-offs. Use Testcontainers for a few end-to-end tests against the real image.

**Q: `@EmbeddedKafka` vs Testcontainers?**
Embedded runs in the JVM: no Docker, starts in seconds, real protocol. But it isn't your production image, can't simulate network failures, and in Spring it can't do SASL or SSL. Testcontainers runs the real broker image: slower, needs Docker, and you get version parity plus outage tests. Use both: embedded for breadth, containers for fidelity.

**Q: What are `MockProducer` and `MockConsumer` good for?**
Fast tests of code that uses the client API directly: what was sent (`history()`), how errors are handled (`errorNext`, `sendException`, `setPollException`), rebalance handling and commit order. They can't test serialization on the wire, partitioning across a real cluster, or Spring listener containers. Design for them: get clients from an injected factory.

**Q: How do you avoid flaky Kafka tests?**
Wait for partition assignment, use `auto.offset.reset=earliest` for test groups, use unique keys or groups per test, and await instead of sleeping. Use short but non-zero timeouts, keep the context shared, and keep assertions on in-memory projections thread-safe. Never depend on ordering across partitions.

**Q: How do you test Kafka Streams?**
`TopologyTestDriver`: pipe records with explicit timestamps, advance wall-clock time for punctuators, and read output topics and state stores. Disable caching in tests. Add one integration test with a real broker for interactive queries, rebalances and EOS.

**Q: Something a test revealed?**
A mock-producer test showed that `SerializationException` is thrown synchronously by `send()` and bypasses the error translation that only wraps the future. Also, a Testcontainers outage test showed that a send timeout doesn't mean the message was lost: the producer can still deliver it until `delivery.timeout.ms` runs out.

## Rapid fire

| Q | A |
|---|---|
| Spring annotation for an in-JVM broker | `@EmbeddedKafka(kraft = true)` |
| Property with its address | `spring.embedded.kafka.brokers` |
| Wait until a listener owns its partitions | `ContainerTestUtils.waitForAssignment` |
| Read one record in a test | `KafkaTestUtils.getSingleRecord` |
| Fail a pending MockProducer send | `errorNext(e)` (with `autoComplete=false`) |
| Run code inside MockConsumer.poll | `schedulePollTask` |
| Assign partitions in MockConsumer | `rebalance(partitions)` + `updateBeginningOffsets` |
| Spring factories for mocks | `MockProducerFactory`, `MockConsumerFactory` |
| Why KafkaTemplate breaks a single MockProducer | It closes the producer after each send |
| Streams test tool | `TopologyTestDriver` (kafka-streams-test-utils) |
| Fire wall-clock punctuators | `advanceWallClockTime` |
| Skip container tests without Docker | `@Testcontainers(disabledWithoutDocker = true)` |
| Feed a container address into properties | `@DynamicPropertySource` |
| When `@ServiceConnection` is enough | Only with Boot's auto-configured Kafka beans |
| Keep a container between runs | `.withReuse(true)` + `testcontainers.reuse.enable=true` |
| App + container dev loop | `SpringApplication.from(..).with(..)` / `spring-boot:test-run` |
| SASL/SSL embedded broker | `KafkaClusterTestKit` + `propertyOverrides()` |
| Transactions on a 1-broker test cluster | `transaction.state.log.replication.factor=1`, `min.isr=1` |
| Producer send timed out: delivered? | Unknown: may still arrive until `delivery.timeout.ms` |

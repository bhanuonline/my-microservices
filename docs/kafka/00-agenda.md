# Kafka — agenda (`services/kafka-lab`)

A dedicated, hands-on Kafka service. One package per concept, each triggered by REST,
verified in Kafka UI (http://localhost:8085) and in the logs.

- Module: `services/kafka-lab` · port **8120** · Swagger: http://localhost:8120/swagger-ui.html
- Stack: Spring Boot 3.2.5, Java 17, Spring for Apache Kafka, broker from `kafka-compose.yml` (cp-kafka 7.6.0, KRaft)

```bash
docker compose -f kafka-compose.yml up -d
cd services/kafka-lab && mvn spring-boot:run
```

| # | Phase | Status | Notes |
|---|-------|--------|-------|
| 1 | Basics & setup — Java producer/consumer config, `NewTopic` + `KafkaAdmin`, String producer, `@KafkaListener` | ✅ done | [01-basics.md](01-basics.md) |
| 2 | Producer deep dive — keys/partitioning, custom partitioner, sync vs async, acks/retries/batching/compression, idempotence, headers, interceptors | ✅ done | [02-producer.md](02-producer.md) |
| 3 | Consumer deep dive — groups, rebalancing, commit modes, offset reset/seek/replay, batch listeners, `@TopicPartition`, pause/resume, filtering | ✅ done | [03-consumer.md](03-consumer.md) |
| 4 | Serialization — JSON, multiple types per topic, `ErrorHandlingDeserializer` (poison pills), Avro (optional) | ✅ done (Avro: concept only) | [04-serialization.md](04-serialization.md) |
| 5 | Error handling — `DefaultErrorHandler` + backoff, retryable vs not, DLT, `@RetryableTopic`, DLT replay, idempotent consumer | ✅ done | [05-error-handling.md](05-error-handling.md) |
| 6 | Delivery guarantees & transactions — at-most/at-least/exactly-once, transactional producer, consume-process-produce, `read_committed`, outbox | ✅ done | [06-transactions.md](06-transactions.md) |
| 7 | Advanced patterns — request-reply, log compaction, ordering, event sourcing/CQRS, saga | ✅ done | [07-patterns.md](07-patterns.md) |
| 8 | Kafka Streams — stateless, stateful, windowing, joins, interactive queries | ✅ done | [08-kafka-streams.md](08-kafka-streams.md) |
| 9 | Admin & ops — `AdminClient`, consumer lag, metrics, tracing, health | ✅ done | [09-admin-ops.md](09-admin-ops.md) |
| 10 | Security (optional) — SASL/SSL, ACLs | ✅ done | [10-security.md](10-security.md) |
| 11 | Testing — `@EmbeddedKafka`, Testcontainers, `TopologyTestDriver` | ✅ done | [11-testing.md](11-testing.md) |
| 12 | Docs — per-phase deep dive + interview Q&A + rapid fire, Postman collection | ✅ done | [12-cheatsheet.md](12-cheatsheet.md) · `services/kafka-lab/postman/` |

## Postman

`services/kafka-lab/postman/kafka-lab.postman_collection.json` has 137 requests, one folder per phase. Import it with
`kafka-lab.local.postman_environment.json`. `PostmanCoverageTest` and `PostmanCollectionRunTest` keep it in sync with
the code. Revision page: [12-cheatsheet.md](12-cheatsheet.md).

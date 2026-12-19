# Phase 4 — Serialization

Code: `services/kafka-lab/src/main/java/com/example/kafkalab/serde/`

| File | What it shows |
|------|---------------|
| `event/OrderEvent.java` | Sealed interface + 4 record types; type travels in the **`__TypeId__` header** |
| `event/PaymentEvent.java` | Sealed interface + `@JsonTypeInfo(property="type")`; type travels **inside the JSON** |
| `SerdeConfig.java` | `JsonSerializer` / `ErrorHandlingDeserializer(JsonDeserializer)` built as objects, type-id mapping, trusted packages, error handler |
| `OrderEventsListener.java` | Class-level `@KafkaListener` + `@KafkaHandler` per type + `isDefault` handler |
| `PaymentEventsListener.java` | One method for the whole sealed hierarchy |
| `SerdeProducer.java` | Typed sends + **raw String** sends, to craft bad or evolved payloads |
| `SerdeLog.java` | What was received, and the poison pills (raw bytes + error) |

Test: `SerdeIntegrationTest`: routing, wire format, `@JsonTypeInfo` from a non-Spring producer, schema evolution, 4 kinds of poison pill.

## 1. Basics

Kafka stores **bytes only**. The producer's `Serializer<T>` turns an object into `byte[]`, and the consumer's `Deserializer<T>` reverses it. The broker never looks inside. Both sides must agree on the format, which is the **contract** between services.

Built in: `StringSerializer`, `ByteArraySerializer`, `LongSerializer`, `UUIDSerializer`, and others.
Spring: `JsonSerializer`/`JsonDeserializer`, `ErrorHandlingDeserializer`, `DelegatingByTypeSerializer`, `ParseStringDeserializer`.
Schema-based: Avro, Protobuf and JSON Schema serializers with a **Schema Registry** (Confluent or Apicurio).

## 2. Several event types on one topic

Why put them on one topic? **Ordering.** Every event of an order (created → paid → shipped → cancelled) must be read in order, and ordering only exists inside a partition. So they share a topic and a key.

### Option A: type in a header (orders)

```
key:     ORD-42
headers: __TypeId__ = orderCreated
value:   {"orderId":"ORD-42","customerId":"CUST-7","amount":149.90,"items":["SKU-1","SKU-2"],"occurredAt":"2026-12-18T13:20:33.235Z"}
```

- `JsonSerializer` writes the header. By default the value is the **full class name**; with a type mapping it's a short id (`orderCreated`). The same mapping is needed on the consumer.
- `JsonDeserializer` reads the header, looks up the class and builds the object. `@KafkaHandler` then picks the method by parameter type.
- No dedicated handler matches → the `@KafkaHandler(isDefault = true)` method runs (`OrderShipped` in the lab).
- Pro: the payload stays clean. Con: non-Spring producers must set the header.

### Option B: type inside the payload (payments)

```json
{"type":"FAILED","paymentId":"PAY-1","orderId":"ORD-42","errorCode":"CARD_EXPIRED"}
```

- `@JsonTypeInfo(use=NAME, property="type")` + `@JsonSubTypes` on the interface.
- Consumer: `new JsonDeserializer<>(PaymentEvent.class, mapper, false)`. The fixed target type with `false` means type headers are ignored.
- Pro: any language can produce it (the test sends raw JSON through a String producer). This is what most cross-team contracts use.

### Option C (not built): one topic per type
Simplest for consumers, but you **lose ordering across types** for the same entity.

## 3. Trusted packages (security)

When the type comes from the message, a malicious producer could pick a class to instantiate, which is a deserialization gadget attack. `JsonDeserializer` only builds classes from **trusted packages**. The lab trusts `com.example.kafkalab.serde.event` only. **Never set `"*"` for topics other teams or the outside world can write to.** Mapped short ids are safer still.

## 4. Poison pills and `ErrorHandlingDeserializer`

A **poison pill** is a record the consumer can never deserialize: corrupt bytes, wrong format, unknown type, missing type header.

**Without** `ErrorHandlingDeserializer`, the exception happens inside `poll()`, before your code runs. Historically the consumer could not move past the offset, so it retried the same record forever and the partition was stuck. Newer clients and Spring versions handle it better, but it remains the textbook failure.

**With** it:
```
poll() → ErrorHandlingDeserializer.deserialize()
           delegate (JsonDeserializer) throws
           → returns null, stores DeserializationException (with the raw bytes) in a header
container sees the header → does NOT call the listener → hands record + exception to the CommonErrorHandler
DefaultErrorHandler: DeserializationException is NOT retryable → recoverer right away → offset committed → next record
```

Lab recoverer: `SerdeLog::poisonPill` stores topic, partition, offset, raw value and error. **Phase 5** replaces it with a dead-letter topic.

The four poison pills in the test:

| Sent | Error |
|---|---|
| `this is { not json` with `__TypeId__=orderCreated` | Jackson parse error |
| Valid JSON, **no** `__TypeId__` header | `No type information in headers and no default type provided` |
| `__TypeId__=orderRefunded` (not mapped, not a class) | Class not found / not trusted |
| Payments `{"type":"REFUNDED"}` | Jackson: unknown subtype id |

## 5. Schema evolution with JSON

| Change | Old consumer / new producer (**forward**) | New consumer / old producer (**backward**) |
|---|---|---|
| Add optional field | OK if `FAIL_ON_UNKNOWN_PROPERTIES=false` (Boot and the lab default) | OK: field is `null` / default |
| Remove field | OK: field becomes `null`; is that acceptable? | OK: ignored |
| Rename field | **Breaks** (= remove + add) | **Breaks** |
| Change type (`"amount": "12.5"` → `12.5`) | Usually breaks | Usually breaks |
| New event type | Old consumer: unknown type → poison pill or default handler | n/a |

Rules: only **add optional** fields. Never rename or retype; add a new field and deprecate the old one. For new event types, deploy consumers first (or make sure they have a default handler). For a breaking change, use a new topic (`orders.v2`) and migrate.

Plain JSON has **no enforced schema**, and nothing stops a producer from breaking consumers. That's what a Schema Registry adds.

## 6. Avro, Protobuf and Schema Registry (concept; not built in the lab)

```
producer: KafkaAvroSerializer → registers/looks up the schema in Schema Registry → id 42
wire:     [magic byte 0][schema id 42 (4 bytes)][avro binary]      ← no field names, compact
consumer: KafkaAvroDeserializer → reads id 42 → fetches the schema (cached) → decodes
```

- The registry checks **compatibility** on registration: `BACKWARD` (default), `FORWARD`, `FULL`, `NONE`, plus `_TRANSITIVE` variants. An incompatible schema is **rejected at produce time**, not discovered in production.
- Avro: `.avsc` schema, generated classes, **defaults required** for safe evolution, compact binary.
- Protobuf: field **numbers** are the contract. Never reuse a number; renaming is safe.
- JSON Schema: keeps JSON on the wire but gets validation and compatibility checks.
- Spring: `KafkaAvroSerializer`/`KafkaAvroDeserializer` (Confluent) + `schema.registry.url`; `specific.avro.reader=true` for generated classes. For tests, `schema.registry.url=mock://name` needs no container.

| | JSON | Avro / Protobuf + registry |
|---|---|---|
| Size | Big (field names in every record) | Small (binary, schema by id) |
| Human readable | Yes (Kafka UI, kcat) | Needs the registry to decode |
| Contract enforced | No | Yes, compatibility checked on produce |
| Cross-language | Yes | Yes (code generation) |
| Setup | None | Registry service, build plugin |

## 7. Try it

```bash
S=localhost:8120/kafka/serde; J='Content-Type: application/json'

curl -s -XPOST "$S/orders/flow?orderId=ORD-1"    # all 4 on the same partition, offsets in order
curl -s -XPOST "$S/payments/flow"
curl -s $S/received | jq '.[] | {listener, handler, type, partition, offset}'
# Kafka UI → lab.serde.orders → message → Headers: __TypeId__=orderCreated; Value: plain JSON

# non-Spring producer for payments: just JSON with "type"
curl -s -XPOST $S/raw -H "$J" -d '{"target":"payments","key":"ORD-1","payload":"{\"type\":\"AUTHORIZED\",\"paymentId\":\"P1\",\"orderId\":\"ORD-1\",\"amount\":5,\"currency\":\"EUR\"}"}'

# schema evolution: extra field ignored, missing occurredAt → null
curl -s -XPOST $S/raw -H "$J" -d '{"target":"orders","key":"ORD-2","typeId":"orderCancelled","payload":"{\"orderId\":\"ORD-2\",\"reason\":\"late\",\"couponCode\":\"NEW\"}"}'

# poison pills — consumer logs them and keeps going
curl -s -XPOST $S/raw -H "$J" -d '{"target":"orders","typeId":"orderCreated","payload":"this is { not json"}'
curl -s -XPOST $S/raw -H "$J" -d '{"target":"orders","payload":"{\"orderId\":\"no-header\"}"}'
curl -s -XPOST $S/raw -H "$J" -d '{"target":"orders","typeId":"orderRefunded","payload":"{\"orderId\":\"x\"}"}'
curl -s -XPOST $S/raw -H "$J" -d '{"target":"payments","payload":"{\"type\":\"REFUNDED\"}"}'
curl -s $S/poison-pills | jq
curl -s -XPOST "$S/orders/flow"                  # still consumed normally
```

## 8. Gotchas found while building this

1. **Custom type mapper → type header ignored.** `new DefaultJackson2JavaTypeMapper()` defaults to `TypePrecedence.INFERRED`. In that mode `JsonDeserializer` never reads `__TypeId__`, so every record failed with "No type information in headers". Set `TYPE_ID` explicitly. The deserializer's own built-in mapper is already set to `TYPE_ID`; replacing the mapper loses that.
2. **Don't declare an `ObjectMapper` `@Bean` for Kafka.** Boot's own mapper is `@ConditionalOnMissingBean`, so yours would replace it for all of Spring MVC too. The lab builds one from `Jackson2ObjectMapperBuilder` instead.
3. **Serializer objects vs config properties.** Pass serializer instances and `setConfigureSerializers(false)` (and the same for deserializers), or configure only through properties. Mixing both can make Spring Kafka throw "configured with property setters, or via configuration properties; not both".
4. `JsonDeserializer(Class<? super T>, ...)` generics: a `<String, Object>` factory needs a cast for a typed deserializer.

## 9. Interview answers (short)

**What does Kafka know about the message format?** Nothing. It stores bytes. Serialization is a client concern, and the format is the contract between teams.

**How do you put several event types on one topic?** Either put a type id in a header (Spring's `__TypeId__` with a mapping) and route with `@KafkaHandler`, or put the type in the payload (`@JsonTypeInfo`, Avro union, Protobuf `oneof`). Do it when events of the same entity must stay ordered.

**What is a poison pill, and how do you handle it?** A record that always fails deserialization or processing. Wrap the deserializer in `ErrorHandlingDeserializer` so the failure reaches the error handler instead of blowing up inside `poll()`. Don't retry it; send it to a DLT and alert.

**Why trusted packages?** The type header chooses which class gets instantiated. Restrict it to stop deserialization attacks.

**JSON vs Avro?** JSON is readable and needs no infrastructure, but it's verbose and has no enforced contract. Avro/Protobuf with a registry is compact and compatibility-checked at produce time, at the cost of setup and tooling.

**Backward vs forward compatibility?** Backward: a **new consumer** can read **old** data (the Schema Registry default, so upgrade consumers first). Forward: an **old consumer** can read **new** data (upgrade producers first). Full means both.

**How do you evolve a JSON event safely?** Add optional fields only, ignore unknown properties on consumers, never rename or retype, and use a new topic for breaking changes.

**What is in Confluent's wire format?** Magic byte 0, a 4-byte schema id, then the payload. That's why a plain `StringDeserializer` shows garbage for Avro topics.

## Rapid fire

- Spring's type header name? **`__TypeId__`** (keys: `__Key_TypeId__`).
- `JsonDeserializer` property for trusted packages? **`spring.json.trusted.packages`**.
- Type mappings property? **`spring.json.type.mapping`** (`id:fqcn,id2:fqcn2`).
- Ignore type headers? **`spring.json.use.type.headers=false`** + **`spring.json.value.default.type`**.
- What does `ErrorHandlingDeserializer` return on failure? **`null`, with the exception in a header.**
- Does `DefaultErrorHandler` retry a `DeserializationException`? **No.** It's in the not-retryable list.
- Default Schema Registry compatibility? **BACKWARD.**
- Avro field without a default, added to the schema: compatible? **Not backward compatible.**
- Protobuf: safe to rename a field? **Yes**, the number is what matters. Reuse a number? **Never.**

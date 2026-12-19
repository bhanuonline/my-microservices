# Spring – Senior-Level Interview Question Bank

Senior interviews go beyond "what is X". Expect **how it works internally**, **trade-offs**,
**production failures you have debugged**, and **design scenarios**.

Legend: ⭐ = very frequently asked · 📄 = already answered in these notes (link)

```
                              ┌────────────────────────┐
                              │   Spring (senior map)  │
                              └───────────┬────────────┘
   ┌──────────────┬──────────────┬────────┴─────┬───────────────┬──────────────────┐
 Foundations    Web layer     Data layer     Integration     Distributed        Production
 1 Core/IoC     4 MVC/REST    6 JPA          10 Kafka        11 Spring Cloud    12 Observability
 2 AOP/Proxy    5 WebFlux     7 Transactions 15 Async/Sched   9 Security (OAuth) 13 Testing
 3 Boot                       8 Caching                                         14 Performance
                                                                                16 Boot 3 / modern
                                                                                17 Scenarios / design
```

## Table of contents
1. [Spring Core – IoC, DI, Bean lifecycle](#1-spring-core--ioc-di-bean-lifecycle)
2. [AOP & Proxies](#2-aop--proxies)
3. [Spring Boot internals](#3-spring-boot-internals)
4. [Spring MVC / REST](#4-spring-mvc--rest)
5. [Spring WebFlux / Reactive](#5-spring-webflux--reactive)
6. [Spring Data JPA / Hibernate](#6-spring-data-jpa--hibernate)
7. [Transactions](#7-transactions)
8. [Caching (Spring Cache / Redis)](#8-caching-spring-cache--redis)
9. [Spring Security, OAuth2, JWT](#9-spring-security-oauth2-jwt)
10. [Messaging – Kafka / Spring Cloud Stream](#10-messaging--kafka--spring-cloud-stream)
11. [Spring Cloud & Microservices patterns](#11-spring-cloud--microservices-patterns)
12. [Observability – Actuator, Micrometer, Tracing](#12-observability--actuator-micrometer-tracing)
13. [Testing](#13-testing)
14. [Performance & Production tuning](#14-performance--production-tuning)
15. [Async, Scheduling & Concurrency](#15-async-scheduling--concurrency)
16. [Spring Boot 3 / Spring 6 – modern features](#16-spring-boot-3--spring-6--modern-features)
17. [Scenario & design questions](#17-scenario--design-questions)

---

## 1. Spring Core – IoC, DI, Bean lifecycle
📄 [dependency-injection.md](core/dependency-injection.md) · [bean-scopes.md](core/bean-scopes.md) · [spring-core-interview.md](core/spring-core-interview.md)

1. ⭐ Explain the complete bean lifecycle – from `BeanDefinition` to destruction. Where do `Aware` interfaces, `BeanPostProcessor`, `@PostConstruct`, `InitializingBean`, and `init-method` run, in what order?
2. ⭐ `BeanFactoryPostProcessor` vs `BeanPostProcessor` – what does each modify, and give a real use case for each (e.g. `PropertySourcesPlaceholderConfigurer`, AOP proxy creation).
3. `BeanFactory` vs `ApplicationContext` – what extra does the context give you?
4. ⭐ Why is constructor injection preferred? How does it relate to immutability, testing and circular dependencies?
5. ⭐ How does Spring resolve circular dependencies (three-level cache)? Why does it fail with constructor injection, and why did Boot 2.6 forbid them by default?
6. Singleton bean with mutable state – is it thread-safe? How do you design stateless services?
7. ⭐ Injecting a prototype into a singleton – what goes wrong and how do you fix it (`@Lookup`, `ObjectProvider`, scoped proxy)?
8. `@Configuration` vs `@Component` with `@Bean` methods – what is "lite mode" and why does `proxyBeanMethods = false` exist?
9. How do `@Primary`, `@Qualifier`, `@Order` and `List<Interface>` injection work together? How would you implement a strategy pattern with Spring?
10. `FactoryBean` vs `@Bean` factory method – when would you write a `FactoryBean`?
11. How does `Environment` / `PropertySource` ordering work? Which wins: env var, command-line arg, `application-prod.yml`, config server?
12. Application events – `ApplicationEventPublisher`, synchronous vs `@Async` listeners, ordering, generic events.
13. What is `SmartLifecycle` and when would you use it (e.g. start Kafka consumers only after warm-up)?
14. How do `@Conditional` and custom `Condition` classes work? Write one.

## 2. AOP & Proxies
📄 [proxy.md](core/proxy.md) · [dependency-injection.md – AOP proxy section](core/dependency-injection.md)

1. ⭐ JDK dynamic proxy vs CGLIB – when does Spring pick each? Why does Boot default to CGLIB?
2. ⭐ Why do `@Transactional`, `@Async`, `@Cacheable`, `@Retryable` not work on self-invocation? Give three fixes and their trade-offs.
3. Spring AOP vs AspectJ (compile/load-time weaving) – limitations of proxy-based AOP.
4. Explain join point, pointcut, advice, aspect, weaving – write a pointcut for "all public methods in `@Service` classes".
5. Order of multiple aspects on one method (`@Order`) – e.g. which runs first: `@Transactional` or `@Retryable`, and why does it matter?
6. Real use cases you implemented: logging/MDC, timing metrics, auditing, idempotency check, multi-tenancy.
7. What happens to `final` classes/methods with CGLIB proxies?
8. How would you check at runtime whether a bean is proxied (`AopUtils.isAopProxy`)?

## 3. Spring Boot internals
📄 [spring-boot.md](boot/spring-boot.md) (auto-config + bean failure troubleshooting)

1. ⭐ How does auto-configuration work end-to-end? (`AutoConfiguration.imports`, `DeferredImportSelector`, conditions, ordering)
2. ⭐ How do you troubleshoot "bean could not be found" / bean creation failures in production startup?
3. ⭐ How would you build a custom starter for your organization (shared logging, security, error handling)? How do you test it (`ApplicationContextRunner`)?
4. Explain `SpringApplication.run()` step by step – environment preparation, context creation, refresh, runners.
5. `CommandLineRunner` vs `ApplicationRunner` vs `ApplicationReadyEvent` – which for warm-up tasks?
6. Externalized configuration precedence; `@ConfigurationProperties` vs `@Value`; validation with `@Validated`; relaxed binding.
7. How does the fat JAR work (nested JARs, `JarLauncher`)? Layered JARs for Docker images?
8. ⭐ Graceful shutdown – `server.shutdown=graceful`, Kubernetes `preStop`, in-flight requests, Kafka consumers.
9. Profiles in microservices – profile groups, `spring.config.activate.on-profile`, why not one profile per environment in code.
10. How do you reduce Spring Boot startup time and memory? (lazy init, AOT, CDS, GraalVM native, excluding auto-configs)
11. Embedded server: how does Boot choose Tomcat/Jetty/Undertow/Netty? How do you tune Tomcat threads & connections?

## 4. Spring MVC / REST
📄 [spring-mvc-rest.md](mvc/spring-mvc-rest.md) (15 Q&As with diagrams)

1. ⭐ Walk through a request in `DispatcherServlet`: filters → `HandlerMapping` → interceptors → `HandlerAdapter` → argument resolvers → message converters → exception resolvers.
2. ⭐ Filter vs `HandlerInterceptor` vs AOP – where would you put auth, logging, correlation-id, rate limiting?
3. ⭐ Global exception handling – `@RestControllerAdvice`, `ProblemDetail` (RFC 7807/9457), consistent error contracts across services.
4. Validation – `@Valid` vs `@Validated`, groups, custom constraint, validating path/query params, nested objects.
5. ⭐ How do you design idempotent POST/PUT APIs (Idempotency-Key header + store)?
6. API versioning strategies (URI, header, media type) – trade-offs.
7. Pagination for large datasets – offset vs keyset/cursor pagination.
8. Thread-per-request model: what happens when 500 requests hit a service with 200 Tomcat threads?
9. `DeferredResult` / `Callable` / `SseEmitter` / `StreamingResponseBody` – when to use?
10. `RestTemplate` vs `WebClient` vs `RestClient` vs HTTP interface (`@HttpExchange`) vs Feign – which today and why?
11. Content negotiation, custom `HttpMessageConverter`, Jackson customization (`Jackson2ObjectMapperBuilderCustomizer`).
12. CORS – where configured, preflight, interaction with Spring Security.

## 5. Spring WebFlux / Reactive
📄 [spring-features.md §21](spring-features.md#21-spring-webflux-reactive)

1. ⭐ When would you choose WebFlux over MVC? When is it a bad idea? (and how do virtual threads change this decision?)
2. Event-loop model – what happens if you call a blocking JDBC call inside a reactive pipeline? How do you detect it (BlockHound)?
3. `Mono` vs `Flux`, cold vs hot publishers, `flatMap` vs `concatMap` vs `switchMap`.
4. ⭐ Backpressure – what is it, how is it handled end-to-end?
5. Error handling: `onErrorResume`, `onErrorReturn`, `retryWhen` with backoff.
6. Context propagation (Reactor `Context`) – how do MDC / tracing / security context flow?
7. R2DBC vs JDBC; transactions in reactive (`ReactiveTransactionManager`).
8. How do you test reactive code (`StepVerifier`, `WebTestClient`)?

## 6. Spring Data JPA / Hibernate
📄 [spring-data-jpa.md](jpa/spring-data-jpa.md) (16 Q&As with diagrams) · [spring-features.md §2](spring-features.md#2-spring-data-jpa)

1. ⭐ N+1 problem – how do you detect it and fix it (`JOIN FETCH`, `@EntityGraph`, batch size, DTO projections)?
2. ⭐ Persistence context & first-level cache – entity states (transient/managed/detached/removed), dirty checking, when is SQL flushed?
3. `save()` vs `saveAndFlush()` vs `persist` vs `merge` – why does `save()` on an entity with assigned ID do a SELECT first?
4. LAZY vs EAGER – why EAGER on `@ManyToOne` is dangerous; `LazyInitializationException`; `open-in-view`.
5. ⭐ Batch inserts for 1M rows – `hibernate.jdbc.batch_size`, ID generation (`IDENTITY` disables batching), `StatelessSession`, plain JDBC.
6. Projections – interface vs class (DTO) vs `Tuple`; why DTOs for read APIs.
7. `@Version` optimistic locking vs pessimistic locks; handling `OptimisticLockException` with retry.
8. Second-level cache & query cache – when worth it, invalidation risks in a cluster.
9. Specifications / Criteria / Querydsl for dynamic search filters.
10. `equals/hashCode` on entities – what's the correct implementation and why?
11. Connection pool (HikariCP) sizing – formula, symptoms of a too small/too large pool.
12. Schema migrations – Flyway/Liquibase, zero-downtime migrations (expand/contract).
13. Bidirectional relationships, `orphanRemoval`, `cascade` pitfalls (`CascadeType.ALL` on `@ManyToOne`).

## 7. Transactions
📄 [spring-transaction.md](transaction/spring-transaction.md) (20 Q&As with diagrams)

1. ⭐ How does `@Transactional` work internally (proxy + `TransactionInterceptor` + ThreadLocal)?
2. ⭐ Propagation – REQUIRED vs REQUIRES_NEW vs NESTED with a real example.
3. ⭐ Rollback rules – checked vs unchecked exceptions; `UnexpectedRollbackException` (rollback-only).
4. Isolation levels and anomalies; DB defaults (Postgres vs MySQL).
5. ⭐ Why not call HTTP/Kafka inside a transaction? Dual-write problem and Outbox.
6. `@TransactionalEventListener` phases; `@Async` and transactions.
7. ⭐ Distributed transactions: 2PC vs Saga (choreography vs orchestration) vs Outbox.
8. Multiple data sources and transaction managers.

## 8. Caching (Spring Cache / Redis)
📄 [spring-features.md §3, §13](spring-features.md#13-spring-cache)

1. ⭐ How does `@Cacheable` work? Key generation, `condition`/`unless`, `sync = true`.
2. ⭐ Cache invalidation strategies – TTL, `@CacheEvict`, write-through vs write-behind vs cache-aside.
3. Cache stampede / thundering herd, cache penetration (null caching / bloom filter), cache avalanche (jittered TTL).
4. Local (Caffeine) vs distributed (Redis) vs two-level cache – consistency in multi-pod deployments.
5. Serialization choices for Redis (JDK vs JSON vs Kryo) and versioning cached objects.
6. Distributed locks with Redis (Redisson) – pitfalls; why not for correctness-critical locking.
7. How do you monitor cache hit ratio?

## 9. Spring Security, OAuth2, JWT
📄 [spring-security.md](security/spring-security.md) · [spring-sec-topic.md](security/spring-sec-topic.md) · [spring-features.md §4](spring-features.md#4-spring-security--oauth2)

1. ⭐ Explain the filter chain: `DelegatingFilterProxy` → `FilterChainProxy` → `SecurityFilterChain`s. How do you add a custom filter and where?
2. ⭐ Authentication flow – `AuthenticationManager`, `ProviderManager`, `AuthenticationProvider`, `UserDetailsService`.
3. ⭐ JWT in microservices – where is it validated (gateway vs each service), signing (RS256 + JWKS), key rotation, revocation problem.
4. OAuth2 flows – Authorization Code + PKCE, Client Credentials (service-to-service), why Implicit/Password are deprecated.
5. Resource server vs OAuth2 client vs Authorization Server – roles in your architecture.
6. Session vs stateless; when is CSRF needed; SameSite cookies.
7. Method security – `@PreAuthorize`, custom `PermissionEvaluator`, ABAC / ownership checks ("user can only see own orders").
8. Propagating the user identity across services (token relay, `SecurityContext` in `@Async`).
9. Multi-tenancy security – tenant resolution and data isolation.
10. Securing actuator endpoints, secrets management (Vault), password hashing (bcrypt/argon2).
11. How do you test secured endpoints (`@WithMockUser`, `jwt()` post-processor)?

## 10. Messaging – Kafka / Spring Cloud Stream
📄 [spring-kafka.md](kafka/spring-kafka.md) (14 Q&As with diagrams) · [spring-features.md §11](spring-features.md#11-spring-cloud-stream--kafka) · [outbox-pattern.md](../microservices/concepts/outbox-pattern.md)

1. ⭐ At-most-once vs at-least-once vs exactly-once – how do you achieve each with Spring Kafka?
2. ⭐ Idempotent consumers – how do you deal with duplicate messages?
3. ⭐ Retry & dead-letter topics – `DefaultErrorHandler`, `@RetryableTopic`, non-blocking retries, poison pills.
4. Ordering guarantees – partition keys; what breaks ordering (retries, concurrency > partitions)?
5. Consumer group rebalancing – impact, cooperative sticky assignor, `max.poll.interval.ms` issues.
6. Offset commit modes (`AckMode`) – what happens if the app crashes mid-batch?
7. Kafka transactions + DB transactions – why they're not atomic together; Outbox / CDC (Debezium).
8. Schema evolution – Avro/Protobuf + Schema Registry, backward/forward compatibility.
9. Consumer lag monitoring and scaling consumers.

## 11. Spring Cloud & Microservices patterns
📄 [spring-cloud-resilience.md](cloud/spring-cloud-resilience.md) (18 Q&As with diagrams) · [spring-features.md §5–§10](spring-features.md#5-spring-cloud--eureka-service-discovery) · [saga-orchestration.md](../microservices/concepts/saga-orchestration.md)

1. ⭐ Service discovery – Eureka vs Kubernetes DNS/Service; do you still need Eureka on K8s?
2. ⭐ API Gateway responsibilities – routing, auth, rate limiting, request aggregation; why not put business logic there?
3. Config Server – refresh (`@RefreshScope`, Spring Cloud Bus) vs K8s ConfigMaps; secrets handling.
4. ⭐ Resilience4j – circuit breaker states, retry with backoff + jitter, bulkhead, time limiter; correct ordering of these decorators.
5. Retry storms & cascading failures – how timeouts + circuit breakers + bulkheads prevent them.
6. Client-side load balancing (Spring Cloud LoadBalancer) vs server-side.
7. Feign – error decoder, timeouts, retries, passing headers (correlation id, auth).
8. ⭐ Saga pattern – orchestration vs choreography, compensation, handling a failing compensation.
9. API composition vs CQRS for cross-service queries.
10. Service-to-service security (mTLS, client credentials).
11. Versioning contracts between services; consumer-driven contracts (Spring Cloud Contract / Pact).

## 12. Observability – Actuator, Micrometer, Tracing
📄 [spring-features.md §15](spring-features.md#15-spring-actuator)

1. ⭐ How do you trace a single request across 5 services? (Micrometer Tracing, W3C `traceparent`, OpenTelemetry, MDC log correlation)
2. Liveness vs readiness probes – what should each check? Why must liveness NOT check the DB?
3. Custom metrics – Counter, Timer, Gauge, DistributionSummary; tag cardinality pitfalls.
4. Golden signals / RED metrics – what alerts would you set for a payment service?
5. Structured (JSON) logging, log levels at runtime (`/actuator/loggers`).
6. Which actuator endpoints are safe to expose in production?

## 13. Testing
1. ⭐ Test pyramid for a Spring microservice – unit vs slice (`@WebMvcTest`, `@DataJpaTest`) vs `@SpringBootTest`.
2. ⭐ Testcontainers – why over H2? `@ServiceConnection`, reusing containers to speed up builds.
3. `@MockBean` / `@MockitoBean` – why too many of them slow down your test suite (context caching).
4. Testing Kafka consumers/producers (embedded Kafka vs Testcontainers, awaiting async results).
5. Contract testing between services.
6. Testing security, testing transactions (rollback by default, `RANDOM_PORT` caveat).
7. How do you test a custom auto-configuration / starter?

## 14. Performance & Production tuning
1. ⭐ A service's p99 latency jumped from 200ms to 3s after a release – how do you investigate?
2. ⭐ `HikariPool – Connection is not available, request timed out` – root causes and fixes.
3. OutOfMemoryError in production – heap dump analysis, common Spring culprits (unbounded caches, large `findAll()`, Hibernate persistence context growth).
4. Thread pool sizing – Tomcat, `@Async` executor, Kafka concurrency, Hikari – how they interact.
5. ⭐ Virtual threads (`spring.threads.virtual.enabled=true`) – benefits, pinning issues (`synchronized`), effect on connection pools.
6. JVM in containers – memory limits, `MaxRAMPercentage`, GC choice (G1 vs ZGC).
7. Reducing startup time/memory: CDS, AOT, GraalVM native image – trade-offs.
8. HTTP client tuning – connection pools, timeouts (connect/read/response), keep-alive.

## 15. Async, Scheduling & Concurrency
📄 [spring-async-scheduling.md](async/spring-async-scheduling.md) (14 Q&As + findings in this project)

1. ⭐ How does `@Async` work? Default executor problems, configuring `ThreadPoolTaskExecutor`, exception handling (`AsyncUncaughtExceptionHandler`).
2. Propagating MDC / SecurityContext / tracing to async threads (`TaskDecorator`).
3. ⭐ `@Scheduled` in a multi-pod deployment – the job runs on every pod; fix with ShedLock / leader election / K8s CronJob.
4. `fixedRate` vs `fixedDelay` vs `cron`; what happens if a run overruns?
5. `CompletableFuture` with Spring – combining parallel calls to multiple services.
6. Race conditions in singleton services – examples and fixes.

## 16. Spring Boot 3 / Spring 6 – modern features
1. ⭐ Migrating Boot 2 → 3: `javax` → `jakarta`, Java 17 baseline, Spring Security 6 config changes, Sleuth → Micrometer Tracing.
2. `ProblemDetail` error responses.
3. `RestClient` and declarative HTTP interfaces (`@HttpExchange`) – replacing Feign/RestTemplate?
4. Observation API (`ObservationRegistry`) – one instrumentation for metrics + traces.
5. AOT processing & GraalVM native images – limitations (reflection, proxies, dynamic config).
6. Virtual threads support (Boot 3.2+), CRaC checkpoint/restore.
7. Docker Compose support & Testcontainers at dev time.
8. Spring Modulith – modular monolith, module boundaries, event publication registry.

## 17. Scenario & design questions
These are open-ended – answer with **requirements → design → trade-offs → failure handling → monitoring**.

1. ⭐ Design an order-placement flow across Order, Payment, Inventory services. How do you keep data consistent? What happens when Payment times out but actually succeeded?
2. ⭐ Design an idempotent payment API – client retries the same request 3 times.
3. ⭐ A downstream service is slow and your service is going down with it. What do you do (now, and long-term)?
4. You must publish an event whenever an order is saved – guarantee no lost and no phantom events.
5. Design rate limiting for a public API (gateway + Redis, token bucket, per-user vs per-IP).
6. A nightly batch job processes 10M records – Spring Batch vs custom; chunking, restartability, parallelism.
7. Multi-tenant SaaS on Spring – DB per tenant vs schema vs discriminator column; routing `DataSource`.
8. Zero-downtime deployment with a DB schema change.
9. Migrating a monolith to microservices – strangler fig, where to split, shared DB problem.
10. Your service has 40 `@Service` classes and startup takes 90s on K8s – probes keep killing it. Fix it.
11. How do you enforce consistent logging, error format and security across 30 microservices? (internal starter / platform BOM)
12. Read-heavy product catalog with 50k RPS – caching layers, CQRS, read replicas.

---

### How to answer at senior level
```
 1. Direct answer (1–2 lines)
 2. How it works internally (diagram in your head: proxy, filter chain, thread model…)
 3. Real example from your project  ("In our order-service we …")
 4. Trade-offs / when NOT to use it
 5. Failure modes & how you'd detect them in production (metrics, logs, alerts)
```

### Coverage status in these notes
| Section | Notes |
|---|---|
| Core, Scopes, DI, Proxy | ✅ `core/` |
| Boot auto-config & troubleshooting | ✅ `boot/spring-boot.md` |
| Transactions | ✅ `transaction/spring-transaction.md` |
| Spring Data JPA / Hibernate | ✅ `jpa/spring-data-jpa.md` |
| Kafka / Spring Cloud Stream | ✅ `kafka/spring-kafka.md` |
| MVC / REST | ✅ `mvc/spring-mvc-rest.md` |
| Spring Cloud & Resilience | ✅ `cloud/spring-cloud-resilience.md` |
| Async, Scheduling & Concurrency | ✅ `async/spring-async-scheduling.md` |
| Security | ✅ `security/` |
| Features overview (Data, Redis, Cloud, Kafka, AOP, Cache, Actuator, WebFlux) | 🟡 `spring-features.md` – overview level |
| Observability, Testing, Performance, Boot 3, Scenarios | ⬜ to write |

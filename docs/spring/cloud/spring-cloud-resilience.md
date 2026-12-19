# Spring Cloud & Resilience – Senior Interview Q&A (with examples & diagrams)

Related: [Question bank](../spring-senior-interview-questions.md) · [MVC/REST (HTTP clients, timeouts)](../mvc/spring-mvc-rest.md) · [Kafka](../kafka/spring-kafka.md) · [Saga orchestration](../../microservices/concepts/saga-orchestration.md) · [Spring features overview §5–§10](../spring-features.md#5-spring-cloud--eureka-service-discovery)

Examples follow **this project**: `infra/api-gateway`, `infra/eureka-server`, `infra/config-server`
(`config-repo/*.yml`), and `order-service` calling `product-service` / `payment-service` via Feign
with Resilience4j (`order-service/.../ProductService.java`).

---

## Q0. The big picture

```
                         ┌──────────────── config-server ◄── config-repo (git)
                         │ (config at startup / refresh via Bus)
   Client                ▼
     │        ┌────────────────────┐        ┌──────────────┐
     └──────► │    api-gateway     │──lb──► │ order-service│──Feign + LoadBalancer──► product-service ×2
              │ auth, rate limit,  │        │ Resilience4j │──Feign──────────────────► payment-service ×2
              │ CORS, routing, CB  │        └──────┬───────┘
              └─────────┬──────────┘               │ Kafka (outbox → events, saga)
                        │                          ▼
                  eureka-server  ◄── every service registers + heartbeats; clients cache the registry
```

Senior framing: Spring Cloud solves **finding** services (discovery, LB), **entering** the system
(gateway), **configuring** them (config server) and **surviving failures** (Resilience4j).
In Kubernetes / service-mesh setups, some of these move to the platform (Q17).

---

## Q1. ⭐ How does service discovery work with Eureka? Do you still need it on Kubernetes?

```
 payment-service-1 ──register──► Eureka ◄──register── payment-service-2
        │  heartbeat every 30s        │
        │  (lease expires after 90s)  │
                                      │ fetch registry every 30s (delta)
                                      ▼
 order-service  (local cache: payment-service → [10.0.1.5:8081, 10.0.1.6:8081])
        └─ LoadBalancer picks one → HTTP call directly (Eureka is NOT in the request path)
```

Consequences interviewers like:
- **Stale registry:** a crashed instance can stay in clients' caches for up to ~90s + 30s refresh → need **retries on another instance** and circuit breakers.
- **Self-preservation mode:** if many heartbeats are lost at once (network partition), Eureka stops evicting instances, assuming the problem is the network, not the services.
- Eureka is AP (available, eventually consistent) – fine for discovery.
- Graceful shutdown should **deregister first**, then stop taking traffic.

| | Eureka | Kubernetes Service (DNS + kube-proxy) |
|---|---|---|
| Registry | Eureka server | K8s API / endpoints |
| Health | heartbeats | readiness probes |
| Load balancing | client-side (Spring Cloud LoadBalancer) | kube-proxy / mesh |
| Call style | `lb://payment-service` | `http://payment-service:8080` |

On Kubernetes, the platform already gives discovery + LB → most teams **drop Eureka** (or use
Spring Cloud Kubernetes discovery when they need instance metadata in the app).

---

## Q2. Client-side vs server-side load balancing

```
 Client-side (Spring Cloud LoadBalancer)          Server-side (K8s Service / Ingress / mesh)
 order-service ─ picks instance ─► P1 / P2        order-service ─► VIP/proxy ─► P1 / P2
```
- Spring Cloud LoadBalancer: round-robin (default) or random, caches instance list, optional
  health-check / zone-preference / same-instance (sticky) configurations.
- Pair with **retry on a different instance** for idempotent calls:
  `spring.cloud.loadbalancer.retry.enabled=true` (+ `max-retries-on-next-service-instance`).
- Server-side LB keeps clients simple and language-agnostic; client-side avoids an extra hop and
  lets the app make smarter choices.

---

## Q3. ⭐ What should an API Gateway do – and not do?

```
 Request ─► Route predicates (Path=/api/v1/orders/**, Header, Method, Weight for canary)
         ─► Pre filters:  auth (JWT validation) → rate limit → CORS → add correlation id → strip prefix
         ─► Proxy to lb://order-service (Netty, non-blocking)
         ─► Post filters: add response headers, logging, metrics
         ─► Response
```

| ✔ Gateway responsibilities | ✘ Not in the gateway |
|---|---|
| Routing, versioned/canary routing | Business rules / domain logic |
| Authentication (token validation), coarse authorization | Fine-grained authorization ("can user see order 42") |
| Rate limiting, request size limits | Orchestrating multi-step workflows |
| CORS, TLS termination | DB access |
| Circuit breaking / timeouts per route | Heavy payload transformation |
| Request/response logging, tracing, metrics | |

Custom global filter (Spring Cloud Gateway is **reactive** – never block inside a filter):
```java
@Component
class CorrelationIdGlobalFilter implements GlobalFilter, Ordered {
    public Mono<Void> filter(ServerWebExchange ex, GatewayFilterChain chain) {
        String id = Optional.ofNullable(ex.getRequest().getHeaders().getFirst("X-Correlation-Id"))
                            .orElse(UUID.randomUUID().toString());
        ServerHttpRequest req = ex.getRequest().mutate().header("X-Correlation-Id", id).build();
        return chain.filter(ex.mutate().request(req).build());
    }
    public int getOrder() { return -1; }
}
```
Related patterns: **BFF** (one gateway per client type – web vs mobile), and avoiding a single
"god gateway" owned by one team.

---

## Q4. How do you implement rate limiting at the gateway?

Token bucket per key, state in **Redis** (shared by all gateway pods):
```yaml
spring:
  cloud:
    gateway:
      routes:
        - id: order-service
          uri: lb://order-service
          predicates: [ Path=/api/v1/orders/** ]
          filters:
            - name: RequestRateLimiter
              args:
                redis-rate-limiter.replenishRate: 10     # tokens/second
                redis-rate-limiter.burstCapacity: 20     # bucket size (allowed burst)
                key-resolver: "#{@userKeyResolver}"
```
```java
@Bean
KeyResolver userKeyResolver() {      // per user, fall back to IP
    return ex -> ex.getPrincipal().map(Principal::getName)
                   .switchIfEmpty(Mono.justOrEmpty(ex.getRequest().getRemoteAddress()).map(a -> a.getAddress().getHostAddress()));
}
```
```
 bucket(20) ── each request takes 1 token ── refilled 10/s
 empty bucket → 429 Too Many Requests (+ X-RateLimit-Remaining headers)
```
Discussion points: per user vs per IP vs per API key, different limits per plan, what happens if
Redis is down (fail open vs fail closed), and rate limiting **inside** services for protection
against internal callers (Resilience4j `@RateLimiter`).

---

## Q5. Config Server – how does config get in, and how do you refresh it?

```
 order-service start
   spring.config.import=optional:configserver:http://config-server:8888
        │  GET /order-service/{profile}
        ▼
 config-server ── reads ── config-repo/order-service.yml + application.yml (git)
        │
        ▼
 PropertySources merged BEFORE beans are created
```

Refresh without restart:
```
 git push config change
   → POST /actuator/busrefresh  (Spring Cloud Bus over Kafka/RabbitMQ) → all instances
   → each instance: rebind @ConfigurationProperties + recreate @RefreshScope beans
```

| Refreshes ✔ | Does NOT refresh ✘ |
|---|---|
| `@ConfigurationProperties` beans (rebound) | `@Value` in normal singletons |
| `@RefreshScope` beans (recreated lazily) | things read once at startup: `DataSource` URL, pool sizes, server port, Kafka consumer config |
| `logging.level.*` | |

Senior points:
- Config server is a **startup dependency** → `fail-fast=true` + retry, run it HA, or cache config.
- Secrets: never plain text in git → `{cipher}` encryption, **Vault**, or K8s Secrets / external secrets operator.
- On Kubernetes, ConfigMaps + Secrets (optionally Spring Cloud Kubernetes reload) often replace config server.
- Feature flags that change often belong in a feature-flag system, not a config refresh.

---

## Q6. ⭐ Explain the circuit breaker – states, configuration, what counts as a failure

```
            failure rate ≥ 50% (of last 10 calls, min 5 calls)
 ┌────────┐ ────────────────────────────────────────────► ┌────────┐
 │ CLOSED │                                               │  OPEN  │  calls rejected instantly
 │ normal │ ◄──── 3 trial calls succeed ─┐               │        │  (CallNotPermittedException → fallback)
 └────────┘                              │               └───┬────┘
                                    ┌────┴──────┐            │ after 10s
                                    │ HALF-OPEN │ ◄──────────┘
                                    │ 3 trials  │ ── trial fails ──► OPEN again
                                    └───────────┘
```

This project's config (`config-repo/order-service.yml`):
```yaml
resilience4j.circuitbreaker.instances.productClient:
  sliding-window-type: COUNT_BASED        # or TIME_BASED (last N seconds) – better for variable traffic
  sliding-window-size: 10
  minimum-number-of-calls: 5              # don't judge on 1–2 calls
  failure-rate-threshold: 50
  wait-duration-in-open-state: 10s
  permitted-number-of-calls-in-half-open-state: 3
  automatic-transition-from-open-to-half-open-enabled: true
```
Also worth adding:
```yaml
  slow-call-duration-threshold: 2s        # slow calls count too – slowness kills you before errors do
  slow-call-rate-threshold: 50
  ignore-exceptions:                      # 4xx / business errors are NOT a sign the service is down
    - com.example.orderservice.client.ProductNotFoundException
```

Why a circuit breaker:
1. **Protect yourself** – fail fast instead of tying up threads waiting for a dead service.
2. **Protect the dependency** – give it room to recover instead of hammering it.

Fallback strategies: cached/last-known value, default ("UNAVAILABLE"), degrade feature (hide
recommendations), queue for later, or fail fast with a clear 503. A fallback must not call another
fragile dependency.

---

## Q7. ⭐ Retries – when are they safe, and how do they cause retry storms?

Rules:
1. Retry only **transient** errors (IO, timeouts, 503) – never 400/404/409.
2. Retry only **idempotent** operations (GET, PUT, or POST with an Idempotency-Key).
3. **Exponential backoff + jitter** so clients don't retry in sync.
4. Retry at **one layer**, not every layer.

This project already gets 1 and 3 right:
```yaml
resilience4j.retry.instances.productClient:
  max-attempts: 3
  wait-duration: 200ms
  enable-exponential-backoff: true
  exponential-backoff-multiplier: 2
  retry-exceptions: [ java.io.IOException, java.util.concurrent.TimeoutException, feign.RetryableException ]
  # consider: enable-randomized-wait / jitter, and ignore-exceptions: CallNotPermittedException
```

### Retry amplification
```
 gateway (3 attempts) ─► order-service (3 attempts) ─► product-service (3 attempts) ─► DB
 1 user request  →  3 × 3 × 3 = 27 calls hit the struggling DB
```
Fixes: retry only at the edge closest to the failure (or only at the caller), retry budgets
(cap retries to ~10% of traffic), circuit breakers that stop retries when the dependency is down,
and respecting `Retry-After`.

---

## Q8. Bulkhead – what is it and how do you size it?

```
 Without bulkhead: 200 Tomcat threads ── all stuck on slow product-service ── /payments also dead
 With bulkhead:    max 10 concurrent calls to product-service ── 190 threads free for everything else
```
```yaml
resilience4j.bulkhead.instances.productClient:
  max-concurrent-calls: 10      # semaphore bulkhead
  max-wait-duration: 100ms      # fail fast when full (BulkheadFullException)
```
| Type | How | Use |
|---|---|---|
| Semaphore (`@Bulkhead`) | limits concurrent calls on caller thread | most MVC apps, virtual threads |
| Thread pool (`@Bulkhead(type = THREADPOOL)`) | separate pool + queue, returns `CompletableFuture` | isolation of blocking calls, works with TimeLimiter |

Sizing via Little's law: `concurrency ≈ peak RPS × p99 latency` → 50 RPS × 0.2s = 10.

---

## Q9. ⭐ Timeouts – which ones, and how do they fit together?

Without timeouts, nothing else works: circuit breakers don't see failures, threads are held forever.

```
 Client deadline 5s
   └─ gateway route timeout 4s
        └─ order-service total budget 3s
             ├─ product call: connect 1s, read 2s
             └─ payment call: connect 1s, read 2s
 Rule: inner timeouts < outer timeouts (otherwise the caller gives up while work continues)
```
```yaml
spring.cloud.openfeign.client.config:
  default:        { connectTimeout: 1000, readTimeout: 2000 }
  product-service: { readTimeout: 1500 }
spring.cloud.gateway.httpclient:
  connect-timeout: 1000
  response-timeout: 4s
```
Resilience4j `TimeLimiter` only works for async types (`CompletableFuture`, reactive) – for blocking
Feign/RestClient calls, set the **HTTP client timeouts**. For multi-hop calls, propagate a
deadline header so downstream services don't keep working on requests the caller already abandoned.

---

## Q10. ⭐ In which order do Retry, CircuitBreaker, Bulkhead, etc. apply? (with a real bug from this project)

Resilience4j Spring Boot aspect order is fixed by **aspect order, not annotation order on the method**:
```
 Retry ( CircuitBreaker ( RateLimiter ( TimeLimiter ( Bulkhead ( actual call ) ) ) ) )
  outermost                                                     innermost
```
Why this order: each retry attempt goes through the circuit breaker (so failures are counted and an
open circuit stops further retries), and the bulkhead limits only the real concurrent calls.
(Customizable via `resilience4j.retry.retryAspectOrder`, `circuitBreakerAspectOrder`, ... .)

### The fallback trap – `order-service/ProductService.java`
```java
@Retry(name = "productClient", fallbackMethod = "checkFallback")
@CircuitBreaker(name = "productClient", fallbackMethod = "checkFallback")
@Bulkhead(name = "productClient", fallbackMethod = "checkFallback")
public String checkAvailability(Long productId) { ... }

public String checkFallback(Long productId, Throwable t) { return "UNAVAILABLE"; }
```
Each annotation's fallback wraps **its own layer**, and `Throwable` matches every exception:
```
 Retry ─► CircuitBreaker ─► Bulkhead ─► productClient ✘ IOException
                               │
                               └─ Bulkhead's fallback catches it → returns "UNAVAILABLE" (a normal value)
                 CircuitBreaker sees SUCCESS → never opens  ✘
 Retry sees SUCCESS → never retries                          ✘
```
So the code comment "fallback fires after all resilience layers give up" is not what happens.
Fix: put `fallbackMethod` **only on the outermost** annotation:
```java
@Retry(name = "productClient", fallbackMethod = "checkFallback")   // fallback here only
@CircuitBreaker(name = "productClient")
@Bulkhead(name = "productClient")
public String checkAvailability(Long productId) { ... }
```
and verify with `/actuator/circuitbreakers` (failure rate should rise when product-service is down).
This is a great "bug I found" story for interviews.

---

## Q11. ⭐ How do cascading failures happen, and how do you prevent them?

```
 product-service DB slow (2s → 20s)
   → product-service threads all busy
     → order-service calls hang (no timeout) → its 200 threads blocked
       → gateway calls to order-service hang → gateway connections exhausted
         → EVERY endpoint down, including ones that never touch products
```

Defense layers (each one alone is not enough):
| Layer | Prevents |
|---|---|
| Timeouts | threads waiting forever |
| Bulkhead | one dependency consuming all threads |
| Circuit breaker | repeatedly calling a dead dependency |
| Retry with backoff + budget | turning a blip into a storm |
| Fallback / graceful degradation | user-visible total failure |
| Load shedding / rate limiting at gateway | overload from outside |
| Async (Kafka) instead of sync where possible | temporal coupling – callee can be down |
| Autoscaling + readiness probes | capacity, routing to unhealthy pods |

Verify with **chaos testing** (kill/slow a dependency with Toxiproxy, Chaos Monkey for Spring Boot) and
watch circuit breaker metrics.

---

## Q12. Feign – error handling, header propagation, and its future

```java
// map HTTP errors to domain exceptions (and decide what is retryable)
class ProductErrorDecoder implements ErrorDecoder {
    private final ErrorDecoder defaultDecoder = new Default();
    public Exception decode(String methodKey, Response r) {
        return switch (r.status()) {
            case 404 -> new ProductNotFoundException(methodKey);       // business – no retry, ignored by CB
            case 503 -> new RetryableException(503, "unavailable", r.request().httpMethod(), (Long) null, r.request());
            default  -> defaultDecoder.decode(methodKey, r);
        };
    }
}

// propagate auth + correlation headers to downstream calls
@Bean
RequestInterceptor headerRelay() {
    return t -> {
        var attrs = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attrs != null) {
            Optional.ofNullable(attrs.getRequest().getHeader(HttpHeaders.AUTHORIZATION)).ifPresent(v -> t.header(HttpHeaders.AUTHORIZATION, v));
        }
        Optional.ofNullable(MDC.get("correlationId")).ifPresent(v -> t.header("X-Correlation-Id", v));
    };
}
```
- Feign's own `Retryer` defaults to **never retry** in Spring Cloud – keep it that way and retry with Resilience4j only (one layer).
- `RequestContextHolder` is ThreadLocal → empty in `@Async`/Kafka listener threads; for service-to-service calls without a user, use **client credentials** tokens.
- Spring Cloud OpenFeign is now feature-complete/maintenance; new code can use **HTTP interfaces + RestClient** ([MVC Q10](../mvc/spring-mvc-rest.md#q10--resttemplate-vs-webclient-vs-restclient-vs-http-interfaces-vs-feign--what-do-you-use-today)).

---

## Q13. ⭐ Saga – orchestration vs choreography; what if a compensation fails?

| | Orchestration (this project) | Choreography |
|---|---|---|
| Control | central orchestrator (order-service) sends commands | services react to each other's events |
| Visibility | flow in one place, easy to see state | flow spread across services |
| Coupling | orchestrator knows all steps | loose, but implicit flow |
| Best for | complex, many steps, business needs a status | simple flows, 2–3 steps |

```
 CreateOrder(PENDING) → ReserveStock ✔ → ChargePayment ✔ → Notify ✘
                             ▲               │
             compensate:  ReleaseStock ◄── Refund ◄── mark order CANCELLED
```
Hard questions:
- **Compensation fails?** Retry with backoff (compensations must be idempotent and retryable), then DLT + alert + manual intervention; never "forget" it – persist saga state.
- **Isolation:** other requests can see intermediate state → semantic locks (`PENDING` status), commutative updates, re-reading values.
- **Timeouts:** a step never replies → saga timeout triggers compensation; late reply must be ignored idempotently.
- **Pivot step:** after an irreversible step (e.g. shipment), only forward recovery is possible.

Details: [saga-orchestration.md](../../microservices/concepts/saga-orchestration.md).

---

## Q14. How do you query data that lives in several services?

| Approach | How | Trade-off |
|---|---|---|
| API composition | BFF/gateway calls order + customer + payment and merges | simple; latency, partial failure, N calls |
| **CQRS read model** | a service subscribes to events and keeps a denormalized view (e.g. "order history" table / Elasticsearch) | fast queries; eventual consistency, more infra |
| Data replication | each service keeps a local copy of the fields it needs (from events) | autonomy; stale data |
| ✘ Shared database | services join each other's tables | breaks independence – avoid |

---

## Q15. How do services authenticate each other?

```
 User call:      client ─JWT─► gateway (validate) ─JWT relay─► order-service ─JWT relay─► payment-service
 System call:    scheduler/Kafka listener ─ client_credentials token (scope=payments:write) ─► payment-service
 Transport:      mTLS between pods (service mesh) → identity of the calling workload
```
- Every service validates tokens itself (zero trust) – don't trust "it came from inside the network".
- Use audience/scope per service; short token lifetimes; JWKS for key rotation.
- See [Spring Security notes](../security/spring-security.md).

---

## Q16. How do you change APIs between services without breaking each other?

- **Backward-compatible changes first** (add optional fields, never rename/remove in one step); tolerant readers.
- **Consumer-driven contract tests** (Spring Cloud Contract / Pact): consumers publish expectations, provider CI verifies them → breaking change fails the provider's build, not production.
- Deploy order: provider supports old + new → consumers migrate → remove old (expand/contract, same idea as DB migrations).

---

## Q17. Spring Cloud vs service mesh (Istio / Linkerd) – what goes where?

| Concern | Spring Cloud (in-app) | Service mesh (sidecar / ambient) |
|---|---|---|
| Discovery & LB | Eureka + LoadBalancer | ✔ platform |
| mTLS, service identity | manual | ✔ automatic |
| Retries, timeouts | Resilience4j / client config | ✔ per-route policy |
| Circuit breaking | ✔ with **business fallbacks** | outlier detection, no business fallback |
| Traffic splitting / canary | gateway weights | ✔ fine-grained |
| Observability | Micrometer | ✔ network-level metrics/traces |
| Idempotency, sagas, compensation | ✔ app | ✘ |

Rule: infrastructure concerns → platform; anything needing **business knowledge** (fallback value,
which errors are retryable, idempotency) → application. Avoid configuring retries in **both** (Q7).

---

## Q18. ⭐ Troubleshooting tree

```
 503 from gateway / Feign "No servers available" / "Load balancer does not contain an instance"
   ├─ service registered?           Eureka dashboard :8761 / spring.application.name matches
   ├─ registered with wrong host?   eureka.instance.prefer-ip-address=true (Docker/K8s)
   └─ just restarted?               stale caches (Q1) – wait/refresh, retry on next instance

 Circuit always OPEN / never OPEN
   ├─ /actuator/circuitbreakers, /actuator/circuitbreakerevents
   ├─ 4xx counted as failures?      ignore-exceptions (Q6)
   └─ never opens?                  fallback on inner annotation swallows errors (Q10)

 Calls hang
   └─ missing connect/read timeouts (Q9); thread dump shows threads in socketRead

 Config not applied
   ├─ /actuator/env – is the property source from config-server present?
   ├─ wrong profile/label (git branch)
   └─ refreshed but not changed?    bean not @RefreshScope / value read at startup (Q5)

 Gateway route 404
   └─ predicate path vs StripPrefix / RewritePath, /actuator/gateway/routes

 Retry storm / DB overload during an incident
   └─ count attempts per layer (Q7), check retry metrics /actuator/retries
```

---

### Interview one-liner
Spring Cloud gives discovery (Eureka + client-side LoadBalancer), a reactive API gateway for
routing, auth and rate limiting, and centralized config with Bus refresh. Resilience is layered:
**timeouts first**, then bulkheads, circuit breakers (with slow-call detection and ignoring
business errors), and retries only for idempotent, transient failures with backoff and jitter at a
single layer. Resilience4j applies Retry → CircuitBreaker → RateLimiter → TimeLimiter → Bulkhead,
so the fallback belongs on the outermost layer. Cross-service consistency uses sagas with idempotent
compensations, and on Kubernetes or a service mesh I move discovery, mTLS and basic retries to the
platform while keeping business fallbacks in the app.

# Spring MVC / REST – Senior Interview Q&A (with examples & diagrams)

Related: [Question bank](../spring-senior-interview-questions.md) · [Spring Security](../security/spring-security.md) · [JPA (pagination, N+1)](../jpa/spring-data-jpa.md) · [Transactions](../transaction/spring-transaction.md)

Running example: `order-service` exposing `POST /api/orders`, `GET /api/orders/{id}`, `GET /api/orders?status=NEW`.

---

## Q1. ⭐ Walk through what happens when a request hits a Spring MVC controller

```
 HTTP request
     │
     ▼
 Tomcat acceptor → takes a worker thread from the pool (server.tomcat.threads.max=200)
     │
     ▼
 ┌──────────────── Servlet Filters (ordered) ────────────────┐
 │ CharacterEncodingFilter → CorrelationIdFilter (yours)      │
 │ → DelegatingFilterProxy → Spring Security FilterChainProxy │  ← 401/403 can end the request here
 └───────────────────────────┬───────────────────────────────┘
                             ▼
 ┌──────────────────────── DispatcherServlet ────────────────────────────────────┐
 │ 1. HandlerMapping (RequestMappingHandlerMapping)                               │
 │      "POST /api/orders" → OrderController#create  + interceptors   (404 if none)│
 │ 2. Interceptors.preHandle()                       (return false → stop)        │
 │ 3. HandlerAdapter (RequestMappingHandlerAdapter)                               │
 │      ArgumentResolvers:                                                        │
 │        @RequestBody  → HttpMessageConverter (Jackson) JSON → CreateOrderRequest │  415 / 400
 │        @Valid        → Bean Validation                                         │  400
 │        @PathVariable, @RequestParam, @AuthenticationPrincipal, Pageable ...    │
 │ 4. Controller method runs → OrderService (@Transactional proxy) → ...          │
 │ 5. ReturnValueHandler: ResponseEntity / object → HttpMessageConverter → JSON   │  406
 │ 6. Interceptors.postHandle()   (body already written for @ResponseBody!)       │
 │ 7. Interceptors.afterCompletion()  (always – cleanup, timing)                  │
 │                                                                                │
 │  ✘ exception anywhere in 2–5 → HandlerExceptionResolvers:                      │
 │      ExceptionHandlerExceptionResolver → @ExceptionHandler / @RestControllerAdvice │
 │      ResponseStatusExceptionResolver   → @ResponseStatus / ResponseStatusException │
 │      DefaultHandlerExceptionResolver   → standard Spring MVC exceptions → 4xx   │
 └────────────────────────────────────────────────────────────────────────────────┘
     │
     ▼
 Filters unwind (finally blocks) → response sent → thread back to the pool
```

Interview follow-ups:
- Exceptions thrown in a **filter** never reach `@RestControllerAdvice` (it lives inside the DispatcherServlet) → handled by Boot's `/error` (`BasicErrorController`) or Security's `AuthenticationEntryPoint` / `AccessDeniedHandler`.
- `postHandle` can't modify a `@ResponseBody` response – use `ResponseBodyAdvice` instead.

---

## Q2. ⭐ Filter vs HandlerInterceptor vs AOP – where do you put what?

| | Servlet Filter | HandlerInterceptor | AOP (`@Aspect`) |
|---|---|---|---|
| Level | Servlet container | Spring MVC (DispatcherServlet) | Any Spring bean method |
| Sees | raw `HttpServletRequest/Response` | request + **which handler** (method, annotations) | method args / return value |
| Runs for | everything incl. static, errors, security | only mapped controller requests | proxied beans only |
| Can wrap/replace request? | ✔ (e.g. cache body) | ✘ | ✘ |
| Typical use | correlation id / MDC, security, CORS, compression, request logging | per-endpoint checks via custom annotation, locale, tenant from path | auditing, timing, idempotency, retries in service layer |

### Example – correlation-id filter (every microservice needs one)
```java
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class CorrelationIdFilter extends OncePerRequestFilter {
    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String id = Optional.ofNullable(req.getHeader("X-Correlation-Id"))
                            .orElse(UUID.randomUUID().toString());
        MDC.put("correlationId", id);
        res.setHeader("X-Correlation-Id", id);
        try {
            chain.doFilter(req, res);
        } finally {
            MDC.remove("correlationId");     // thread is reused – always clean up!
        }
    }
}
```
(With Micrometer Tracing, `traceId`/`spanId` are put into MDC for you – see the Observability section.)

### Example – interceptor reading a custom annotation
```java
@Target(METHOD) @Retention(RUNTIME) @interface RequiresTenant {}

class TenantInterceptor implements HandlerInterceptor {
    public boolean preHandle(HttpServletRequest req, HttpServletResponse res, Object handler) {
        if (handler instanceof HandlerMethod hm && hm.hasMethodAnnotation(RequiresTenant.class)
                && req.getHeader("X-Tenant-Id") == null) {
            res.setStatus(400);
            return false;                     // stop the chain
        }
        return true;
    }
}
// register: WebMvcConfigurer#addInterceptors(registry.addInterceptor(new TenantInterceptor()).addPathPatterns("/api/**"))
```

---

## Q3. ⭐ How do you design global exception handling? What is `ProblemDetail`?

Goal: **one consistent error contract across all services**, no stack traces leaked, proper status codes.

RFC 9457 (formerly 7807) `application/problem+json`:
```json
{
  "type": "https://errors.shop.com/order-not-found",
  "title": "Order not found",
  "status": 404,
  "detail": "Order 42 does not exist",
  "instance": "/api/orders/42",
  "errorCode": "ORDER_404",
  "traceId": "4bf92f3577b34da6"
}
```

```java
@RestControllerAdvice
class GlobalExceptionHandler extends ResponseEntityExceptionHandler {   // handles Spring's own MVC exceptions as ProblemDetail

    @ExceptionHandler(OrderNotFoundException.class)
    ProblemDetail notFound(OrderNotFoundException ex) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, ex.getMessage());
        pd.setType(URI.create("https://errors.shop.com/order-not-found"));
        pd.setProperty("errorCode", "ORDER_404");
        return pd;
    }

    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    ProblemDetail conflict() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "Resource was modified, reload and retry");
    }

    @ExceptionHandler(Exception.class)                         // last resort
    ProblemDetail unexpected(Exception ex) {
        log.error("Unhandled", ex);                            // full details in logs only
        return ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR, "Unexpected error");
    }
}
```
```properties
spring.mvc.problemdetails.enabled=true      # Spring's built-in exceptions also render as ProblemDetail
server.error.include-stacktrace=never
```

Senior points:
- Domain exceptions (`OrderNotFoundException`) in the service layer, **mapping to HTTP** only in the advice.
- Put the advice + error model in a **shared starter** so all 30 services return the same shape.
- Include `traceId` so support can find the logs.
- Map downstream errors deliberately: a 404 from payment-service is usually a **502/500** for your caller, not a 404.

---

## Q4. Validation – `@Valid` vs `@Validated`, path/query params, groups, custom constraints

```java
record CreateOrderRequest(
    @NotNull Long customerId,
    @NotEmpty List<@Valid OrderLine> lines,           // @Valid → cascade into elements
    @Email String notifyEmail) {}

record OrderLine(@NotBlank String sku, @Positive int qty) {}

@PostMapping("/api/orders")
ResponseEntity<OrderDto> create(@Valid @RequestBody CreateOrderRequest req) { ... }

@GetMapping("/api/orders/{id}")
OrderDto get(@PathVariable @Positive Long id) { ... }   // Spring 6.1+: validated automatically
```

| | `@Valid` (Jakarta) | `@Validated` (Spring) |
|---|---|---|
| Cascading into nested objects | ✔ | ✘ |
| Validation **groups** | ✘ | ✔ `@Validated(OnCreate.class)` |
| On a class → method-level validation (service layer) | ✘ | ✔ (AOP proxy) |

Exceptions to handle:
| Exception | When |
|---|---|
| `MethodArgumentNotValidException` | `@Valid @RequestBody` fails |
| `HandlerMethodValidationException` | Spring 6.1+ built-in validation of `@PathVariable`/`@RequestParam` constraints |
| `ConstraintViolationException` | method validation via `@Validated` on a bean (e.g. service) |

### Custom constraint
```java
@Target(FIELD) @Retention(RUNTIME)
@Constraint(validatedBy = SkuValidator.class)
@interface ValidSku { String message() default "invalid SKU"; Class<?>[] groups() default {}; Class<? extends Payload>[] payload() default {}; }

class SkuValidator implements ConstraintValidator<ValidSku, String> {
    public boolean isValid(String v, ConstraintValidatorContext c) { return v != null && v.matches("[A-Z]{3}-\\d{4}"); }
}
```
Keep validators to **format/shape**; business rules ("customer has credit") belong in the service.

---

## Q5. ⭐ How do you make a POST endpoint idempotent?

Network timeout → client doesn't know if the order was created → retries → **double order / double charge**.

| Method | Idempotent by definition? |
|---|---|
| GET, HEAD, PUT, DELETE | ✔ (same result if repeated) |
| **POST**, PATCH | ✘ → needs an **Idempotency-Key** |

```
 Client: POST /api/orders   Idempotency-Key: 7f3c...   (same key on every retry)

 Server
   │ INSERT idempotency_key(key, request_hash, status=IN_PROGRESS)   ── unique constraint
   │    ├─ inserted     → process → store response (status 201, body) → status=COMPLETED
   │    └─ already exists:
   │          COMPLETED, same hash   → return the STORED response (no re-processing)
   │          COMPLETED, diff. hash  → 422 (key reused for a different request)
   │          IN_PROGRESS            → 409 Conflict (retry later)
   ▼
 Keys expire after e.g. 24h
```

```java
@PostMapping("/api/orders")
ResponseEntity<OrderDto> create(@RequestHeader("Idempotency-Key") String key,
                                @Valid @RequestBody CreateOrderRequest req) {
    return idempotencyService.execute(key, req, () -> {
        OrderDto created = orderService.create(req);
        return ResponseEntity.created(URI.create("/api/orders/" + created.id())).body(created);
    });
}
```
Senior points: unique constraint (not check-then-insert), store the **response**, fingerprint the
request, TTL cleanup, Redis (`SET key NX EX`) or DB table, and pass the same key **downstream**
(payment gateway) — this is the same idea as the idempotent Kafka consumer.

---

## Q6. API versioning – which strategy?

| Strategy | Example | + | − |
|---|---|---|---|
| **URI path** | `/api/v2/orders` | obvious, cache/gateway-friendly, easy routing | URL changes, "not RESTful" purists |
| Header | `X-API-Version: 2` | clean URLs | invisible, harder to test/cache |
| Media type | `Accept: application/vnd.shop.order.v2+json` | precise, per-resource | complex for clients |
| Query param | `?version=2` | simple | easy to forget, caching quirks |

Spring Framework 7 adds first-class support:
```java
@GetMapping(path = "/api/orders/{id}", version = "2")
OrderV2Dto getV2(@PathVariable Long id) { ... }
// configure the strategy (header / path / media type / param) via WebMvcConfigurer#configureApiVersioning
```

What matters more than the mechanism:
- Prefer **additive, backward-compatible changes** (new optional fields) → no new version needed.
- New version only for breaking changes; run both, track usage of the old one, announce deprecation (`Deprecation` / `Sunset` headers), then remove.
- Consumer-driven contract tests catch accidental breaking changes.

---

## Q7. Pagination & filtering for large datasets

```java
@GetMapping("/api/orders")
Page<OrderSummary> list(@RequestParam(required = false) OrderStatus status,
                        @PageableDefault(size = 20, sort = "createdAt", direction = DESC) Pageable pageable) { ... }
// GET /api/orders?status=NEW&page=3&size=20&sort=createdAt,desc
```
- **Cap the page size** (`spring.data.web.pageable.max-page-size=100`) – otherwise `size=1000000`.
- Don't serialize `PageImpl` directly (unstable JSON); return a DTO or use
  `spring.data.web.pageable.serialization-mode=via_dto`.
- Deep offsets are slow → **keyset/cursor** pagination for feeds & exports:
  `GET /api/orders?after=eyJpZCI6MTAwfQ&limit=20` → response includes `nextCursor`.
  Details: [JPA Q15](../jpa/spring-data-jpa.md#q15-pagination--page-vs-slice-vs-keyset-scrolling).

---

## Q8. ⭐ Thread-per-request: what happens when 500 concurrent requests hit a service with 200 Tomcat threads?

```
 server.tomcat.threads.max=200     server.tomcat.max-connections=8192    server.tomcat.accept-count=100

 500 requests
   ├─ 200 → processed by worker threads
   ├─ 300 → accepted connections, WAITING for a free thread (within max-connections)
   └─ beyond max-connections → OS backlog (accept-count) → then connection refused / timeouts
```

The real bottleneck is usually **downstream**, not Tomcat:
```
 200 threads ──► Hikari pool (20 connections) ──► 180 threads blocked waiting for a connection
 200 threads ──► slow payment-service (3s)     ──► all threads busy → new requests queue → latency explodes
```

Fixes / talking points:
- **Timeouts everywhere** (HTTP client connect/read, DB `connection-timeout`, query timeout) so threads are freed.
- **Bulkheads** (separate pools per downstream) + **circuit breakers** so one slow dependency can't eat all threads.
- **Virtual threads** (`spring.threads.virtual.enabled=true`, Boot 3.2+, Java 21): each request on a cheap virtual thread → thousands of concurrent blocking requests; but the **DB pool is still 20** – the limit moves, it doesn't disappear. Watch for pinning (`synchronized` around blocking I/O on older JDKs).
- Size the pool from measurements (Little's law: concurrency = throughput × latency), not guesses.

---

## Q9. `Callable`, `DeferredResult`, `SseEmitter`, `StreamingResponseBody` – when?

All free the **Tomcat request thread** while work continues elsewhere (Servlet async).

| Return type | Use case |
|---|---|
| `Callable<T>` | run slow work on Spring's MVC async executor |
| `DeferredResult<T>` / `CompletableFuture<T>` | result produced by **another thread/event** (e.g. Kafka reply, long-polling) |
| `SseEmitter` | server-sent events: push order-status updates to a browser |
| `ResponseBodyEmitter` | stream several objects over one response |
| `StreamingResponseBody` | stream a large file/CSV export without loading it in memory |

```java
@GetMapping(path = "/api/orders/{id}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
SseEmitter events(@PathVariable Long id) {
    SseEmitter emitter = new SseEmitter(Duration.ofMinutes(5).toMillis());
    orderEvents.subscribe(id, status -> emitter.send(SseEmitter.event().name("status").data(status)));
    emitter.onCompletion(() -> orderEvents.unsubscribe(id));
    return emitter;
}
```
⚠️ Async processing re-dispatches the request: Security context, MDC, and `@Transactional` don't
automatically follow to the worker thread. With virtual threads, plain blocking code often replaces `Callable`.

---

## Q10. ⭐ RestTemplate vs WebClient vs RestClient vs HTTP interfaces vs Feign – what do you use today?

| Client | Style | Status / when |
|---|---|---|
| `RestTemplate` | sync, template methods | maintenance mode – keep in legacy code |
| `WebClient` | reactive, non-blocking | WebFlux apps, streaming, massive fan-out |
| **`RestClient`** (Spring 6.1+) | sync, fluent (WebClient-like API) | ✔ default choice for blocking MVC apps |
| **HTTP interfaces** (`@HttpExchange`) | declarative interface, backed by RestClient/WebClient | ✔ Feign-like without Spring Cloud dependency |
| OpenFeign (Spring Cloud) | declarative | feature-complete / maintenance; fine if already used |

```java
@HttpExchange("/api/payments")
interface PaymentClient {
    @PostExchange
    PaymentDto charge(@RequestBody ChargeRequest req, @RequestHeader("Idempotency-Key") String key);
    @GetExchange("/{id}")
    PaymentDto get(@PathVariable String id);
}

@Bean
PaymentClient paymentClient(RestClient.Builder builder) {
    var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(2)).build());
    factory.setReadTimeout(Duration.ofSeconds(3));

    RestClient client = builder                         // Boot's builder: observability, message converters
        .baseUrl("http://payment-service")
        .requestFactory(factory)
        .defaultStatusHandler(HttpStatusCode::is4xxClientError,
              (req, res) -> { throw new PaymentRejectedException(res.getStatusCode()); })
        .build();
    return HttpServiceProxyFactory.builderFor(RestClientAdapter.create(client))
                                  .build().createClient(PaymentClient.class);
}
```
Senior points: **always set timeouts** (defaults can be infinite), use the Boot-provided **builder**
(gets tracing + metrics), pool connections, propagate auth/correlation headers, wrap with
Resilience4j (retry only idempotent calls!).

---

## Q11. Jackson / message converters – what do you customize?

```properties
spring.jackson.default-property-inclusion=non_null
spring.jackson.serialization.write-dates-as-timestamps=false   # ISO-8601 dates
spring.jackson.deserialization.fail-on-unknown-properties=false # Boot default – tolerant reader
```
```java
@Bean
Jackson2ObjectMapperBuilderCustomizer jsonCustomizer() {
    return b -> b.modulesToInstall(new JavaTimeModule()).featuresToDisable(SerializationFeature.FAIL_ON_EMPTY_BEANS);
}
```
- **Customize, don't replace** Boot's `ObjectMapper` (defining your own `@Bean ObjectMapper` drops Boot's settings).
- Boot 4 / Spring Framework 7 move to **Jackson 3** (`tools.jackson` packages) – customizer types change accordingly.
- Never return **JPA entities**: lazy-loading exceptions, N+1 during serialization, infinite recursion on
  bidirectional relations, leaking internal fields, mass-assignment on input. Use **records as DTOs**.
- Content negotiation: `produces`/`consumes` → **406** if the client's `Accept` can't be satisfied,
  **415** if `Content-Type` isn't supported.

---

## Q12. CORS – how does it work and where do you configure it?

```
 Browser (https://shop.com)                             API (https://api.shop.com)
   │ OPTIONS /api/orders                                   │
   │ Origin: https://shop.com                              │
   │ Access-Control-Request-Method: POST   ── preflight ──►│
   │◄── 200 Access-Control-Allow-Origin: https://shop.com ─│
   │    Access-Control-Allow-Methods: POST                 │
   │ POST /api/orders  (actual request) ──────────────────►│
```
```java
@Bean
CorsConfigurationSource corsConfigurationSource() {
    var c = new CorsConfiguration();
    c.setAllowedOrigins(List.of("https://shop.com"));      // not "*" together with credentials
    c.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE"));
    c.setAllowedHeaders(List.of("Authorization", "Content-Type", "Idempotency-Key"));
    c.setAllowCredentials(true);
    var src = new UrlBasedCorsConfigurationSource();
    src.registerCorsConfiguration("/api/**", c);
    return src;
}
// Spring Security: http.cors(Customizer.withDefaults())  → preflight handled BEFORE authentication
```
Gotchas: without `http.cors()` the OPTIONS preflight gets **401** from Security; in microservices
configure CORS **once at the API gateway** (duplicate `Access-Control-Allow-Origin` headers break browsers).
CORS is a browser protection – it does **not** secure your API from curl/other servers.

---

## Q13. REST design – which status codes and response shapes?

| Situation | Status |
|---|---|
| Created | **201** + `Location` header |
| Accepted for async processing (saga started) | **202** + link to status resource |
| Success, no body (DELETE) | 204 |
| Validation error | 400 (or 422 for semantically invalid) |
| Not authenticated / not allowed | 401 / 403 |
| Not found | 404 |
| Version conflict / duplicate / invalid state transition | **409** |
| `If-Match` ETag mismatch (optimistic locking) | **412** |
| Rate limited | **429** + `Retry-After` |
| Downstream failure / timeout | 502 / 503 / 504 |

```java
@PostMapping("/api/orders")
ResponseEntity<OrderDto> create(@Valid @RequestBody CreateOrderRequest req) {
    OrderDto o = orderService.create(req);
    return ResponseEntity.created(URI.create("/api/orders/" + o.id())).body(o);
}
```
Other points: nouns + plural resources (`/orders/{id}/items`), state changes as sub-resources or
explicit actions (`POST /orders/{id}/cancel`), `ETag` + `If-None-Match` for caching, document with
OpenAPI (springdoc) generated from code or contract-first.

---

## Q14. How do you protect a REST API in production (beyond authentication)?

| Risk | Protection |
|---|---|
| Abuse / traffic spikes | Rate limiting at gateway (token bucket, Redis) or Bucket4j; **429** |
| Huge payloads | `spring.servlet.multipart.max-file-size`, `server.tomcat.max-http-form-post-size`, limit list sizes with `@Size` |
| Mass assignment (`"role":"ADMIN"` in body) | separate request DTOs, never bind directly to entities |
| Huge page sizes / expensive queries | max page size, required filters, query timeouts |
| Leaking internals | ProblemDetail without stack traces, no entity exposure |
| Slow clients/dependencies | timeouts, bulkheads, circuit breakers |
| Injection | parameterized queries, validation, output encoding |

---

## Q15. ⭐ Troubleshooting tree

```
 404 Not Found
   ├─ Controller not scanned? (package outside @SpringBootApplication package)
   ├─ server.servlet.context-path / gateway prefix mismatch
   └─ Trailing slash: Spring 6 no longer matches "/orders/" to "/orders"
 405 Method Not Allowed   → wrong HTTP method / missing mapping for it
 415 Unsupported Media   → missing/wrong Content-Type: application/json
 406 Not Acceptable      → Accept header vs produces; no converter for the return type
 400 Bad Request         → JSON parse error (HttpMessageNotReadableException), missing @RequestParam, validation
 401 / 403               → Security filter chain (incl. CORS preflight without http.cors())
 CORS error in browser   → preflight failing / duplicate headers from gateway + service
 500 in JSON rendering   → LazyInitializationException / infinite recursion → return DTOs
 Error response not in your ProblemDetail format
                         → thrown in a filter (advice doesn't apply) or another advice has higher @Order
 Slow endpoint           → thread dump: threads waiting on Hikari / HTTP client without timeout (Q8)
```

Useful settings while debugging:
```properties
logging.level.org.springframework.web=DEBUG                 # mapping, converters, resolved exceptions
spring.mvc.log-request-details=true                          # (dev only) log params/headers
management.endpoints.web.exposure.include=mappings,health    # /actuator/mappings lists all endpoints
```

---

### Interview one-liner
A request goes through servlet **filters** (security, correlation id) into the **DispatcherServlet**,
which finds the handler, runs **interceptors**, resolves arguments with **message converters** and
**validation**, calls the controller, and maps exceptions through **`@RestControllerAdvice`** to a
consistent **`ProblemDetail`**. In production I care about idempotent POSTs (Idempotency-Key),
timeouts and bulkheads because the thread-per-request model (or virtual threads) is limited by
downstream pools, `RestClient` / HTTP interfaces for service calls, DTOs instead of entities, and
CORS + rate limiting at the gateway.

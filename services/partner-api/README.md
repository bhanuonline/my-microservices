# partner-api

The **externally exposed REST API** for partner systems. It is built as a reference implementation of REST design, error handling, security and documentation.

| | |
|---|---|
| Port | `8110` |
| Base path | `/v1` |
| Swagger UI | http://localhost:8110/swagger-ui.html |
| OpenAPI JSON | http://localhost:8110/v3/api-docs/public-v1 |
| Health | `/actuator/health/liveness`, `/actuator/health/readiness` |
| Internal OpenAPI | http://localhost:8110/v3/api-docs/internal |
| Auth | OAuth2 client credentials via `infra/auth-server` (:8095); Basic for `/internal/**`. See [security](docs/security.md) |

## Run

```bash
cd services/partner-api
mvn spring-boot:run                                    # in-memory H2, seeded, zero infra
SPRING_PROFILES_ACTIVE=mysql mvn spring-boot:run       # shared MySQL (create database partnerdb first)
mvn test                                               # 159 tests; the 6 MySQL ones need Docker (skipped otherwise)
SPRING_PROFILES_ACTIVE=prod,mysql …                    # refuses to start until every dev secret is replaced
mvn javadoc:javadoc                                    # → target/site/apidocs/index.html
```

> The root reactor build is currently broken by an unrelated duplicate `openfeign` dependency in `services/product-service/pom.xml`, so build this module from its own directory.

Try it with the files in [`http/`](http/) (IntelliJ / VS Code REST Client): products, orders, jobs, webhooks.

**Postman / curl:** import [`postman/`](postman/) (collection + environment, 63 requests with auto token and chained ids), or run [`curl/partner-api.sh`](curl/partner-api.sh), an end-to-end walkthrough that prints each curl command. See [postman/README.md](postman/README.md).

## Phases

| Phase | Scope | Status |
|---|---|---|
| 1 | Products CRUD, DTOs, validation, RFC 9457 errors, ETag/If-Match, merge patch, search/paging/sort/sparse fields, OpenAPI, Javadoc | ✅ done |
| 2 | OAuth2 resource server (JWT: sig/iss/aud/exp/client_id), scopes in filter + `@PreAuthorize`, partner ownership, Basic + roles for `/internal/**`, 401/403/503 problems, OpenAPI security | ✅ done |
| 3 | Orders: Idempotency-Key (IETF draft), stock reservation with row locks, state machine + action endpoints, signed cursor paging, bulk `207` | ✅ done |
| 4 | Async jobs (`202` + status monitor, DB-backed queue, crash recovery, retention/`410`), multipart CSV import, Range/`Repr-Digest` downloads, streaming CSV/NDJSON export, CSV-injection guard | ✅ done |
| 5 | Webhooks (Standard Webhooks HMAC signatures, transactional outbox, backoff + jitter, circuit breaker, secret rotation, delivery log + redeliver, SSRF guard, AES-GCM secrets at rest), per-partner token-bucket rate limiting (`429`, `RateLimit` headers, weighted costs) | ✅ done |
| 6 | OWASP API Top 10 review: body-size + JSON parser limits, CSP/CORP headers, connector timeouts, prod fail-fast on dev secrets, deprecation/sunset headers. Testcontainers MySQL suite. Partner onboarding guide | ✅ done |
| 7 | Contract-first: explicit operationIds, style-guide linter on the generated OpenAPI, breaking-change gate against the approved contract (`contract/`), auto changelog, Pact consumer + provider verification, CI workflow with oasdiff | ✅ done |
| 8 | Observability: Prometheus metrics tagged by partner / operationId / errorCode, job and webhook business metrics, Brave/Zipkin tracing (jobs, deliveries, SQL spans), JSON logs with traceId, Grafana dashboard + SLO burn-rate alerts, test that every dashboard/alert metric exists | ✅ done |
| 9 | Redis: rate-limit buckets shared by all instances (atomic Lua token bucket on Redis time), version-guarded product read cache invalidated after commit, circuit breaker with local fallback (fail open), idempotency deliberately kept in the DB | ✅ done |
| 10 | v2 side by side: products v2 (money in minor units, cursor paging, PATCH only) as an adapter over the same domain, shared ids/ETags; v1 products deprecated with enforced sunset (410), brownouts and per-partner usage metrics; one approved contract per version; migration guide | ✅ done |
| 11 | SDKs: Java and TypeScript generated from the approved v1/v2 contracts plus a handwritten layer (token caching, safe retries, typed problems, ETags, lazy cursor paging, order idempotency, deprecation notices, webhook verification); the Java SDK records a Pact the service verifies; CI rebuilds both | ✅ done |
| 12 | k6 load tests: smoke/load/stress/spike/soak with per-operation SLO thresholds (open-model arrival rates), plus correctness under concurrency (rate limiter exactness, one order per Idempotency-Key, one winner per ETag) with real JWT validation; found and fixed commit-time race answering 409 instead of 412, and ERROR-log noise from handled idempotency races; baseline + knee documented | ✅ done |
| 13 | Edge gateway (`services/partner-gateway`, Spring Cloud Gateway): routes only the public surface (404 for `/internal`, `/actuator`), edge JWT checks with the backend re-validating (zero trust), per-IP and per-partner flood protection, body limits, timeouts, circuit breaker, read-only retries, forged `X-Forwarded-*` removed, problem+json with the same codes, CORS for the portal; 22 tests, k6 through the gateway, measured overhead | ✅ done |
| 14 | Developer portal (`portal/`): static site generated from the approved contracts and partner docs: reference per version with error codes per response and curl, guides, search, a "Try it" console (CORS opened for exact origins at the gateway); strict CSP; 10 site checks + browser-verified | ✅ done |

## Layout

```
com.example.partnerapi
├── api/v1/        controllers (thin): Product, Order, Report, ProductImport, ApiRoot; Pages, JobResponses
├── api/dto/       public JSON contract: records, Money, PageResponse, ApiProblem (doc schema)
├── service/       use cases + rules: ProductService, OrderService, OrderBatchService, IdempotencyService, OrderAssembler, JsonMergePatch, SortParser
├── job/          async jobs: Job(+Repository), JobWorker, JobService, JobFileStore, handlers (OrderReport, ProductImport)
├── csv/          RFC 4180 reader + injection-safe writer
├── webhook/      subscriptions, WebhookPublisher (outbox), WebhookDispatcher, signing, SecretCipher, UrlGuard
├── ratelimit/    RateLimiter (token bucket per partner) + RateLimitFilter
├── domain/        JPA entities Product, Order(+Item, ShippingAddress), IdempotencyRecord; status state machines
├── repository/    Spring Data + Specifications
├── mapper/        MapStruct (unmapped field = compile error)
├── api/internal/  operator controller (HTTP Basic)
├── security/      SecurityConfig (3 chains), PartnerJwtValidators, Scopes, @CurrentPartner, problem 401/403
├── error/         ErrorCode catalogue, ApiException hierarchy, GlobalExceptionHandler, ProblemDetails
├── web/           RequestIdFilter, ETags, CursorCodec, SparseFieldset(+Advice), media types
├── validation/    @ValidMoney
└── config/        typed properties, OpenAPI
```

Outside the service: `contract/` (approved OpenAPI documents + changelog), `sdk/java`, `sdk/typescript`
(clients generated from those contracts), `postman/`, `curl/`, `observability/`, `load/` (k6 load tests), `portal/` (developer portal, generated from the contracts).

## Docs

* [API style guide](docs/api-style-guide.md): the rules every endpoint follows
* [Error catalogue](docs/error-catalogue.md): every `errorCode`, when it happens, and what the client should do
* [Security design](docs/security.md): chains, token validation, scopes, ownership, threat coverage
* [OWASP API Top 10 review](docs/owasp-api-top10.md): each risk → controls → the test that proves it
* [**Partner onboarding guide**](docs/partner-guide.md): what an integrating partner reads first
* [API contract](docs/api-contract.md): lint rules, breaking-change rules, approving changes, Pact
* [Observability](docs/observability.md): metrics, traces, logs, dashboard, SLO alerts, runbook
* [Redis](docs/redis.md): what moved to Redis and what deliberately didn't, cache race guard, failure behaviour
* [Migrating products to v2](docs/migrations/products-v2.md): partner-facing guide, timeline, endpoint map
* [SDKs](sdk/README.md): Java and TypeScript clients, what the handwritten layer adds, Pact contract
* [Load testing](docs/load-testing.md): k6 scenarios, SLOs, how to run, baseline and what the runs found
* [Edge gateway](docs/gateway.md): what the gateway does vs the API, routes, edge errors, trust boundary, measured cost
* [Developer portal](portal/README.md): what partners see, how it is built, its security
* [Contract changelog](contract/CHANGELOG.md): every approved change to the public API

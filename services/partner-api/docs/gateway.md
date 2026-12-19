# Partner edge gateway

`services/partner-gateway` (Spring Cloud Gateway 4.1, WebFlux) is what partners call. It forwards
to partner-api, which in production is reachable **only** from the gateway.

```
partner ──HTTPS──▶ partner-gateway :8100 ──▶ partner-api :8110 ──▶ DB / Redis
                     │  ops port :8101 (health, metrics, routes): not published
                     └─ JWKS ◀── auth server
```

It is separate from `infra/api-gateway`, the internal gateway for the other microservices. One
edge per audience: partner traffic gets its own limits, routes, deploys and failure domain.

## Who does what

| Concern | Gateway (edge) | partner-api (backend) |
|---|---|---|
| Surface | only `/v1/**`, `/v2/**` and the published OpenAPI documents are routed; anything else is `404 GEN-404-001`, so `/internal/**` and `/actuator/**` are unreachable by construction | all endpoints, plus `/internal` (operators) and actuator |
| Authentication | verifies signature (JWKS), issuer, audience, expiry: bad tokens never reach the backend | verifies the token **again, fully** (zero trust), plus `client_id = sub` |
| Authorization | none | scopes, data ownership |
| Rate limits | coarse flood protection per IP (before auth) and per partner (after), in memory per instance | exact plan quotas, shared by all instances (Redis) |
| Body size | rejects declared `Content-Length` over 1 MB (6 MB for product imports) before auth | caps what it reads (chunked bodies too), JSON depth/strings |
| Resilience | timeouts per route, circuit breaker, one retry for safe reads | idempotency keys, optimistic locking |
| Request id | accepts a safe `X-Request-Id` or makes one; forwards it; echoes it | uses it as problem `traceId`, logs it |
| Forwarding headers | **removes** client-sent `Forwarded`/`X-Forwarded-*`, sets its own | builds `Location` and pagination links from them |
| Errors | problem+json, same shape and codes as the backend | the error catalogue |

Why check tokens twice? The gateway's check is about *cost and identity*: garbage and expired
tokens cost the backend nothing, and the partner is known at the edge for limits and logs. The
backend's check is about *trust*: it never assumes "the gateway already checked", so a
misrouted call, a gateway misconfiguration or an attacker inside the network still meets full
validation. Scopes stay in the backend, which knows its own operations.

## Routes

| Route | Matches | Timeout | Retry |
|---|---|---|---|
| `openapi` | `GET /v3/api-docs/public-v1`, `public-v2` | 10 s | reads |
| `transfer-download` | `GET /v1/products/export`, `/v1/reports/{id}/file`, `/v1/products/imports/{id}/file` | 120 s | none (a download would restart from zero) |
| `transfer-upload` | `POST /v1/products/imports` | 120 s | none |
| `partner-api` | `/v1`, `/v1/**`, `/v2`, `/v2/**` | 10 s | reads |

**Retries:** `GET`/`HEAD` only, once, on 502/503/504 or a connection failure, with jittered
backoff. Not on 500 (a bug, not a blip). **Writes are never retried by the gateway:** whether a
POST may be repeated depends on its `Idempotency-Key`, which only the client owns. A gateway
that retried a write after a timeout could place an order twice. The SDKs retry writes safely,
reusing the key.

**Circuit breaker** (`partner-api`, resilience4j): opens when ≥ 50 % of the last 20 calls failed
at the transport level or timed out (or ≥ 80 % were slower than 5 s). While open, calls are
refused at once with `503 GEN-503-001` and `Retry-After: 10`, instead of piling up connections
on a dead or hanging backend. Responses *from* the backend, 5xx included, are relayed untouched
and don't count: they carry the backend's own problem codes. The time limiter is set above the
longest route timeout (its default of 1 s would cut downloads short); the per-route response
timeout is what fires (`504 GEN-504-001`).

## Edge errors

| Situation | Status | Code | Retry-After |
|---|---|---|---|
| no token | 401 | SEC-401-001 | |
| bad/expired/foreign token | 401 | SEC-401-002 (`detail` says which: expired, issuer, audience) | |
| JWKS unreachable (can't verify: fail closed) | 503 | SEC-503-001 | 5 |
| unknown path (incl. `/internal`, `/actuator`) | 404 | GEN-404-001 | |
| declared body too large | 413 | GEN-413-001 | |
| flood protection | 429 | GEN-429-001 | yes |
| backend unreachable | 502 | GEN-502-001 | 1 |
| circuit open | 503 | GEN-503-001 | 10 |
| backend too slow | 504 | GEN-504-001 | |

`401`s carry `WWW-Authenticate: Bearer` (with `error="invalid_token"` when a token was sent).
Problems from either layer have the same fields and the request id as `traceId`, so partners
and the SDKs don't need to know which layer answered.

## Forwarded headers: the trust boundary

partner-api runs with `server.forward-headers-strategy: framework`: it builds `Location`,
pagination `links` and logged client IPs from `X-Forwarded-Host/Proto/Port/For`. That is safe
**only** because the gateway removes those headers from client requests and sets them from the
real connection. Otherwise a client could send `X-Forwarded-Host: evil.example` and get links to
an attacker's host. Two consequences:

* partner-api must not be reachable except through the gateway (network policy / security group);
* if a load balancer sits in front of the gateway, list its IPs in `TRUSTED_PROXIES` so its
  forwarding headers are kept.

Checked live: a product created through the gateway gets `Location: http://localhost:8100/...`
(the gateway's host), and list `links` point at the gateway too.

## Flood protection vs plans

| | per IP | per partner |
|---|---|---|
| when | before authentication | after |
| default | burst 2000, 1000/s | burst 400, 200/s |
| purpose | stop a flood before spending CPU on signatures | stop one partner's runaway job from monopolising the edge |

Both are in memory, **per gateway instance**: with N instances a partner gets up to N× through.
That's fine for an edge circuit-breaker on volume. Business quotas (`RateLimit-Policy`, per
plan, exact across instances) remain in partner-api.

The per-IP limit is deliberately **above** the per-partner one: many partners send everything
from one NAT/egress address. The first version had IP 100/s < partner 200/s, and the k6 `races`
scenario through the gateway showed the IP limit throttling a single legitimate partner.

## CORS (developer portal)

The portal's "Try it" console calls the API from a browser, from another origin. The gateway
answers CORS for **exact origins only** (`CORS_ORIGINS=https://developers.example.com`; wildcards
and paths are refused at startup), on `/v1/**` and `/v2/**`, **without credentials** (the token is
an `Authorization` header, never a cookie). It exposes the headers partners need (`ETag`,
`Location`, `X-Request-Id`, `RateLimit*`, `Deprecation`, `Sunset`, `Retry-After`, ...). Preflights are
answered at the edge without a token; edge errors (401, 429, ...) carry the CORS headers too, so
the console can show the problem instead of "network error". Unset (the default) means no CORS.

## Operations

* **Ops port 8101** (not published): `/actuator/health` (liveness/readiness), `/actuator/prometheus`,
  `/actuator/gateway/routes` (read-only route list).
* **Metrics:** `spring_cloud_gateway_requests_seconds{routeId,status,outcome,httpMethod}`,
  `resilience4j_circuitbreaker_state{name="partner-api"}`, `http_server_requests_seconds`.
* **Logs:** JSON; one `ACCESS` line per request with `requestId`, `partner`, `route`, `status`,
  `durationMs`, `clientIp` (path without query string: it can carry personal data).
* **Tracing:** Brave/Zipkin, with the gateway's observability support propagating the trace context to
  partner-api (configured; not yet checked against a running Zipkin).
* **Graceful shutdown:** configured to let in-flight requests finish (up to 20 s) on deploy or scale-in.

Run it:

```bash
cd services/partner-gateway
AUTH_ISSUER=... AUTH_JWKS_URI=... BACKEND_URI=http://localhost:8110 mvn spring-boot:run
# or, with k6 against the full stack:
cd ../partner-api/load && GATEWAY=1 ./run-local.sh smoke races
```

## Tested

`partner-gateway` has 22 tests on a real Netty server, real JWT validation against a JWKS, and a
stub backend that records what reached it:

* relay: status, body and headers pass through; token relayed; forged `X-Forwarded-*` removed
  and replaced; safe request ids kept, unsafe ones replaced; backend problems untouched;
* auth: no token (401 SEC-401-001); expired, unknown issuer, wrong audience, forged signature and
  garbage (401 SEC-401-002 with the right `detail`), **backend never called**; public
  endpoints need no token;
* surface: `/internal/...`, `/actuator/...`, unknown paths are 404 with or without a token;
* limits: oversized body 413 before auth, uploads get more; per-IP flood stopped before tokens
  are checked; one runaway partner throttled while another isn't;
* resilience: GET retried once on 503; POST never retried; 500 not retried; slow backend 504;
  backend down 502, then the breaker opens and refuses at once with 503 + `Retry-After: 10`;
  JWKS down → 503 SEC-503-001 (fail closed);
* CORS: preflight from the portal answered without a token; other origins refused; exposed
  headers; errors readable cross-origin; no CORS when unconfigured; wildcards rejected.

Writing them found two mapping bugs, both fixed: an open circuit came out as `500` (Spring Cloud
Gateway signals it with an annotated exception, not a `ResponseStatusException`), and an
unreachable JWKS came out as `502 bad gateway` (the key fetch's connection error looked like the
backend's). A third came from the live run: a malformed token was reported as "unknown issuer"
because a keyword match on "iss" hit "M**iss**ing dot delimiter".

## Cost

k6 `load` at 100 req/s for 1 min, same laptop, direct vs through the gateway (see
[load-testing.md](load-testing.md)):

| Operation | direct p50 / p95 / p99 (ms) | via gateway p50 / p95 / p99 (ms) |
|---|---|---|
| getProduct | 0.93 / 2.03 / 4.41 | 1.54 / 3.96 / 10 |
| listProducts | 1.69 / 3.48 / 5.73 | 2.32 / 4.95 / 9.48 |
| patchProduct | 1.45 / 3.08 / 5.02 | 1.97 / 4.48 / 15 |
| placeOrder | 3.26 / 6.84 / 8.95 | 3.57 / 7.93 / 15 |

About +0.5 ms at the median and +1–2 ms at p95 for one extra hop plus signature verification;
0 errors either way. `smoke`, `races` and `ratelimit` pass through the gateway unchanged (the
limiter still lets through exactly 120 requests).

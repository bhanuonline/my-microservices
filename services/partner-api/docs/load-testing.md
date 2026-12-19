# Load testing (k6)

Load tests answer three questions that functional tests can't:

1. **Do we meet our latency and error objectives at expected traffic?** (`load`)
2. **Where does it break, and how?** (`stress`, `spike`, `soak`)
3. **Do the guarantees hold under real concurrency?** (`ratelimit`, `races`): one Idempotency-Key
   gives one order, one ETag gives one winning write, and the limiter lets through what the plan allows and no more.

Everything lives in [`load/`](../load/):

| File | Purpose |
|---|---|
| `partner-api.js` | the k6 script: setup (test data), traffic mix, correctness scenarios, summary |
| `lib/scenarios.js` | scenario catalogue: executors + thresholds (the SLOs) |
| `lib/api.js` | one function per API call, each tagged `op=<operation>` |
| `lib/config.js` | settings (`BASE_URL`, `RATE`, `DURATION`, `PRODUCTS`, `TOKENS_FILE`) and the SLO table |
| `lib/summary.js` | per-operation Markdown table → stdout + `results/<scenario>-latest.md`; raw JSON → `results/<scenario>-<run>.json` |
| `tools/MintTokens.java` | load-test stand-in for the auth server: throw-away RSA key, JWKS, one token per load partner |
| `config/application-load.yml` | rate-limit plans for the load partners; tracing sampling off (no Zipkin locally) |
| `run-local.sh` | build, mint, serve the JWKS, start the service, run a scenario, stop everything |

## Running

```bash
brew install k6                       # or https://grafana.com/docs/k6/latest/set-up/install-k6/
cd services/partner-api/load
./run-local.sh smoke                  # every operation once: does the script fit this build?
RATE=50 DURATION=2m ./run-local.sh load
```

Against an already running environment, mint (or fetch) tokens yourself and call k6 directly:

```bash
k6 run -e BASE_URL=https://staging.api.example.com -e TOKENS_FILE=/abs/path/tokens.json \
       -e SCENARIO=load -e RATE=50 -e DURATION=10m partner-api.js
```

`TOKENS_FILE` must be absolute (k6 resolves `open()` relative to the script file). The file maps
partner → token: `{"partner-load": "...", "partner-load-throttled": "..."}`.

### Security stays on

Load tests use **real** JWT validation: `MintTokens` signs tokens with a throw-away key whose public
half the service fetches from a JWKS URL (`AUTH_JWKS_URI`), exactly as it does from the auth server.
There is no "disable auth for load tests" switch to forget in production. Rate limiting stays on
too. The load partners just get their own plans (`config/application-load.yml`, which is not packaged in the jar).

## Scenarios

| Scenario | Executor | What it does | Passes when |
|---|---|---|---|
| `smoke` | 1 VU × 3 iterations | every operation, including a conditional GET (304) | all checks pass, no unexpected status |
| `load` | constant arrival rate `RATE`/s for `DURATION` | the traffic mix below | per-operation SLOs, < 1 % errors, > 99 % checks, no dropped iterations |
| `stress` | ramping arrival: `RATE` → 2× → 4× → 8×, 1 min ramp + 1 min hold each | find the knee | read the table: it is *expected* to break eventually |
| `spike` | `RATE` → 6× in 10 s, hold 30 s, back | sudden burst and recovery | SLOs ×3, no errors, < 100 dropped |
| `soak` | `RATE`/2 for `DURATION` (default 30 min) | slow leaks: heap, threads, connections, table growth | SLOs hold at the end as at the start |
| `ratelimit` | 5/s for 60 s by a 60/min partner | limiter correctness under load | ≤ 125 allowed (burst 60 + 60), ≥ 150 rejected, every 429 has `Retry-After` and `GEN-429-001`, every response has `RateLimit-Policy` |
| `races` | 5 VUs × 10 iterations, `http.batch` of 10 parallel requests | 10 × same Idempotency-Key, 10 × same If-Match | one order per key (others: replay or `409 GEN-409-003`); exactly one PATCH wins, others `412 GEN-412-001` |

### Why arrival rate, not VUs

The throughput scenarios use **arrival-rate** executors (an *open* model): k6 starts `RATE`
iterations per second whatever the latency, like real independent clients. With a fixed number of
looping VUs (a *closed* model), a slower server automatically receives fewer requests, which
hides exactly the degradation being measured. If k6 can't start an iteration on time it counts a
`dropped_iteration`: a sign the system (or the load generator) didn't keep up.

### Traffic mix (`load`, `stress`, `spike`, `soak`)

| Share | Operation | Notes |
|---|---|---|
| 50 % | `GET /v2/products/{id}` | half conditional (`If-None-Match` from a per-VU ETag cache → 304) |
| 15 % | `GET /v2/products` | 2 cursor pages of 20 |
| 10 % | read + `PATCH /v2/products/{id}` | `If-Match`; a 412 is re-read and retried once, like a real client (`patch_conflicts` counter) |
| 10 % | `POST /v1/orders` | fresh `Idempotency-Key` each time |
| 10 % | `GET /v1/orders/{id}` | |
| 5 % | `GET /v1/products/{id}` | the deprecated endpoint, measured separately (and counted by `partner_api_deprecated_requests_total`) |

`setup()` creates `PRODUCTS` products (default 50, stock 1,000,000) and 5 orders owned by
`partner-load`, so runs never depend on or disturb seed data.

## SLOs (thresholds)

Latency budgets are **per operation** (`http_req_duration{op:...}`): one global p95 lets fast
reads hide a slow write. A broken threshold makes `k6 run` exit non-zero (usable as a CI gate).

| Operation | p95 | p99 |
|---|---:|---:|
| getProduct, getOrder, getProductV1 | 150 ms | 400 ms |
| listProducts, patchProduct | 300 ms | 800 ms |
| placeOrder | 500 ms | 1200 ms |

Plus: `http_req_failed` < 1 % (statuses a call expects, e.g. 304, 412, 429, are declared per
request and don't count), `checks` > 99 %, `dropped_iterations` < 10.

Every request carries `X-Request-Id`, so a slow outlier in k6 can be found in the service's JSON
logs and traces; the Grafana dashboard (Phase 8) shows the server-side view of the same run, by
`operation` and `partner="partner-load"`.

## Baseline (2026-12-19, this laptop)

Service and k6 on the **same** Apple-silicon laptop, in-memory H2, one instance, Redis off.
These numbers show the method and catch regressions between runs of the same setup; they are
**not** production capacity. For that, run against MySQL with the load generator on another machine.

| Scenario | Requests | Throughput | Errors | Result |
|---|---:|---:|---:|---|
| `smoke` | 35 | – | 0 | all checks pass |
| `load` 50/s × 2 min | 7,568 | 63 req/s | 0 % | all SLOs met; p99 ≤ 9.4 ms for every operation |
| `stress` 100 → 800/s | 183,819 | 510 req/s avg | 0 % | no knee; p99 ≤ 6.5 ms |
| `stress` 300 → 2,400/s | 551,872 | 1,533 req/s avg | 0 % | **knee at the top step (~3,000 req/s)**: p99 2–6 ms → 31–40 ms, max 368 ms, 474 dropped iterations (k6 shares the CPU) |
| `spike` 100 → 600/s | 42,525 | 304 req/s | 0 % | no degradation, no drops |
| `soak` 50/s × 5 min | 18,812 | 63 req/s | 0 % | SLOs held throughout; old-gen heap 71 → 74 MB, threads 47–48, no pending DB connections (5 min shows the method; a real soak runs hours) |
| `ratelimit` | 308 | 5/s | 0 % | allowed **120** (= burst 60 + 60 × 1/s, exact), rejected 181, all well-formed |
| `races` | 1,066 | – | 0 % | 0 double orders, 0 lost updates |

### What the load tests found (and what was fixed)

1. **Same race, two answers.** Ten parallel PATCHes with one ETag: losers that failed the If-Match
   check got `412`, but losers that passed the check and then lost at commit (JPA optimistic
   lock) got `409 GEN-409-001`. Clients (and the SDKs) treat 412 as "re-read and retry", so the
   answer depended on timing. **Fix:** an optimistic-lock failure on a request that carried
   `If-Match` is now `412 GEN-412-001` (RFC 9110 treats check-and-write as one step); only
   unconditional writes still get `409 GEN-409-001`. Regression test: `ConcurrentPatchTest` (12
   parallel writers; fails without the fix with `{200=1, 409=9, 412=2}`).
2. **ERROR logs for correct behaviour.** Parallel requests with one Idempotency-Key are resolved by
   the database's unique index (→ `409 GEN-409-003`, as designed), but Hibernate logged each
   collision at ERROR first: 214 ERROR lines in one short run, which would trip log-based alerts in
   production. **Fix:** `SqlExceptionHelper` is silenced in `logback-spring.xml`; our own handlers
   still log unhandled integrity violations (WARN) and other failures (ERROR). After: 0 ERROR lines.
3. **Not bugs (test design lessons):** a PATCH that sets the value already stored is a no-op and
   legitimately returns 200 with the unchanged ETag, so race tests need distinct values. And placing
   orders changes product stock (and so the ETag), so a race on a product must not share it with
   order traffic.

## Through the gateway

`GATEWAY=1 ./run-local.sh <scenarios>` also starts partner-gateway (:8100) with
`config/gateway-load.yml` and points k6 at it. That config raises the edge flood limits: one k6
process is one IP and one partner sending more than any real partner, and the run should
measure the gateway's overhead, not its throttling (edge throttling has its own tests). Overhead
measured at 100 req/s: about +0.5 ms p50, +1–2 ms p95; see [gateway.md](gateway.md#cost).

## Reading a run

* **p50 fine, p99 bad**: queueing (thread pool, DB connection pool `hikaricp_connections_pending`)
  or GC pauses: compare with `jvm_gc_pause_seconds` on the dashboard.
* **Errors appear before latency rises**: a limit is being hit: rate limiter (429), pool timeouts,
  `413/400` caps.
* **`dropped_iterations` > 0**: the arrival rate wasn't sustained. Check the load generator's CPU
  before blaming the service (here k6 and the service share one machine).
* **Soak drift**: heap after GC, live threads, Hikari connections, `idempotency_record` row count
  (cleaned after 24 h): any that only goes up is a leak.

## CI

`smoke` is cheap enough to run on every change (≈ 1 s after start-up). The longer scenarios
belong in a scheduled job against a production-like environment, comparing
`results/<scenario>-<run>.json` with the previous run rather than with fixed numbers only.

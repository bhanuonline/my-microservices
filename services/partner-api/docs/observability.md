# Observability

Goal: when a partner says "it's slow" or "we didn't get the webhook", answer with data, in
minutes: which operation, which error code, which trace, which delivery.

partner-api plugs into the repo's existing stack (`observability/` at the repo root):
Prometheus scrapes it, Grafana shows the **Partner API** dashboard and evaluates the alert
rules, Zipkin stores traces, and Loki holds the JSON logs, linking each `traceId` to Zipkin.

```
partner ──► partner-api ──/actuator/prometheus (Basic, role METRICS)──► Prometheus ──► Grafana (dashboard + alerts)
                │  └─ spans (Brave) ─────────────────────────────────► Zipkin  ◄──┐
                └──── JSON logs (stdout: traceId, spanId, requestId) ─► Loki ─────┘ traceId link
```

## Metrics

### HTTP: `http_server_requests_seconds_*`

Spring's standard request timer, plus three tags from `PartnerRequestObservationConvention`:

| Tag | Example | Why |
|---|---|---|
| `operation` | `getProduct` | the OpenAPI operationId: same name as the contract, SDKs and docs |
| `partner` | `partner-acme` | the verified `client_id` (set by `RateLimitFilter` after the JWT is validated) |
| `errorCode` | `PRD-404-001` | the problem code: *which* error, not only "4xx" (`none` on success) |
| `apiVersion` | `v1`, `v2`, `internal` | operationIds repeat across versions (`getProduct`); migration progress per version |

Also `application=partner-api`, so the shared **Microservices RED** dashboard shows the
service with no change.

**Cardinality.** Every tag comes from a bounded set (operations, partners, the error
catalogue). Ids never become tags: the test checks that no UUID appears in any series. If the
number of partners ever makes the series count a problem, set
`partner-api.observability.partner-tag=false`.

**Buckets.** The latency uses SLO buckets (50 ms, 100 ms, 250 ms, 500 ms, 1 s, 2.5 s, 5 s)
instead of a full percentile histogram: 8 buckets per series, and the 1 s SLO threshold is exact.

### Business and background work

HTTP metrics can't see jobs or webhooks: they run outside any request.

| Metric | Type | Labels | Meaning |
|---|---|---|---|
| `partner_api_jobs_active` | gauge | `status` | QUEUED / RUNNING jobs |
| `partner_api_job_queue_wait_seconds` | timer | `type` | submission → start |
| `partner_api_job_run_seconds` | timer (observation) | `type`, `outcome` | succeeded / failed / cancelled / crashed |
| `partner_api_webhook_delivery_seconds` | timer (observation) | `event`, `partner`, `outcome` | one attempt: success, client_error, server_error, gone, redirect, network_error, blocked |
| `partner_api_webhook_delivery_lag_seconds` | timer | `event` | event recorded → partner's 2xx, retries included |
| `partner_api_webhook_pending` | gauge | | deliveries waiting |
| `partner_api_webhook_oldest_pending_age_seconds` | gauge | | the backlog alarm |
| `partner_api_webhook_disabled_total` | counter | `reason` | circuit breaker trips (`gone`, `failures`) |
| `partner_api_idempotency_replays_total` | counter | `partner` | retries answered from the store |

| `partner_api_deprecated_requests_total` | counter | `operation`, `partner`, `outcome` | calls to deprecated endpoints: `served`, `brownout`, `retired`. Who still has to migrate |
| `partner_api_redis_degraded` | gauge | | 1 while Redis is down and local fallbacks are used ([redis.md](redis.md)) |
| `partner_api_redis_errors_total` | counter | `op` | failed Redis calls (`ratelimit`, `cache`) |
| `partner_api_product_cache_requests_total` | counter | `result` | product cache `hit` / `miss` |

Plus the standard JVM, Hikari pool, Tomcat and process metrics.

### Scrape endpoint security

`/actuator/prometheus` is on the Basic-auth chain and needs the **METRICS** role (user
`prometheus`). Metrics expose partner names and traffic volumes, so they are never public.
Operators (`OPS`) are refused too: they don't need it. Partner tokens never reach it. The
other actuator endpoints stay unexposed (404, like any unknown path).

| Environment | Credential |
|---|---|
| dev | `prometheus` / `prometheus-password` (the hash is in `application.yml`) |
| prod | `PROMETHEUS_PASSWORD_HASH` (`{bcrypt}…`). With the prod profile, the app refuses to start on the dev hash (`ProductionReadinessCheck`). |

## Tracing

Micrometer Tracing with Brave, exported to Zipkin, the same as the other services.

* **Requests**: one span per request, tagged `operation` and `partner`.
* **Jobs**: the span `job order_report` (tag `job.id`). It is a root span, because the job runs
  long after the request that created it. Search Zipkin by `job.id`.
* **Webhook deliveries**: the span `webhook delivery` (tags `event.id`, `attempt`, `partner`,
  `outcome`), one per attempt.
* **SQL**: `datasource-micrometer` adds connection and query spans under whichever span is
  active, so a slow trace shows which query took the time.
* **Trace context is not sent to partners**: webhook requests carry no `traceparent`. Internal
  trace ids stay internal. Partners quote the `X-Request-Id` / problem `traceId`, which every
  log line also carries.

| Property | Default | |
|---|---|---|
| `TRACING_ENABLED` | `false` | stack convention: docker-compose turns it on |
| `TRACING_SAMPLING_PROBABILITY` | `1.0` | lower it in production (for example 0.1) |
| `ZIPKIN_ENDPOINT` | `http://localhost:9411/api/v2/spans` | |

## Logs

`logback-spring.xml` uses the same format as common-lib's `logback-observability.xml`:

* **default**: one JSON object per line (Logstash encoder), with `service`, `traceId`, `spanId`
  and `requestId`. Loki's derived field `"traceId":"(\w+)"` turns the trace id into a Zipkin link.
* **`local` profile**: readable text, `[traceId,spanId] [req=requestId]`.

`requestId` is what partners see (the `X-Request-Id` header and the problem `traceId`).
`traceId` is the distributed trace. A support ticket that quotes a requestId leads to the log
line, and from there to the trace.

## Dashboard

`observability/grafana/dashboards/partner-api.json` (Grafana → **Partner API**). It has a
`partner` variable (multi-select), and four rows:

1. Requests: req/s by partner, 5xx ratio, the 1 s latency SLO, p95 by operation, top error
   codes, 429 by partner, idempotent replays.
2. Jobs: queue depth, wait time p95, outcomes.
3. Webhooks: success ratio, outcomes by partner, backlog and oldest age, delivery lag p95,
   auto-disabled subscriptions.
4. API versions: requests by version, and deprecated calls by partner (migration tracking).
5. Redis: degraded state, errors, product cache hit ratio.
6. Resources: the DB pool and the heap.

## Alerts

`observability/grafana/provisioning/alerting/partner-api-alerts.yml`. Notifications go through
the repo's default notification policy.

SLOs: **availability 99.9%** (no 5xx) and **latency: 99% of requests within 1 s**.

| Alert | Severity | Fires when |
|---|---|---|
| Error budget fast burn | critical | 5xx ratio above 14.4 × 0.1% over both 1 h and 5 m (the 30-day budget would be gone in about 2 days) |
| Error budget slow burn | warning | above 6 × 0.1% over both 6 h and 30 m |
| Latency SLO at risk | warning | the share of requests over 1 s is above 14.4 × 1% over both 1 h and 5 m |
| Webhook backlog growing | warning | the oldest pending delivery is older than 15 min, for 10 min |
| Webhook auto-disabled | info | a subscription was disabled in the last 15 min |
| Job queue not draining | critical | jobs are queued but none has finished in 10 min |
| Running without Redis | warning | Redis unavailable for 5 min: rate limits are per instance, reads skip the cache |
| Partner heavily rate-limited | info | a single partner gets more than 1 rejected request/s for 15 min |

The burn-rate alerts are multi-window (Google SRE workbook): both windows must agree. A short
blip doesn't page; an outage pages within minutes. A minimum-traffic clause stops one failed
request at 3 a.m. from paging.

### Alerts: runbook {#alerts}

* **Burn rate**: in the dashboard, check *Top error codes*, then the logs (filter by
  `errorCode`), then follow the `traceId` to Zipkin. Check for a recent deploy.
* **Latency**: *p95 by operation* shows the operation. In Zipkin, the SQL spans show where the
  time goes. Check the DB pool panel for pending connections.
* **Webhook backlog**: if the delivery outcomes don't move, the dispatcher isn't running (is the
  poller enabled?). If one partner fails, it's their endpoint: retries are working as designed.
* **Jobs stuck**: check the poller and executor, and look for `Recovered stale jobs` in the logs.

## Keeping it honest

`ObservabilityIntegrationTest` generates real traffic (requests, a replay, a report job,
webhooks to a 200 and a 410 receiver), then:

* reads the dashboard JSON and the alert YAML, and checks that **every metric and every label
  they query exists in a real scrape**. A renamed metric or tag fails the build instead of
  silently emptying a panel or silencing an alert.
* checks the tags (and that no ids leak into them), the scrape security, and the spans of
  requests, jobs, deliveries and SQL.

## Run it

```bash
docker compose up -d prometheus grafana zipkin loki promtail     # from the repo root
cd services/partner-api && TRACING_ENABLED=true mvn spring-boot:run
# Grafana http://localhost:3000 → "Partner API"; Prometheus target "partner-api" (host.docker.internal:8110)
curl -u prometheus:prometheus-password localhost:8110/actuator/prometheus | grep partner_api_
```

# Redis: shared rate limits and the product cache

Phase 9 makes partner-api correct with **more than one instance**. The one piece of state that
lived in memory was the rate-limit buckets. With N instances behind a load balancer, each
allowed the full plan: N× the limit. Redis now holds that state, and also serves product reads
as a cache.

| | Redis off (`REDIS_ENABLED=false`, the dev default) | Redis on (the prod default) |
|---|---|---|
| Rate-limit buckets | in memory: exact for 1 instance | in Redis: one bucket per partner, shared by every instance |
| `GET /v1/products/{id}` | database | Redis first, then the database |
| Redis down | n/a | **fail open, locally**: in-memory buckets, reads from the database |

## What stays in the database, and why

| State | Where | Why |
|---|---|---|
| Idempotency keys | **database** | The key and the order it protects are written in the **same transaction**: either both exist or neither does. In Redis, a crash between the order commit and the key write would let a retry place the order twice. The database is already shared by every instance, so it gives nothing up. |
| Job queue, webhook outbox | database | Same reason: an event is recorded atomically with the change that causes it (the transactional outbox). Instances claim work with a conditional UPDATE. |
| Rate-limit buckets | **Redis** | Short-lived, high-frequency counters with no business value after a minute. A database write on every request would be the wrong trade. |
| Product read cache | **Redis** | Shared, so a write on instance A is never answered stale by instance B. |

Rule of thumb: Redis holds what can be lost or rebuilt. Anything that must be atomic with a
business write stays in the database.

## Rate limiting in Redis

`RedisTokenBucketStore` runs one Lua script per request:

```
HMGET bucket tokens ts  →  refill for the elapsed time  →  take `cost` if available  →  HSET  →  PEXPIRE
```

* **Atomic**: the script runs as one unit, so there's no read-modify-write race between
  instances. The test sends 100 concurrent requests through 2 instances at capacity 20, and
  exactly 20 pass.
* **One round trip** per request.
* **Redis time**: the script uses `TIME` from Redis, so clock skew between instances can't mint
  tokens.
* **Self-cleaning**: a bucket expires once it would be full again, so idle partners cost nothing.
* **Same contract**: the `RateLimit`, `RateLimit-Policy` and `Retry-After` headers are built by
  the same code for both stores. A test checks that both give identical decisions.

Key: `partner-api:rl:{clientId}`.

## The product cache

Read-through on `GET /v1/products/{id}`. An entry is `v|<version>|<ownerId>|<json>`, under the
key `partner-api:product:{id}`.

**The race it prevents.** Reader A misses and loads version 4. Writer B commits version 5 and
invalidates. A then stores version 4. With a plain delete, the cache now serves the old
product until the TTL.

* B writes a **tombstone** `t|5` after commit, instead of deleting the key.
* Every write to the cache is **version-guarded**: a Lua script refuses a version older than
  the one the key holds. A's version 4 is rejected. The next reader stores version 5.

**Every write path invalidates.** A JPA entity listener on `Product` (`@PostUpdate`,
`@PostRemove`) does it after commit, so the product API, stock changes from orders and CSV
imports are all covered. The one native SQL update (ops *restore*) evicts explicitly.

**After commit, never before.** If the cache were invalidated inside the transaction, a reader
could re-cache the old row before the commit.

**Ownership** is checked on every hit: another partner gets 404, never the cached product.
Deleted products are never cached. The ETag and 304 behave exactly as before, because the
version is stored with the body.

**The TTL (5 min)** is only a safety net, for an invalidation lost while Redis was down.

## When Redis is down

`RedisGuard` is a small circuit breaker:

1. The first failed call (timeout 200 ms) opens the circuit for `fallback-cooldown` (10 s).
2. While it is open, Redis isn't called at all, so requests don't pay a timeout each.
   * Rate limits use the in-memory buckets: looser (per instance), **never unlimited**.
   * Reads go to the database. Writes are unaffected.
3. After the cooldown, one request probes Redis, and success closes the circuit.

Boot's Redis health check is switched off on purpose. Redis being down must not make the
instance unready, because the API still works. The signal is the metric
`partner_api_redis_degraded` and the alert **"Partner API running without Redis"**.

## Configuration

| Property | Env | Default |
|---|---|---|
| `partner-api.redis.enabled` | `REDIS_ENABLED` | `false` (dev); `true` in the `prod` profile |
| `spring.data.redis.host` / `port` / `password` | `REDIS_HOST` / `REDIS_PORT` / `REDIS_PASSWORD` | `localhost` / `6379` / none |
| `spring.data.redis.timeout` | | `200ms` |
| `partner-api.redis.fallback-cooldown` | | `PT10S` |
| `partner-api.redis.product-cache` / `product-cache-ttl` | | `true` / `PT5M` |
| `partner-api.redis.key-prefix` | | `partner-api:` |

Run locally with the repo's Redis: `docker compose up -d redis`, then
`REDIS_ENABLED=true mvn spring-boot:run`.

## Metrics

| Metric | |
|---|---|
| `partner_api_redis_degraded` | 1 while the fallback is in use |
| `partner_api_redis_errors_total{op}` | `ratelimit`, `cache` |
| `partner_api_product_cache_requests_total{result}` | `hit`, `miss` |

These are on the **Partner API** dashboard (the "Redis" row).

## Tests

| Test | Redis | Covers |
|---|---|---|
| `RedisTokenBucketStoreTest` | jedis-mock (in-process, with a controllable clock) | shared budget across 2 instances, identical results to the in-memory store, TTL, atomicity under concurrency, outage → fallback → recovery |
| `ProductCacheIntegrationTest` | jedis-mock, full app | hit proven by changing the row behind the app's back, invalidation by the API, orders, delete and restore; ownership on a hit; the stale write-back race; Redis stopping mid-test |
| `RealRedisIntegrationTest` | Redis 7 via Testcontainers | both Lua scripts on real Redis (skipped without Docker) |

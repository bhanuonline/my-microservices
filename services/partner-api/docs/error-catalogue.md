# Error catalogue

Every error response has this shape:

```json
{
  "type": "https://api.example.com/problems/validation-failed",
  "title": "Validation failed",
  "status": 422,
  "detail": "2 field(s) failed validation",
  "instance": "/v1/products",
  "errorCode": "GEN-422-001",
  "traceId": "6c4f8c7e-2b1a-4e4b-9f53-9a1f0d1b2c3d",
  "timestamp": "2026-12-16T10:15:30Z",
  "errors": [ { "field": "price.amount", "message": "must have at most 2 decimal place(s) for INR" } ]
}
```

Codes have the format `<DOMAIN>-<status>-<seq>`. **Codes are never renamed or reused.** The source of truth is `ErrorCode.java`.

| errorCode | Status | type slug | When | Client action |
|---|---|---|---|---|
| GEN-400-001 | 400 | malformed-request | Body is not JSON, a member has the wrong type, or a merge patch is not an object | Fix the payload |
| GEN-400-002 | 400 | unknown-field | Body contains a member the API doesn't define | Remove it (check spelling) |
| GEN-400-003 | 400 | invalid-parameter | A query, path or header value is invalid (size > 100, bad UUID, unknown sort field, unknown `fields` member, minPrice > maxPrice) | Fix the parameter named in `errors[].field` |
| GEN-400-004 | 400 | read-only-field | A PATCH tries to change `id`, `sku`, `createdAt` or `updatedAt` | Don't send it |
| GEN-400-005 | 400 | idempotency-key-required | `POST /v1/orders` or `/v1/orders/batch` sent without `Idempotency-Key` | Generate a UUID per logical operation |
| GEN-400-006 | 400 | idempotency-key-invalid | Key is longer than 255 chars or contains non-visible-ASCII characters | Use a UUID |
| GEN-400-007 | 400 | invalid-cursor | `cursor` is malformed, forged, or was issued for different filters | Restart from the first page |
| GEN-404-001 | 404 | route-not-found | No endpoint at this path | Check the URL and version |
| GEN-405-001 | 405 | method-not-allowed | Method is not supported on this path (see the `Allow` header) | Use an allowed method |
| GEN-406-001 | 406 | not-acceptable | `Accept` excludes `application/json` | Accept JSON |
| GEN-409-001 | 409 | concurrent-modification | Two writes raced inside the server (unconditional writes only: a conditional write that loses the race gets 412 GEN-412-001, like any other stale If-Match) | Re-fetch, re-apply, retry |
| GEN-409-002 | 409 | data-conflict | Unexpected uniqueness conflict | Re-fetch, then retry or contact support |
| GEN-409-003 | 409 | idempotency-in-progress | A request with the same key is still running | Retry the **same** request after `Retry-After` |
| GEN-410-001 | 410 | endpoint-retired | A deprecated endpoint after its sunset date, or during an announced brownout | Move to the replacement named in `detail` and the `Link` header |
| GEN-413-001 | 413 | payload-too-large | Upload over 5 MB | Split the file |
| GEN-412-001 | 412 | precondition-failed | `If-Match` is stale | Re-fetch (new ETag), re-apply, retry |
| GEN-415-001 | 415 | unsupported-media-type | Wrong `Content-Type` (PATCH needs `application/merge-patch+json`) | Fix the header |
| GEN-422-001 | 422 | validation-failed | One or more members break constraints; see `errors[]` | Fix each listed field |
| GEN-422-002 | 422 | idempotency-key-reused | The key was already used with a **different** request body | Use a new key for a new operation |
| GEN-428-001 | 428 | precondition-required | PUT, PATCH or DELETE sent without `If-Match` | GET first and send its ETag |
| SEC-401-001 | 401 | authentication-required | No credentials sent | Send `Authorization: Bearer <token>` (or Basic on /internal) |
| SEC-401-002 | 401 | invalid-token | Token malformed, expired, wrongly signed, wrong `iss`/`aud`, or not a client-credentials token | Fetch a new token, then retry once |
| SEC-401-003 | 401 | invalid-credentials | Wrong Basic username or password | Fix credentials; don't loop |
| SEC-403-001 | 403 | insufficient-scope | Token lacks the operation's scope | Request a token with that scope; ask for it to be granted |
| SEC-403-002 | 403 | access-denied | Operator lacks the role | Use an account with the role |
| SEC-503-001 | 503 | authentication-unavailable | The auth-server's keys can't be fetched | Retry after `Retry-After`; keep the token |
| GEN-500-001 | 500 | internal-error | Bug or outage. No details are exposed. | Retry later; quote `traceId` to support |
| GEN-502-001 | 502 | bad-gateway | *Gateway:* the API could not be reached or answered invalidly | Retry after `Retry-After` (1 s); a write may not have happened: retry it with the same `Idempotency-Key` |
| GEN-503-001 | 503 | service-unavailable | *Gateway:* the API is failing and the circuit breaker is open; the request was not attempted | Retry after `Retry-After` (10 s) |
| GEN-504-001 | 504 | gateway-timeout | *Gateway:* the API did not answer in time. The request **may still complete** | Check (GET) before repeating a write, or repeat it with the same `Idempotency-Key` |
| PRD-404-001 | 404 | product-not-found | Product id is unknown, deleted, or **belongs to another partner** | Don't retry |
| PRD-409-001 | 409 | duplicate-sku | SKU is (or was ever) in use by your account | Use a new SKU |
| PRD-422-001 | 422 | invalid-status-transition | Illegal status change (e.g. out of DISCONTINUED), or a create not in DRAFT/ACTIVE | See the transition diagram below |
| PRD-422-002 | 422 | active-requires-stock | Status is ACTIVE while `stockQuantity` = 0 | Use OUT_OF_STOCK, or add stock |
| ORD-404-001 | 404 | order-not-found | Order id is unknown or **belongs to another partner** | Don't retry |
| ORD-409-001 | 409 | invalid-order-state | The action isn't allowed in the order's current status (see `links` for allowed actions) | Re-fetch the order |
| ORD-422-001 | 422 | insufficient-stock | A line asks for more than is in stock; `errors[].field` = `items[i].quantity` | Lower the quantity |
| ORD-422-002 | 422 | product-not-orderable | A product isn't ACTIVE | Remove the line |
| ORD-422-003 | 422 | unknown-product | A product doesn't exist or isn't yours | Fix `items[i].productId` |
| ORD-422-004 | 422 | mixed-currency | Products are priced in different currencies | Split into one order per currency |
| ORD-422-005 | 422 | duplicate-order-line | A product appears on more than one line | Merge the lines |
| JOB-404-001 | 404 | job-not-found | Unknown id, another partner's job, or a job of another type (an import id under `/v1/reports`) | Don't retry |
| JOB-409-001 | 409 | job-result-not-ready | File requested while the job is QUEUED/RUNNING (or it FAILED/was CANCELLED) | Poll the job until SUCCEEDED |
| JOB-410-001 | 410 | job-result-expired | Result deleted after its retention period (24 h) | Submit the job again |
| JOB-422-001 | 422 | invalid-export-window | `createdFrom`/`createdTo` missing, inverted, or too wide (31 days streaming, 366 days reports) | Narrow the window, or use `POST /v1/reports` |
| JOB-429-001 | 429 | too-many-active-jobs | Already 3 jobs queued/running | Retry after `Retry-After`, or cancel a job |
| JOB-500-001 | 500 | job-interrupted | *(in a job's `error`)* the job crashed on every attempt | Submit it again; contact support if it repeats |
| IMP-422-001 | 422 | invalid-csv-header | Missing required, unknown or duplicate columns; listed in `errors[]` | Fix the header row |
| IMP-422-002 | 422 | invalid-file | Empty, not UTF-8 text, or not parseable CSV (`detail` names the line) | Export as "CSV UTF-8" |
| IMP-422-003 | 422 | too-many-rows | More than 10,000 data rows | Split the file |
| GEN-429-001 | 429 | rate-limited | The partner's request budget is used up (see `RateLimit` headers) | Wait `Retry-After` seconds; spread requests out |
| WHK-404-001 | 404 | webhook-not-found | Unknown webhook id or another partner's | Don't retry |
| WHK-404-002 | 404 | delivery-not-found | Unknown delivery, or older than 7 days (purged) | Don't retry |
| WHK-409-001 | 409 | webhook-disabled | Ping on a DISABLED webhook | `PATCH {"enabled":true}` first |
| WHK-409-002 | 409 | delivery-in-progress | Redeliver while the delivery is being sent | Retry in a few seconds |
| WHK-422-001 | 422 | invalid-webhook-url | Not https, has credentials/fragment, or resolves to a private/loopback/link-local address | Use a public https endpoint |
| WHK-422-002 | 422 | too-many-webhooks | Already 10 webhooks | Delete one, or subscribe one endpoint to more events |

Order errors list **every** offending line in `errors[]`, so a client can fix them all in one round trip.

## Order status transitions

```
PLACED ──ship──► SHIPPED ──deliver──► DELIVERED
  │
  └──cancel──► CANCELLED   (stock is returned)
```

## Product status transitions

```
DRAFT ──► ACTIVE ◄──► OUT_OF_STOCK
  │         │              │
  └─────────┴──────────────┴──► DISCONTINUED   (terminal)
```

## Retry guidance

| Retry? | Codes |
|---|---|
| Never, without changing the request | all 400, 404, 405, 406, 415, 422 |
| After re-fetching the resource | GEN-409-001, 412, ORD-409-001 |
| Same request, same `Idempotency-Key`, after `Retry-After` | GEN-409-003 |
| Same `Idempotency-Key` once the cause is fixed (failures aren't stored) | ORD-422-001 |
| After adding the header | 428 |
| After getting a new token (once) | SEC-401-002 |
| With exponential backoff | 500, 502, 503 (incl. SEC-503-001, GEN-503-001), 504, 429 (GEN-429-001, JOB-429-001; honour `Retry-After`). For 502/504 on a write, retry only with the same `Idempotency-Key` |

## Who answers

Calls go through **partner-gateway** (Phase 13) before reaching the API. The gateway answers some
requests itself, with the **same codes** where the meaning is the same: `SEC-401-001/002` (token
missing or invalid), `SEC-503-001` (keys unavailable), `GEN-404-001` (no such endpoint),
`GEN-413-001` (declared body too large), `GEN-429-001` (edge flood protection). Only
`GEN-502-001`, `GEN-503-001` and `GEN-504-001` come from the gateway alone. Every problem, from
either layer, carries the request's `X-Request-Id` as `traceId`. See [gateway.md](gateway.md).

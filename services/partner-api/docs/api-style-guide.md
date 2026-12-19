# Partner API style guide

These are the rules every endpoint follows. Each rule names the code that enforces it, so you can check the implementation.

## 1. URIs

| Rule | Example |
|---|---|
| Plural nouns, no verbs | `/v1/products`, not `/v1/getProducts` |
| Identify by opaque public id (UUID), never the DB key | `/v1/products/0b6c1d3e-…` |
| Max two levels of nesting | `/v1/orders/{id}/items` |
| Actions that are not CRUD become sub-resources | `POST /v1/orders/{id}/cancel` (Phase 3) |
| Query parameters for filtering, sorting and paging only | `?status=ACTIVE&sort=-price&page=1` |
| kebab-case for multi-word paths, camelCase for parameters | `/v1/webhook-subscriptions?createdFrom=` |

## 2. Versioning

* The major version goes in the path: `/v1`. Breaking changes ship as `/v2` side by side, in a new `api.v2` package.
  * **A new major version contains only what changed.** v2 has products; orders, reports and webhooks stay at v1 and
    `GET /v2` links them there. Copying unchanged endpoints would double the surface for nothing.
  * **Versions are representations, not data.** A v2 controller adapts its shapes onto the same services and rows
    (`ProductsV2`). Ids and ETags are shared, so partners migrate one call at a time with no data migration.
  * Each version has its own OpenAPI document (`public-v1`, `public-v2`), approved contract and SDK. Schema names stay
    neutral (`Product`, not `ProductV2`).
* **Non-breaking** changes stay in v1: new optional request members, new response members, new endpoints, new error codes.
* **Breaking** changes: removing or renaming a member, changing a type, making an optional member required, or changing semantics.
* Clients must therefore **ignore unknown response members**. The server, by contrast, rejects unknown request members (see §5).
* **Deprecation** (`@ApiDeprecated(since, sunset, link)` on a handler) adds to every response:
  `Deprecation: @<epoch>` (RFC 9745), `Sunset: <HTTP-date>` (RFC 8594) and `Link: <migration notes>; rel="deprecation"`,
  and marks the OpenAPI operation `deprecated: true` (with a documented `410`). The sunset is at least **6 months**
  after `since` (a test enforces it); from the sunset the endpoint answers `410 GEN-410-001`, before its handler runs.
  **Brownouts** (`partner-api.deprecation.brownouts`) make deprecated endpoints answer `410` during announced windows
  before the sunset, so late migrators find out on a planned day, not on sunset day. Calls are counted per partner
  (`partner_api_deprecated_requests_total`). Partners are e-mailed at `since`, before each brownout, and 30 days
  before the sunset.
* Compatibility is **enforced**, not just documented: the build diffs the generated document against the approved contract and fails on breaking changes; compatible ones need explicit approval and land in `contract/CHANGELOG.md` (see [api-contract.md](api-contract.md)).
* The API inventory is the OpenAPI document itself: `SecuredEndpointsTest` fails the build for any undocumented or
  unsecured `/v1` handler, so nothing ships without appearing in it.

## 3. Methods and status codes

| Method | Safe | Idempotent | Success | Notes |
|---|---|---|---|---|
| GET | ✔ | ✔ | 200, 304 | never changes state |
| POST (create) | ✘ | ✘* | 201 + `Location` + `ETag` | *made safe to retry with `Idempotency-Key` (§10) |
| POST (action) | ✘ | ✘ | 200 + `ETag` | state transitions: `/v1/orders/{id}/cancel` (§11) |
| POST (batch) | ✘ | ✘* | 207 Multi-Status | per-item results (§12) |
| PUT | ✘ | ✔ | 200 + `ETag` | full replace; `If-Match` required |
| PATCH | ✘ | ✘ | 200 + `ETag` | `application/merge-patch+json`; `If-Match` required |
| DELETE | ✘ | ✔ | 204 | soft delete; `If-Match` required |
| POST (async) | ✘ | ✘ | 202 + `Location` of the status monitor + `Retry-After` | §13 |

Error statuses: see the [error catalogue](error-catalogue.md). Use **400** when the request is syntactically wrong (bad JSON, unknown field, bad parameter) and **422** when it is well-formed but semantically invalid (field constraints, business rules).

## 4. Headers

| Header | Direction | Purpose |
|---|---|---|
| `Authorization` | → | `Bearer <jwt>` on `/v1/**`, `Basic` on `/internal/**` ([security](security.md)) |
| `WWW-Authenticate` | ← | Challenge on 401/403 (RFC 6750 `invalid_token` / `insufficient_scope`) |
| `Retry-After` | ← | On 503, on retryable 409s (`GEN-409-001`, `GEN-409-003`), and on 429 from Phase 5 |
| `Idempotency-Key` | → | Required on order creation; see §10 |
| `Idempotent-Replayed` | ← | `true` when the response is a stored replay |
| `X-Request-Id` | ⇄ | Correlation id. Echoed if safe (`[A-Za-z0-9._-]{8,64}`), otherwise generated. Equals `traceId` in errors. |
| `ETag` | ← | Strong validator = entity version, e.g. `"3"` |
| `If-None-Match` | → | Conditional GET → `304 Not Modified` |
| `If-Match` | → | Required on PUT/PATCH/DELETE → `428` if missing, `412` if stale. Optional on action endpoints (checked when sent). |
| `Location` | ← | URL of the created resource (201) or job status monitor (202) |
| `Content-Disposition` | ← | `attachment; filename="…"` on file downloads and streamed exports |
| `Range` / `Content-Range` / `Accept-Ranges` | ⇄ | Partial downloads of report files (206) |
| `Repr-Digest` | ← | RFC 9530 SHA-256 of the whole report file |
| `Link` | ← | RFC 8288 paging links (`first`, `prev`, `next`, `last`; only `next` for cursor paging) |
| `Cache-Control` | ← | `no-cache` on reads: clients may store them but must revalidate |
| `Allow` | ← | On 405 |

## 5. JSON conventions

* Member names use `camelCase`. Enums use `UPPER_SNAKE_CASE`.
* `null` members are **omitted** from responses. In a merge patch, `null` means "remove".
* Timestamps are ISO-8601 UTC strings: `2026-12-16T10:15:30Z`.
* **Money** is `{"amount": "10.50", "currency": "INR"}`. The amount is a *string*, with at most the currency's minor-unit digits; `10.555 INR` is rejected, never rounded.
* **Unknown request members are rejected** (`GEN-400-002`). This catches typos and blocks mass assignment of `id`, `version`, `deleted` and similar members.
* Server-owned members (`id`, `createdAt`, `updatedAt`) never appear in request DTOs. Entities are never serialised.
* A single resource is returned bare. A collection is always wrapped:

```json
{ "data": [ ... ],
  "page":  { "number": 0, "size": 20, "totalElements": 57, "totalPages": 3 },
  "links": { "self": "...", "first": "...", "next": "...", "last": "..." } }
```

## 6. Querying collections

| Feature | Syntax | Rules |
|---|---|---|
| Paging (offset) | `page=0&size=20` | small, stable collections (products). page is 0-based; size is 1–100, default 20 |
| Paging (cursor) | `limit=20&cursor=…` | large or fast-growing collections (orders); see below |
| Sorting | `sort=-price,name` | allow-listed API field names only; `-` means descending; `id` is always added as a tie-breaker so paging is deterministic |
| Filtering | `status=ACTIVE,DRAFT&category=BOOKS&q=lap` | filters combine with AND; `q` matches literally (LIKE wildcards are escaped) |
| Ranges | `minPrice=10&maxPrice=50&currency=INR` | a price filter requires `currency` |
| Sparse fields | `fields=id,name,price` | top-level members only; `id` is always included |

### Cursor (keyset) pagination

`GET /v1/orders` returns `{ data, page: { limit, hasMore, nextCursor }, links: { self, next } }`. Follow `links.next` until `hasMore` is `false`.

| | Offset (`page`) | Cursor |
|---|---|---|
| Cost of page *n* | Reads and discards *n × size* rows | One index seek, at any depth |
| Rows inserted while paging | Shift pages, so rows get duplicated or skipped | Never duplicated or skipped |
| Totals / jump to page | Yes | No (counting is the expensive part) |

Cursors are opaque (`base64url(payload).HMAC`). The server rejects any cursor that was edited, or that was issued for different filters (`GEN-400-007`).

## 7. Concurrency

Every representation has an `ETag`. Writes must prove the client saw the latest version, which prevents lost updates:

```
GET  /v1/products/{id}               → 200, ETag: "3"
PUT  /v1/products/{id}  If-Match: "3" → 200, ETag: "4"
PUT  /v1/products/{id}  If-Match: "3" → 412 (someone else wrote "4")
```

## 8. Errors

Every error is an RFC 9457 `application/problem+json` body carrying a stable `errorCode`. Clients branch on `errorCode` and never on `detail`. Responses never contain stack traces, SQL, class names or echoed input values.

## 9. Documentation

* Every endpoint has an OpenAPI summary, a description, typed request and response schemas, and every status code it can return. Shared error responses live in `components.responses`.
* Every public class and method has Javadoc, and every package has a `package-info.java`.

## 10. Idempotency-Key

Networks fail after the server commits. A client that times out on `POST /v1/orders` can't tell whether the order exists. Following the IETF *Idempotency-Key* draft:

* Send `Idempotency-Key: <uuid>` once per **logical operation**, and send the same key on every retry of it.
* Same key, same body → the **original** response (status, `Location`, `ETag`, body) plus `Idempotent-Replayed: true`. Nothing runs twice.
* Same key, different body → `422 GEN-422-002`.
* Same key while the first attempt is still running → `409 GEN-409-003` + `Retry-After`.
* Only **successes** are stored. After a `422` (e.g. insufficient stock) the same key can be retried once the cause is fixed.
* Keys are scoped to your partner account and kept for 24 h.

## 11. Actions (state transitions)

Status is read-only. Orders change only through action sub-resources, each with its own body and rules:

```
POST /v1/orders/{id}/cancel   {"reason": "..."}                PLACED  → CANCELLED
POST /v1/orders/{id}/ship     {"carrier": "...", "trackingNumber": "..."}  PLACED → SHIPPED
POST /v1/orders/{id}/deliver                                    SHIPPED → DELIVERED
```

An action not allowed in the current state gets `409 ORD-409-001`. Each order's `links` lists exactly the actions allowed now, so clients can drive the workflow without hard-coding it.

## 12. Batch operations

`POST /v1/orders/batch` (1–50 items) always answers **207 Multi-Status** when the envelope is valid:

```json
{ "summary": { "total": 3, "succeeded": 2, "failed": 1 },
  "results": [
    { "index": 0, "status": 201, "location": "…", "order": { … } },
    { "index": 1, "status": 422, "error": { "errorCode": "ORD-422-001", "instance": "/v1/orders/batch#/orders/1", … } },
    { "index": 2, "status": 201, "replayed": true, "location": "…", "order": { … } } ] }
```

Items succeed or fail independently. Item *i* is stored under `<Idempotency-Key>#i`, so a client can retry the **whole** batch with the same key: items that already succeeded are replayed (no duplicates), and only the failed ones run again.

## 13. Asynchronous jobs

Work that can outlive an HTTP request (big reports, file imports) uses the *asynchronous request-reply* pattern:

```
POST /v1/reports            → 202 Accepted   Location: /v1/reports/{id}   Retry-After: 2
GET  /v1/reports/{id}       → 200 {status: QUEUED|RUNNING, progress}       Retry-After: 2
GET  /v1/reports/{id}       → 200 {status: SUCCEEDED, links.download, file.digest}
GET  /v1/reports/{id}/file  → 200 text/csv (or 206 for a Range)
DELETE /v1/reports/{id}     → 204 (cancels if active, deletes if finished)
```

* `202` means *accepted*, not done. `Location` points at the **status monitor**, not the result.
* Poll no faster than `Retry-After`. The status is `Cache-Control: no-store`.
* The status completes with `200` and `links.download`, not with `303 See Other`. Many HTTP clients follow a 303 automatically, which would start a large download the caller never asked for.
* Lifecycle: `QUEUED → RUNNING → SUCCEEDED | FAILED`, `CANCELLED` by DELETE, `EXPIRED` once the retention period (24 h) ends (the file then returns `410 Gone`).
* Each partner may have at most 3 active jobs (`429` + `Retry-After`).
* Jobs survive restarts. A job whose worker crashed is retried up to 3 times.

## 14. File uploads

`POST /v1/products/imports` takes `multipart/form-data` with a `file` part (`text/csv`, UTF-8, max 5 MB / 10,000 rows) and optional `dryRun=true`.

* **File-level checks happen before the 202**: size (`413`), declared type and extension (`415`), UTF-8 decoding, CSV syntax with line numbers, header, and row count (`422`). Only row processing is asynchronous.
* **Rows are independent.** Valid rows are created and invalid ones are reported by line in `result.errors` (first 100). Rows use exactly the same validation as `POST /v1/products`.
* The client's file name and `Content-Type` are hints only. Stored files are named by the server.

## 15. Downloads and streaming

| | Report file (`/v1/reports/{id}/file`) | Streaming export (`/v1/orders/export`) |
|---|---|---|
| Size | Any (window ≤ 366 days) | Moderate (window ≤ 31 days) |
| First byte | After the job finishes | Immediately |
| Resumable | Yes: `Range` gives 206 | No |
| Integrity | `Repr-Digest: sha-256=:…:` | Count rows / parse lines |
| Failure | Job is `FAILED` with an error | Connection aborted: the transfer is truncated |
| Formats | CSV | CSV, or NDJSON (`Accept: application/x-ndjson`) |

CSV follows RFC 4180 (CRLF, `"` quoting) in UTF-8. **Cells starting with `= + - @` are prefixed with `'`**, so spreadsheets don't execute partner-supplied text as formulas (CSV injection).

## 16. Webhooks

* **Format**: [Standard Webhooks](https://www.standardwebhooks.com/). `POST` with JSON `{id, type, occurredAt, apiVersion, data.object}` and the headers `webhook-id`, `webhook-timestamp`, `webhook-signature: v1,<base64 HMAC-SHA256(secret, id.timestamp.body)>` (space-separated list during secret rotation). The official SDKs verify it.
* **Event names**: `<resource>.<past-tense verb>` (`order.placed`, `order.shipped`, `job.completed`). The payload is the full resource as the REST API returns it (a "fat" event).
* **Semantics**: at-least-once, unordered. Receivers de-duplicate on `webhook-id` and compare `updatedAt`.
* **Receiver contract**: verify the signature on the **raw** body, answer 2xx within 5 s, and do the work asynchronously. 3xx counts as failure (redirects are not followed); 410 unsubscribes.
* **Retries**: 10 s, 1 m, 5 m, 30 m, 2 h, 6 h, 12 h, 24 h (±20% jitter), then FAILED. Redeliver from the delivery log.
* **Management** is a normal REST resource (`/v1/webhooks`, ETag/If-Match, merge patch); secrets are write-once/read-once.

## 17. Rate limits

```
RateLimit-Policy: "partner";q=600;w=60      quota 600 units per 60 s
RateLimit: "partner";r=597;t=1              597 left; full again in ≤ 1 s
```

Every authenticated `/v1` response carries both headers (IETF `draft-ietf-httpapi-ratelimit-headers`). Most calls cost 1 unit; bulk/report/import/export cost 10. When the budget is used up: `429` + `Retry-After` + GEN-429-001. Clients should pace themselves using `r`, not wait for 429s.


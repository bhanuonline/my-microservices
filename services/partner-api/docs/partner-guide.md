# Partner integration guide

Welcome! This guide takes you from credentials to a production-ready integration with the Partner API. Keep the **OpenAPI document** open alongside it: it is generated from the running code, so it is always exact.

| | Sandbox | Production |
|---|---|---|
| API base | `https://sandbox.api.example.com/v1` | `https://api.example.com/v1` |
| Token endpoint | `https://sandbox.auth.example.com/oauth2/token` | `https://auth.example.com/oauth2/token` |
| OpenAPI | `/v3/api-docs/public-v1`, `/v3/api-docs/public-v2` (products) | same |
| Local dev | `http://localhost:8100/v1` (through partner-gateway; `:8110` is the API itself), token from `http://localhost:8095/oauth2/token` | |

---

## 1. Get access

You receive a **client id** (e.g. `partner-acme`) and a **client secret** through a secure channel. Store the secret in a secret manager, never in source code. Ask for only the scopes you need:

| Scope | Lets you |
|---|---|
| `products.read` / `products.write` | read / manage your catalogue, including CSV imports |
| `orders.read` / `orders.write` | read / place and progress orders, exports |
| `reports.read` | generate and download reports |
| `webhooks.manage` | manage webhook subscriptions and read the delivery log |

## 2. Authenticate (OAuth 2.0 client credentials)

```bash
curl -s -u "$CLIENT_ID:$CLIENT_SECRET" \
  -d grant_type=client_credentials -d "scope=products.read orders.read" \
  https://auth.example.com/oauth2/token
# → {"access_token":"eyJ…","token_type":"Bearer","expires_in":299,"scope":"products.read orders.read"}
```

* Send it on every call: `Authorization: Bearer <access_token>`. Never put it in a URL.
* Tokens live **5 minutes**. Cache the token and fetch a new one shortly before `expires_in` runs out. Don't request a token per call.
* `401` with `SEC-401-002` (expired) → get a new token and retry **once**. `403 SEC-403-001` means the token lacks a scope; retrying won't help.

## 3. Your first call

```bash
curl -s https://api.example.com/v1 -H "Accept: application/json"          # discovery, no token needed
curl -s https://api.example.com/v1/products?limit=5 -H "Authorization: Bearer $TOKEN"
```

You only ever see **your own** data. Another partner's id answers `404`, exactly as if it did not exist.

## 3b. Versions

Products have a **v2** (`/v2/products`): money in integer minor units, cursor paging, and
`PATCH` only. v1 products are deprecated and retired on **2027-06-30**. Everything else is v1
and current. Both versions show the same products with the same ids and ETags, so you can
migrate call by call: [migration guide](migrations/products-v2.md). Deprecated endpoints send
`Deprecation`/`Sunset`/`Link` headers; watch for them.

## 4. Conventions you can rely on

| Topic | Rule |
|---|---|
| Format | JSON (`application/json`), UTF-8; `camelCase` names; timestamps ISO-8601 UTC (`2026-12-16T10:15:30Z`); money is `{"amount":"19.99","currency":"INR"}`, with the amount as a **string** |
| Unknown fields | **Requests:** rejected (`400 GEN-400-002`): typos fail loudly. **Responses:** we add fields over time, so your client must **ignore unknown fields** |
| Ids | Opaque UUIDs. Don't parse them |
| Collections | `{"data":[…], "page":{…}, "links":{…}}`. Products use `page`/`size`; orders use an opaque `cursor`: follow `links.next` until it is absent |
| Updates | `GET` returns an `ETag`. Send it back as `If-Match` on `PATCH`/`DELETE` (required). `412` means someone else changed it, so re-read and re-apply. `PATCH` uses JSON Merge Patch (`application/merge-patch+json`) |
| Tracing | Every response has `X-Request-Id`; errors repeat it as `traceId`. **Quote it when contacting support.** You may send your own `X-Request-Id` (8-64 of `A-Z a-z 0-9 . _ -`) |

## 5. Errors

Every error is `application/problem+json` (RFC 9457) with a stable `errorCode`:

```json
{ "type": "https://api.example.com/problems/insufficient-stock", "title": "Insufficient stock", "status": 422,
  "detail": "1 line(s) cannot be fulfilled", "errorCode": "ORD-422-001", "traceId": "6c4f…",
  "errors": [ { "field": "items[0].quantity", "message": "only 3 in stock" } ] }
```

Branch on `errorCode`, never on `title`/`detail` (wording may change). `errors[]` lists **every** invalid field, so you can fix them all at once. The [error catalogue](error-catalogue.md) lists each code and whether to retry.

**Retry policy:** retry only `429`, `500`, `502`, `503`, `504` and network errors (writes only with the same `Idempotency-Key`), with exponential backoff plus jitter (e.g. 1 s, 2 s, 4 s … up to 60 s), and always honour `Retry-After`. Don't retry other `4xx` unchanged.

**502, 503, 504 from the gateway.** `GEN-502-001` (API unreachable), `GEN-503-001` (API failing;
we're not even trying for a few seconds) and `GEN-504-001` (API too slow) come from the edge
gateway. Honour `Retry-After`. After a **502 or 504 on a write, the write may have happened**:
retry it with the **same** `Idempotency-Key` (you'll get the original result if it did), never
with a new one. The gateway itself only retries reads.

## 6. Placing orders safely: `Idempotency-Key`

Networks fail *after* the server has acted. To retry safely, `POST /v1/orders` **requires** an `Idempotency-Key` header:

```http
POST /v1/orders
Idempotency-Key: 3f1e9b2c-6a3d-4d8e-9b1a-2c7f5e4d1a90
```

* Generate **one UUID per business operation** and keep it with the operation. Reuse it on every retry of *that* operation.
* A retry within 24 h returns the original response, with `Idempotent-Replayed: true`. No second order is created.
* The same key with a different body → `422 GEN-422-002`. A retry while the first request is still running → `409 GEN-409-003` + `Retry-After`.

## 7. Rate limits

Each response tells you where you stand:

```
RateLimit-Policy: "partner";q=600;w=60     your quota: 600 units per 60 s
RateLimit: "partner";r=412;t=18            412 units left; fully refilled within 18 s
```

Most calls cost **1** unit. Bulk and heavy calls (`POST /v1/orders/batch`, `POST /v1/reports`, `POST /v1/products/imports`, `GET /v1/orders/export`) cost **10**. When the quota is used up: `429 GEN-429-001` with `Retry-After`. Pace yourself using `r` rather than waiting for 429s. Need more? Ask: plans are per partner.

## 8. Large data: jobs, imports, exports

* **Reports** (`POST /v1/reports`) and **CSV imports** (`POST /v1/products/imports`) are asynchronous: you get `202 Accepted` + `Location`. Poll that URL (respect `Retry-After`) until `SUCCEEDED`/`FAILED`, or subscribe to the `job.completed` webhook instead. Download the result from `links.file`; it supports `Range` (resume) and `Repr-Digest` (verify the SHA-256). Results are kept 24 h, then `410`.
* **Streaming export** (`GET /v1/orders/export`, CSV or `Accept: application/x-ndjson`) suits windows of up to 31 days.
* At most 3 jobs per partner run at once (`429 JOB-429-001`).
* Import file format: see `http/jobs.http` and the OpenAPI description of `/v1/products/imports`. Validate with `?dryRun=true` first.

## 9. Webhooks

Instead of polling, register an HTTPS endpoint:

```bash
curl -s https://api.example.com/v1/webhooks -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  -d '{"url":"https://hooks.partner.example/partner-api","events":["order.placed","order.shipped","job.completed"]}'
```

The response contains `secret` (`whsec_…`). **It is shown only once**: store it in your secret manager. Then:

1. **Verify every request** before trusting it. Signatures follow [Standard Webhooks](https://www.standardwebhooks.com/), so official libraries exist for most languages. By hand:

   ```
   signed_content = webhook-id + "." + webhook-timestamp + "." + raw_request_body
   expected       = base64( HMAC-SHA256( key = base64decode(secret without "whsec_"), signed_content ) )
   accept if any "v1,<sig>" in webhook-signature (space-separated) equals expected  (constant-time compare)
   reject if |now - webhook-timestamp| > 5 minutes   (replay protection)
   ```

   Java:
   ```java
   byte[] key = Base64.getDecoder().decode(secret.substring("whsec_".length()));
   Mac mac = Mac.getInstance("HmacSHA256");
   mac.init(new SecretKeySpec(key, "HmacSHA256"));
   String expected = "v1," + Base64.getEncoder().encodeToString(
           mac.doFinal((id + "." + timestamp + "." + rawBody).getBytes(StandardCharsets.UTF_8)));
   boolean ok = Arrays.stream(signatureHeader.split(" "))
           .anyMatch(s -> MessageDigest.isEqual(s.getBytes(StandardCharsets.UTF_8), expected.getBytes(StandardCharsets.UTF_8)));
   ```

   Python:
   ```python
   key = base64.b64decode(secret.removeprefix("whsec_"))
   expected = "v1," + base64.b64encode(hmac.new(key, f"{msg_id}.{ts}.{raw_body}".encode(), hashlib.sha256).digest()).decode()
   ok = any(hmac.compare_digest(s, expected) for s in signature_header.split(" "))
   ```

   Use the **raw** body bytes. Re-serialised JSON will not match.
2. **Answer `2xx` within 5 seconds**, then process asynchronously (queue it). Anything else, including redirects, counts as a failure.
3. **De-duplicate on `webhook-id`**: delivery is *at least once*. Events are **not ordered**: compare `data.object.updatedAt` with what you stored, or re-fetch the resource.
4. Failures are retried for ~45 h (10 s, 1 m, 5 m, 30 m, 2 h, 6 h, 12 h, 24 h). After **50 consecutive failures**, or if you answer **410 Gone**, the webhook is disabled. Fix it, then `PATCH {"enabled": true}`: pending events resume.
5. Debug with `POST /v1/webhooks/{id}/ping`, the delivery log `GET /v1/webhooks/{id}/deliveries`, and `…/redeliver`.
6. **Rotate the secret** periodically: `POST /v1/webhooks/{id}/rotate-secret`. For 24 h, both secrets sign every event, so deploy the new one without downtime.

## 10. Versioning and deprecation

* `/v1` only changes **compatibly**: new endpoints, new optional request fields, new response fields, new error codes, new event types. Code for that (ignore unknown fields and events).
* Breaking changes come as `/v2`, side by side, with at least **6 months** of overlap.
* A deprecated endpoint returns `Deprecation`, `Sunset` and `Link: <…>; rel="deprecation"` headers. **Log or alert on them.** After the sunset date it returns `410 Gone`.

## 11. Go-live checklist

- [ ] Client secret and webhook secret stored in a secret manager, not in code or logs
- [ ] Token cached and refreshed before expiry; one retry on `401`
- [ ] Unknown response fields and event types ignored
- [ ] `Idempotency-Key` stored with each order operation and reused on retry
- [ ] Retries only on `429`/`5xx`/network errors, with backoff + jitter and `Retry-After`
- [ ] `If-Match` sent on every update/delete; `412` handled by re-reading
- [ ] Webhook endpoint: HTTPS, signature + timestamp verified on the raw body, de-duplicated, `2xx` within 5 s
- [ ] `X-Request-Id` / `traceId` logged on your side for support requests
- [ ] Alerting on `Deprecation` headers and on webhook auto-disable (check the subscription's `status`)
- [ ] Load test agreed with us **in the sandbox**, within your rate-limit plan

## 12. Support

Email `api-support@example.com` with the **`traceId`**, the time (UTC), the endpoint and your client id. **Never send tokens or secrets.**

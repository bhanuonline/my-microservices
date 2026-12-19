# Security design

## 1. Overview

```
Partner system ──(1) client_credentials──► auth-server :8095  /oauth2/token
       │                                        │  issues RS256 JWT (5 min)
       │                                        │  aud=["partner-api"], client_id, scope
       └──(2) Authorization: Bearer <jwt>──► partner-api :8110
                                                │  verify signature (JWKS, cached)
                                                │  validate exp/nbf, iss, aud, client_id==sub
                                                │  scope check (filter) + @PreAuthorize
                                                └  ownership: every query WHERE owner_id = client_id

Operator / tool ──Authorization: Basic──► partner-api /internal/**   (BCrypt users, roles OPS / OPS_ADMIN)
```

## 2. Filter chains (`SecurityConfig`)

| Order | Paths | Authentication | Authorization | Failure |
|---|---|---|---|---|
| 1 | `/internal/**` | HTTP Basic | `OPS` (read), `OPS_ADMIN` (write) | 401 Basic challenge / 403 |
| 2 | `/v1`, `/v1/**` | OAuth2 JWT bearer | scope per method + path, then `@PreAuthorize`, then ownership | 401 Bearer challenge / 403 `insufficient_scope` / 503 |
| 3 | everything else | – | allow-list: health, info, OpenAPI, Swagger UI; **deny rest** | 404 |

All three chains are **stateless** (no session or cookie), have **CSRF disabled** (there are no ambient credentials to forge), have **no form login or redirects**, and send `nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy: no-referrer` and HSTS.

## 3. Token validation (`PartnerJwtValidators`)

| Check | Blocks |
|---|---|
| RS256 signature from the auth-server's JWKS; only RS256 accepted | forged tokens, `alg=none`, HMAC key confusion |
| `exp` / `nbf` with 30 s skew | expired or replayed-later tokens |
| `iss` = configured issuer | tokens from another IdP |
| `aud` contains `partner-api` | **token substitution**: a token for the admin API replayed here |
| `client_id` present and equal to `sub` | end-user tokens (authorization-code flow); only machine clients |

Keys are fetched lazily and cached, with 2 s connect and 3 s read timeouts. If the key endpoint is unreachable, the API returns **503 `SEC-503-001` + `Retry-After`**, not a 401, so clients don't throw away a good token.

## 4. Authorization layers

1. **Scope at the URL level, in the filter chain.** This runs *before* body parsing, so a caller without `products.write` gets 403. Without it, the caller would get a 422 that reveals the validation rules (covered by a test).
2. **`@PreAuthorize` on every handler.** This is defence in depth, and the OpenAPI document reads the required scope from it. `SecuredEndpointsTest` fails the build if any handler lacks `@PreAuthorize` or an explicit `@PublicEndpoint`.
3. **Ownership (object-level, OWASP API1).** The partner id comes *only* from the token (`@CurrentPartner`). The repository has no unscoped lookup. Another partner's product returns **404, not 403**, so ids can't be probed.

| Scope | Allows |
|---|---|
| `products.read` | `GET`/`HEAD` `/v1/products/**` |
| `products.write` | `POST`/`PUT`/`PATCH`/`DELETE` `/v1/products/**` |
| `orders.read` | `GET`/`HEAD` `/v1/orders/**` |
| `orders.write` | `POST` `/v1/orders/**` (place, batch, actions) |
| `reports.read` | all methods on `/v1/reports/**`: generating a report reads data, so one scope covers it |
| `webhooks.manage` | all of `/v1/webhooks/**`: register, change, rotate secrets, read the delivery log |
| *(products scopes)* | `/v1/products/imports`: upload/cancel needs `products.write`, status needs `products.read` |

Product scopes grant nothing on orders, and order scopes grant nothing on products. Placing an order needs only `orders.write`: it reads product data server-side, and only the caller's own products.

## 5. HTTP Basic (`/internal/**`)

* Users come from configuration and are **hash-only**: startup fails on a `{noop}` password. In shared environments, inject the hashes through `OPS_PASSWORD_HASH` and `OPS_ADMIN_PASSWORD_HASH`.
* A wrong password and an unknown user produce the same response, so usernames can't be enumerated.
* Basic is never accepted on `/v1/**`, and bearer tokens are never accepted on `/internal/**`.
* Still to come: brute-force protection through rate limiting (Phase 5), and network restrictions on `/internal` at the gateway (Phase 6).

## 6. Error responses

| Situation | Status | errorCode | `WWW-Authenticate` |
|---|---|---|---|
| no token | 401 | SEC-401-001 | `Bearer realm="partner-api"` |
| bad, expired or wrong-audience token | 401 | SEC-401-002 | `Bearer …, error="invalid_token"` |
| wrong Basic credentials | 401 | SEC-401-003 | `Basic realm="partner-api-internal"` |
| scope missing | 403 | SEC-403-001 | `Bearer …, error="insufficient_scope"` |
| role missing | 403 | SEC-403-002 | – |
| key server down | 503 | SEC-503-001 | – (`Retry-After: 5`) |

The reason a token was rejected (bad signature, wrong audience, and so on) is logged with the request id but not returned in detail, so the API doesn't act as an oracle for forging tokens.

## 7. Auth-server registration (`infra/auth-server`)

| client_id | secret (dev) | scopes |
|---|---|---|
| `partner-acme` | `acme-secret` | `products.read products.write orders.read orders.write reports.read webhooks.manage` |
| `partner-globex` | `globex-secret` | `products.read orders.read` |

Registered in-memory (the `inmemory` profile) and through `V12__partner_api_clients.sql` (the `jdbc` profile, BCrypt). `PartnerApiTokens` adds `aud=["partner-api"]` and `client_id` to access tokens that carry partner-api scopes.

```bash
TOKEN=$(curl -s -u partner-acme:acme-secret -d grant_type=client_credentials \
  -d "scope=products.read products.write" http://localhost:8095/oauth2/token | jq -r .access_token)
curl -H "Authorization: Bearer $TOKEN" http://localhost:8110/v1/products
```

**Swagger UI:** the auth-server has no CORS configuration, so the browser-side "client credentials" flow in Swagger UI can't reach `/oauth2/token`. Fetch a token with `curl` and paste it under **bearerAuth** instead.

## 8. Files: uploads, storage, exports

| Threat | Control |
|---|---|
| Huge uploads (DoS) | Container limit (5 MB file / 6 MB request, parts over 256 KB spool to disk) **and** an app check, both giving 413; 10,000-row cap; 3 active jobs per partner |
| Path traversal via file name | Stored names are `<job-uuid>.input` / `.result`, re-validated against a pattern and the root dir on every access. The client name is sanitised and only displayed. |
| Disguised binaries | Declared type and extension are checked, but the real gate is **strict UTF-8 decoding** plus CSV parsing (an `.xlsx` renamed to `.csv` fails as IMP-422-002) |
| CSV / formula injection in exports | Text cells starting with `= + - @ \t \r` are prefixed with `'` |
| Cross-partner access to jobs | Lookups filter by partner **and** job type, so 404 everywhere else |
| Half-written or tampered results | Atomic temp-file → move; `Repr-Digest` lets clients verify |
| Data retention | Result files are deleted after 24 h (then 410); job rows after 7 days |

## 9. Webhooks (outbound calls)

| Threat | Control |
|---|---|
| SSRF: a partner registers `http://169.254.169.254/` or an internal host | `UrlGuard`: https only, no userinfo/fragment, and **every resolved address** must be public (loopback, private, link-local, CGNAT, multicast, ULA, v4-mapped are blocked). Checked at registration **and before every send** (DNS can change: rebinding). Redirects are **never followed** |
| Slow-loris receivers tying up workers | 2 s connect / 5 s total timeout, bounded pool (4 threads), only 500 bytes of the response read |
| Forged or replayed events | Standard Webhooks HMAC-SHA256 over `id.timestamp.body`; receivers verify in constant time and reject timestamps older than 5 min |
| Leaked signing secret | Shown once (`Cache-Control: no-store`), rotatable with a 24 h dual-signing overlap |
| Database dump exposes secrets | Secrets stored AES-256-GCM encrypted (`WEBHOOK_ENCRYPTION_KEY`, 32 bytes, base64), the subscription id as AAD so ciphertexts can't be swapped between rows. **Set the key in production; the default is dev-only.** |
| Events for rolled-back changes / lost events | Transactional outbox: the delivery row commits with the business change |
| Hammering a dead endpoint | Backoff with jitter for ~45 h, then FAILED; 50 consecutive failures or a 410 disable the webhook |
| Cross-partner reads | Every lookup is scoped to the token's partner → 404 |

## 10. Rate limiting

A token bucket per partner (`client_id`), checked **after** authentication (so anonymous floods can't drain a partner's budget; those are the gateway's job) and before authorization and the controller. The default is 120 units/minute; plans per partner are set in config. Expensive operations (`POST /v1/reports`, `POST /v1/products/imports`, `POST /v1/orders/batch`, `GET /v1/orders/export`) cost 10. Every response carries `RateLimit-Policy` / `RateLimit` (IETF draft); a rejection is 429 GEN-429-001 with `Retry-After`. With `partner-api.redis.enabled=true` (the default in prod) the buckets live in Redis and every instance shares them. Without Redis they are in memory, **per instance**, so N replicas allow N×. If Redis fails, the API falls back to those per-instance buckets (fail open, never unlimited). See [redis.md](redis.md).

## 11. Request hardening and configuration

See [owasp-api-top10.md](owasp-api-top10.md) for the full mapping. In short:

* **Size limits** (`partner-api.limits`): JSON bodies over 1 MB → 413 (declared lengths are refused before authentication; chunked bodies are counted while being read), nesting over 32 levels or strings over 100,000 characters → 400, headers over 16 KB → 400, 10 s to send the request line and headers (slow-loris).
* **Headers**: API chains add `Content-Security-Policy: default-src 'none'; frame-ancestors 'none'` and `Cross-Origin-Resource-Policy: same-origin`; there's no `Server` banner, and TRACE is refused by the connector.
* **CORS**: none configured on purpose. This is a server-to-server API, so browsers on other origins get no grant.
* **`prod` profile**: `ProductionReadinessCheck` refuses to start while the cursor secret, webhook key or operator passwords are still dev defaults, while the JWT issuer/JWKS URL isn't https, while private webhook targets are allowed, or while Swagger UI is on.

## 12. Testing

`TestTokens` mints **real RS256-signed JWTs**. The test decoder swaps only the key source for a local key and runs the production validators, so every check above is covered end to end: `SecurityIntegrationTest` (27 cases) and `SecuredEndpointsTest`.

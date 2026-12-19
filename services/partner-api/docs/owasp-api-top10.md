# OWASP API Security Top 10 (2023): review

Each risk, how partner-api addresses it, and the test that proves it. Re-run this review whenever a new resource or integration is added.

| # | Risk | Controls | Proven by |
|---|---|---|---|
| **API1** | Broken object-level authorization | The partner id comes **only** from the token (`@CurrentPartner`); every repository lookup is `…AndOwnerId`; other partners' objects return **404** (no probing). Ids are random UUIDs, never sequential. | `SecurityIntegrationTest`, `OrderApiIntegrationTest` (ownership), `JobsApiIntegrationTest`, `WebhooksApiIntegrationTest.webhooksAreScopedAndLimitedPerPartner` |
| **API2** | Broken authentication | RS256-only JWTs (no `alg=none` / HMAC confusion); `iss`, `aud`, `exp`/`nbf` (30 s skew), `client_id == sub`; 5-minute tokens; no tokens in query strings; Basic only on `/internal`, BCrypt, never on `/v1`. | `SecurityIntegrationTest` (27 cases), `HardeningIntegrationTest.tokensAreNeverAcceptedInTheQueryString` |
| **API3** | Broken object-property-level authorization | Explicit request/response DTOs (no entities on the wire); `fail-on-unknown-properties` (no mass assignment of `id`, `version`, `ownerId`…); read-only fields rejected in patches; secrets are write-only and read-once. | `ProductApiIntegrationTest$Update`, `WebhooksApiIntegrationTest.patchAndDeleteFollowTheConcurrencyRules` |
| **API4** | Unrestricted resource consumption | Per-partner token-bucket rate limit with weighted costs (429); body ≤ 1 MB, JSON depth ≤ 32, strings ≤ 100 k, headers ≤ 16 KB, connection timeouts; `limit` ≤ 100, export window ≤ 31 days, upload ≤ 5 MB / 10 k rows, 3 active jobs, 10 webhooks per partner; streaming in 500-row chunks. | `RateLimitIntegrationTest`, `HardeningIntegrationTest`, `JobsApiIntegrationTest` (quota/413) |
| **API5** | Broken function-level authorization | Scopes enforced twice (URL rule before body parsing + `@PreAuthorize`); deny-by-default fallback chain; build fails if any handler lacks `@PreAuthorize`/`@PublicEndpoint`. Operator endpoints sit on a separate chain with roles. | `SecuredEndpointsTest`, `SecurityIntegrationTest` |
| **API6** | Unrestricted access to sensitive business flows | `Idempotency-Key` on order placement (no double orders on retries); row locks against overselling; state machine for order transitions; quotas on expensive flows. | `OrderApiIntegrationTest$Idempotency`, `OrderConcurrencyTest`, `MySqlIntegrationTest.rowLocksPreventOversellingUnderConcurrency` |
| **API7** | Server-side request forgery | Webhook URLs: https only, no credentials, every resolved IP must be public (incl. 169.254.169.254, v4-mapped IPv6), checked at registration **and before each send**; redirects never followed; 2 s/5 s timeouts. | `WebhookUnitTest.urlGuardBlocksSsrfTargets` |
| **API8** | Security misconfiguration | No stack traces or messages in errors; CSP/nosniff/DENY/no-referrer/CORP/HSTS; `no-store` by default; TRACE refused; no CORS; actuator limited to health/info; `prod` refuses dev secrets / http issuer / Swagger UI; Flyway + `ddl-auto=validate`. | `HardeningIntegrationTest`, `ProductionReadinessCheckTest` |
| **API9** | Improper inventory management | One versioned base path; OpenAPI generated from code (it can't drift) with separate public/internal groups; `Deprecation`/`Sunset` headers + `deprecated: true`; the build fails on undocumented handlers. | `DeprecationTest`, `SecuredEndpointsTest` |
| **API10** | Unsafe consumption of APIs | We consume webhook receivers' responses: bounded read (500 bytes), never parsed or followed, treated as untrusted text in the delivery log. JWKS fetched over configured URLs only, with timeouts. CSV uploads strictly validated (UTF-8, RFC 4180, header allow-list); exports neutralise formula injection. | `WebhooksApiIntegrationTest`, `CsvTest`, `JobsApiIntegrationTest$Imports` |

## Known gaps / production checklist

| Item | Why it isn't in the service |
|---|---|
| Rate limits are per instance | With N replicas a partner gets N× the quota. Use the API gateway or a Redis-backed bucket (e.g. Bucket4j + Redis) for a global limit. |
| No WAF / bot protection / IP allow-listing | Belongs at the edge (gateway, CDN). Partners with fixed egress IPs can be allow-listed there. |
| TLS termination and mTLS | At the load balancer. For high-assurance partners, add mTLS-bound tokens (RFC 8705). |
| Secrets come from env vars | Inject them from a vault (Vault, AWS Secrets Manager); rotate `WEBHOOK_ENCRYPTION_KEY` by re-encrypting (the `v1:` prefix leaves room for key versions). |
| Audit log goes to the application log (`AUDIT` logger) | Ship it to an append-only store / SIEM with retention. |
| Dependency scanning | Run OWASP Dependency-Check or Dependabot in CI. |

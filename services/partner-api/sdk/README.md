# Partner API SDKs

Two client SDKs, **Java** and **TypeScript**, built the same way:

| Layer | What | Where it comes from |
|---|---|---|
| Generated | every model and operation of v1 and v2 | openapi-generator 7.10.0, from the **approved** contracts in [`../contract/`](../contract/), at build time, never committed |
| Handwritten | login, retries, request ids, typed errors, ETags, paging, idempotency, deprecation warnings, webhook verification | `sdk/java/src/main/java/com/example/partnerapi/sdk`, `sdk/typescript/src` |

Generating from the approved contract rather than from the running code means the SDK changes only when a
contract change has passed the gate (see [api-contract.md](../docs/api-contract.md)).

## What the handwritten layer does

| Concern | Behaviour |
|---|---|
| Login | OAuth2 client credentials; token cached until 30 s before `expires_in`; on a 401 the token is dropped and the request sent once more with a new one. A static token works too. |
| Request ids | One `X-Request-Id` per call, shared by all its retries; problems carry it back as `traceId`. |
| Retries | 429, 502, 503, 504 and connection failures, honouring `Retry-After` (capped), else exponential backoff with full jitter. **Only** for requests that are safe to repeat: GET/DELETE, conditional writes (`If-Match`: a duplicate fails with 412) and anything with an `Idempotency-Key`. A plain POST is never retried. Default: 3 attempts. |
| Orders | `orders.place(...)` generates an `Idempotency-Key` and reuses it on every retry, so a timeout + retry never places twice. Pass your own key (stored with your record) to stay safe across restarts. |
| Errors | RFC 9457 problems become `ProblemException` / `ProblemError` with `status`, `errorCode`, `traceId`, field `errors`, `retryAfter`. Branch on `errorCode` (`e.is("GEN-412-001")`). |
| ETags | Reads and writes return `Versioned { value, etag }`; updates/deletes take the ETag as `If-Match`. `getIfChanged` does a conditional GET (304 → empty). |
| Merge patch | `ProductPatch` sends only the members you set; setting `description` to `null` sends an explicit `null` (clears it). |
| Paging | `products.list(filter)` / `orders.list(...)` walk the cursor pages lazily (Java `Stream`, TypeScript async iterator). |
| Deprecation | `Deprecation`/`Sunset`/`Link` headers trigger one notice per endpoint (default: a log warning). |
| Webhooks | `WebhookVerifier` / `verifyWebhook`: Standard Webhooks HMAC-SHA256, several signatures during rotation, 5-minute replay window, constant-time compare. Checked against the published reference vector, which the service's signer also produces. |

Products use **v2** (money as integer `amountMinor`); orders use **v1**. Anything else is reachable through the
generated clients, which share the same pipeline: `new WebhooksApi(sdk.v1())` (Java), `new v1.WebhooksApi(sdk.v1Config)` (TypeScript).

## Java (`sdk/java`)

Java 17+, dependencies: Jackson, `java.net.http`, and `httpmime` (multipart uploads in the generated client).

```java
PartnerApi sdk = PartnerApi.builder()
        .baseUrl("https://api.example.com")
        .clientCredentials(URI.create("https://auth.example.com/oauth2/token"), clientId, clientSecret,
                "products.read products.write orders.read orders.write")
        .build();

Versioned<Product> p = sdk.products().get(id);
p = sdk.products().update(id, p.etag(), new ProductPatch().price(new MoneyPatch().amountMinor(119900L)));
sdk.products().list(ProductFilter.all().status("ACTIVE")).forEach(...);

try {
    sdk.orders().place(order);
} catch (ProblemException e) {
    if (e.is("ORD-409-001")) { ... }
    log.warn("failed, traceId {}", e.traceId());
}

new WebhookVerifier(secret).verify(id, timestamp, signature, rawBody);   // throws if invalid
```

Build and test: `cd sdk/java && mvn test` (generates into `target/generated-sources/{v1,v2}`).

Generator settings worth knowing (in `pom.xml`): library `native`, `openApiNullable=true` (so a patch can
send an explicit `null`), `supportUrlQuery=false` (the 7.10 query-string helpers don't compile for enum arrays).

### Contract test (Pact)

`SdkConsumerPactTest` drives the real SDK against Pact's mock server and records
`target/pacts/partner-api-java-sdk-partner-api.json`: v2 get / merge patch with `If-Match` / list,
the 404 problem, and a v1 order with a generated `Idempotency-Key`. A copy lives in the service's
`src/test/resources/pacts/`, where `PartnerApiProviderPactTest` replays it against the real API
(the state `"... with stock, ETag known"` supplies the current ETag for the patch).

When the SDK's expectations change: run the SDK tests, copy the pact into the service, run the
service tests. CI fails if the copy is stale. (With a Pact Broker the copy step becomes a publish.)

## TypeScript (`sdk/typescript`)

Node 18+ (uses global `fetch`), ESM, no runtime dependencies.

```ts
import { PartnerApi, clientCredentials, ProblemError, verifyWebhook } from '@example/partner-api-sdk';

const sdk = new PartnerApi({
  baseUrl: 'https://api.example.com',
  tokens: clientCredentials({ tokenUrl, clientId, clientSecret, scope: 'products.read products.write' }),
});

const { value, etag } = await sdk.products.get(id);
await sdk.products.update(id, etag!, { price: { amountMinor: 119900 }, description: null });
for await (const p of sdk.products.list({ status: ['ACTIVE'] })) console.log(p.sku);

try { await sdk.orders.place(order); }
catch (e) { if (e instanceof ProblemError) console.error(e.errorCode, e.traceId); }

verifyWebhook(secret, req.headers, rawBody);   // throws InvalidSignatureError
```

Build and test: `cd sdk/typescript && npm ci && npm test` (generates into `src/generated`, compiles
to `dist`, runs `node --test`). Generation needs Java and the openapi-generator-cli jar: it is
taken from `OPENAPI_GENERATOR_JAR` or the local Maven repository
(`mvn dependency:get -Dartifact=org.openapitools:openapi-generator-cli:7.10.0`).

The TypeScript SDK has no Pact of its own: it is generated from the same contract and its unit
tests check the same wire behaviour (headers, bodies, retries) as the Java SDK's.

## What generating the SDKs found in the contract

Generating clients is a good review of a contract. It surfaced two problems, both fixed and recorded in
[`contract/CHANGELOG.md`](../contract/CHANGELOG.md), with lint rules so they can't come back:

* **PATCH bodies reused the create/replace schema**, with required members. Typed clients send
  `null` for unset required members, and in a merge patch `null` means *clear*. PATCH now has its
  own all-optional `ProductPatch` schema (rule `patch-optional`).
* **`minimum` on string-typed decimals** (`Money.amount`, `minPrice`, `maxPrice`), which JSON Schema
  ignores and generators warn about. Removed from the documents; still enforced by the server
  (rule `string-bounds`).

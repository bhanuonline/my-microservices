# API contract: how the public API is kept stable

Partners build against the OpenAPI document. Once they do, **every field, status code and operationId is a promise**. Three automated checks keep those promises; all three run in `mvn test` and in CI (`.github/workflows/partner-api-contract.yml`).

```
code ──► generated OpenAPI ──► ① linter (style guide)                 ApiLinter
                        │
                        └──► ② diff vs contract/public-v{1,2}.json    ContractDiff
                                 breaking  → build fails
                                 compatible → build fails until approved (-Dcontract.update=true)
                                              → snapshot + CHANGELOG.md updated, reviewed in the PR

consumer pacts ─────────────► ③ replayed against the real API         Pact (provider verification)
(what partners actually use)
```

| Check | Catches | Doesn't catch |
|---|---|---|
| ① Lint | Inconsistent design: missing scopes, non-problem errors, generated operationIds, PATCH without merge-patch, unbounded page sizes… | Changes over time |
| ② Contract diff | Any change to the *documented* contract, classified breaking/compatible | Behaviour the document doesn't describe |
| ③ Pact | Behaviour a real consumer depends on, even if the document still looks compatible | Fields nobody has recorded a pact for |

## ① Lint rules (`ApiLinter`)

| Rule | Requirement |
|---|---|
| `path-format` | `/v1/…`, lower-case kebab-case segments, `{camelCase}` params, no trailing slash |
| `operation-id` | Explicit, camelCase, unique (`@Operation(operationId = …)`; a reflection test also requires it on every handler). Generated ids like `create_2` change when code moves, and SDK method names change with them |
| `documented` | Summary and tag on every operation |
| `secured` | Every operation except `GET /v1` declares its OAuth2 scope |
| `standard-errors` | 400, 401, 403, 429, 500 documented (400, 500 for public operations) |
| `problem-json` | Every 4xx/5xx is `application/problem+json` |
| `created-location` | 201 documents `Location` |
| `delete-no-content` | DELETE answers 204, never 200 |
| `conditional-write` | PUT/PATCH take `If-Match`; operations taking it document 412; operations documenting 428 mark `If-Match` **required** |
| `patch-merge` | PATCH consumes only `application/merge-patch+json` |
| `request-media` | Request bodies: JSON, merge patch or multipart only |
| `camel-parameters` / `camel-properties` | camelCase query parameters and JSON members |
| `bounded-page-size` | `limit`/`size` have a `maximum` (OWASP API4) |
| `success-schema` | 2xx JSON responses have a schema |

The first run found two real defects, both fixed:
- every operationId was auto-generated;
- five operations returned 428 without `If-Match` while documenting the header as *optional*, so generated clients would have treated it as optional too.

## ② Compatibility rules (`ContractDiff`)

Requests and responses mirror each other, because data flows in opposite directions:

| Change | In a request (client → API) | In a response (API → client) |
|---|---|---|
| Member added | breaking only if **required** | compatible: clients must ignore unknown members |
| Member removed | **breaking**: unknown fields are rejected with 400 | **breaking** |
| Optional → required | **breaking** | compatible |
| Required → optional | compatible | **breaking**: it may now be absent |
| Enum value added | compatible | compatible, but clients must tolerate unknown values |
| Enum value removed | **breaking** | compatible |
| Constraint tightened (maxLength↓, minimum↑, new pattern…) | **breaking** | not checked |
| Type or format changed | **breaking** | **breaking** |

At the operation level these are **breaking**:
- an operation removed
- the `operationId` changed
- a 2xx status or media type removed
- a success header removed (`Location`, `ETag`)
- a new required parameter, header or body
- a new scope requirement
- a component schema removed or renamed

Adding operations, optional parameters or new error responses is compatible. So are documentation-only edits, but they still need approval so they show up in the changelog.

### Day-to-day workflow

```bash
mvn test                                   # fails if the public contract changed
# compatible change? review the listed changes, then approve:
mvn test -Dtest=OpenApiContractTest -Dcontract.update=true
git diff contract/                         # snapshot + CHANGELOG.md entry, part of the PR
```

A **breaking** change can't be approved with `contract.update` alone. Make it compatible (add rather than change), or ship it as `/v2` (style guide §2). The escape hatch, for an API not yet released to partners:

```bash
mvn test -Dtest=OpenApiContractTest -Dcontract.update=true -Dcontract.acceptBreaking="pre-release: rename x"
```

The reason is written into the changelog under "⚠ Breaking".

## ③ Consumer-driven contracts (Pact)

The OpenAPI diff only knows what is documented. Pact records what partners **actually use**:

1. **Consumer** (`AcmeErpConsumerPactTest`, normally in the partner's repo): the partner's client runs against a Pact mock server. Each interaction is recorded with matchers, i.e. the *shape* it needs (`id` is a UUID, `price.amount` is a 2-decimal **string**, 422 carries `errorCode: ORD-422-001`, …), into `target/pacts/acme-erp-partner-api.json`.
2. **Publish**: here, by copying the file to `src/test/resources/pacts/`. In production, publish it to a Pact Broker / PactFlow.
3. **Provider** (`PartnerApiProviderPactTest`):
   - starts the real API and swaps the consumer's dummy token for a real signed JWT;
   - sets up each interaction's **provider state** (e.g. "product … with 1 in stock", or "has a placed order", which injects the new order id into the request path);
   - replays every interaction and checks status, headers and body.

With a broker, CI adds `pact-broker can-i-deploy --pacticipant partner-api --version $GIT_SHA --to-environment production` before each deploy. It answers "does this build satisfy every consumer currently in production?".

| Recorded interaction | Provider state |
|---|---|
| GET a product (id, sku, price as string, stock, `ETag`) | product active with stock |
| Place an order (201, `Location`, `status: PLACED`, total) | product active with stock |
| Order beyond stock → 422 problem `ORD-422-001` | product with 1 in stock |
| GET an order | an order exists (its id injected) |
| No token → 401 + `WWW-Authenticate: Bearer` | none |

## CI

`.github/workflows/partner-api-contract.yml`, on PRs touching `services/partner-api`:
1. runs `mvn test` (all of the above, plus the Testcontainers MySQL suite);
2. uploads the generated OpenAPI document and pacts as build artifacts;
3. runs **oasdiff** between the base branch's approved contract and the PR's: a readable changelog in the job summary, plus a second, independent breaking-change check.

## One contract per major version

`OpenApiContractTest` runs the linter and the gate for every public group, `public-v1` and
`public-v2`, each against its own approved file (`contract/public-v1.json`,
`contract/public-v2.json`). `contract/CHANGELOG.md` records which group each entry belongs to.

* v2 changes never need v1 approval.
* v1 is frozen apart from compatible additions. Deprecating operations is one of them: the gate
  reports it (`deprecated`, `documents response 410`) and it needs approval like any other change.
* The v1 → v2 product changes (money type, removed `PUT`, removed `page`/`size`/`sort`) are
  exactly what the gate rejects as breaking inside a version. That is why they are a new version.
* CI runs oasdiff for each group against the base branch.

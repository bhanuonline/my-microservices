# Migrating products from v1 to v2

| | |
|---|---|
| v2 released, v1 products deprecated | **2026-12-18** |
| Planned brownouts (v1 products answer `410` for one hour) | announced by e-mail at least 2 weeks ahead |
| **v1 products retired** (`410 Gone`, permanently) | **2027-06-30** |

Only the **products** endpoints change. Orders, reports, webhooks and imports stay at v1 and
are not deprecated.

## What stays the same

* **The products themselves.** Same ids, same data, same owner. A product created in v1 is
  readable in v2, and the other way round.
* **ETags.** There is one version counter. An ETag you got from v1 works in a v2 `If-Match`, and
  vice versa.
* Tokens, scopes (`products.read` / `products.write`), rate limits, error format and error codes.

This means you can migrate **one call at a time**, in any order, with no data migration.

## The three changes

### 1. Money is an integer number of minor units

```jsonc
// v1
"price": { "amount": "12.50", "currency": "INR" }
// v2
"price": { "amountMinor": 1250, "currency": "INR" }
```

`amountMinor = amount × 10^digits`, where `digits` is the currency's ISO 4217 minor unit:

| Currency | digits | v1 `amount` | v2 `amountMinor` |
|---|---|---|---|
| INR, USD, EUR | 2 | `"12.50"` | `1250` |
| JPY, KRW | 0 | `"1250"` | `1250` |
| BHD, KWD | 3 | `"1.250"` | `1250` |

Most languages expose `digits`: `Currency.getInstance("INR").getDefaultFractionDigits()` (Java),
`new Intl.NumberFormat('en', {style:'currency', currency:'INR'}).resolvedOptions().maximumFractionDigits` (JS).
The conversion is exact: v1 never stores more decimals than the currency allows.

A v1-shaped `price` sent to v2 is rejected with `400 GEN-400-002` at `price.amount`, so a
half-migrated client fails loudly instead of storing a wrong price.

### 2. Listing uses a cursor

| v1 `GET /v1/products` | v2 `GET /v2/products` |
|---|---|
| `page`, `size` (≤ 100) | `limit` (≤ 100), `cursor` |
| `sort=-price,name` | always newest first |
| `page.totalElements`, `page.totalPages` | `page.hasMore`, `page.nextCursor` |
| `links.next` / `prev` / `first` / `last` | `links.next` |
| `minPrice` / `maxPrice`, `fields` | not available (filter client-side) |
| `status`, `category`, `q`, `currency` | same |

```
GET /v2/products?status=ACTIVE&limit=50
→ { "data": [...], "page": { "limit": 50, "hasMore": true, "nextCursor": "djF8..." }, "links": { "next": "..." } }
GET /v2/products?status=ACTIVE&limit=50&cursor=djF8...
```

Loop until `hasMore` is `false`. Cursors are opaque and signed. They are only valid with the
same filters (`400 GEN-400-007` otherwise), so treat them as tokens: don't build or edit them.

**Why the change:** offset paging got slower the deeper you paged, and it skipped or repeated
products whenever someone created one while you were paging. Keyset paging costs the same on
page 1 and page 10,000, and it never shifts.

### 3. No `PUT`: update with `PATCH`

`PUT /v1/products/{id}` replaced the whole product. Members your client didn't send were
cleared, **including members added to the API after your client was written** (you're required
to ignore unknown members, so you'd never know they existed). v2 only has merge patch:

```http
PATCH /v2/products/{id}
Content-Type: application/merge-patch+json
If-Match: "4"

{ "price": { "amountMinor": 119900 }, "stockQuantity": 40 }
```

Send only what changes. Nested objects merge (`price.currency` is kept), and `null` clears an
optional member. `PUT /v2/...` answers `405`.

## Endpoint map

| v1 | v2 |
|---|---|
| `GET /v1/products` (`searchProducts`) | `GET /v2/products` (`listProducts`) |
| `GET /v1/products/{id}` | `GET /v2/products/{id}` |
| `POST /v1/products` | `POST /v2/products` |
| `PUT /v1/products/{id}` | `PATCH /v2/products/{id}` with every member you want to set |
| `PATCH /v1/products/{id}` | `PATCH /v2/products/{id}` (v2 money shape) |
| `DELETE /v1/products/{id}` | `DELETE /v2/products/{id}` |
| `GET /v1` | `GET /v2` (links unchanged resources at their v1 URL) |

OpenAPI: `/v3/api-docs/public-v2`. Regenerate your SDK from it; the schema names are the
same as in v1 (`Product`, `Money`), but their shapes differ.

## How you'll know you're still on v1

* Every v1 products response carries
  `Deprecation: @1797552000`, `Sunset: Wed, 30 Jun 2027 00:00:00 GMT` and
  `Link: <https://developer.example.com/migrations/products-v2>; rel="deprecation"`.
  Alerting on the `Deprecation` header in your HTTP client finds every remaining call.
* We see your remaining v1 calls per operation, and your account team will contact you.
* During a **brownout**, and permanently after the sunset, v1 products answer:

```json
{ "type": "https://api.example.com/problems/endpoint-retired", "status": 410,
  "errorCode": "GEN-410-001",
  "detail": "This endpoint was retired on 2027-06-30. See https://developer.example.com/migrations/products-v2 for its replacement." }
```

## Checklist

1. Regenerate your client from `public-v2`, or switch the money mapping (`amountMinor` ↔ decimal).
2. Replace page loops with cursor loops. Drop the use of totals and sort.
3. Replace `PUT` with `PATCH` and send only the members that change.
4. Keep `If-Match`: your stored ETags stay valid.
5. Search your logs for `Deprecation` response headers: there should be none.

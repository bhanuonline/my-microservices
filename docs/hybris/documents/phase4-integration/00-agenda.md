# Phase 4 — Integration Layer: OCC REST APIs, OAuth2, Integration API

## Why this phase matters

Every modern SAP Commerce project is **headless or partly headless**:

- A Spartacus / mobile / React frontend talks to Commerce through **OCC REST APIs**
- Every OCC call is protected by **OAuth2** tokens
- ERP (S/4HANA), PIM, OMS, CRM, loyalty and similar systems exchange data through the **Integration API** (OData, Integration Objects, outbound sync and webhooks)

In an interview, these three are usually asked together: *"How does a Spartacus add-to-cart reach the database, how is it secured, and how does the order reach SAP ERP?"* By the end of this phase you should be able to answer that whole chain without gaps.

```
 ┌──────────────┐   OAuth2 token    ┌───────────────────────┐
 │  Spartacus / │ ────────────────▶ │ /authorizationserver  │
 │  Mobile App  │ ◀──── token ───── │  (oauth2 extension)   │
 └──────┬───────┘                   └───────────────────────┘
        │  Bearer token
        ▼
 ┌─────────────────────────────────────────────┐
 │  /occ/v2/{baseSiteId}/...  (OCC, doc 16)    │
 │  Filters → Controller → Facade → Service    │
 └──────────────────────┬──────────────────────┘
                        │ order placed
                        ▼
 ┌─────────────────────────────────────────────┐        ┌──────────────┐
 │ Integration API (doc 18)                    │ ─────▶ │ S/4HANA, OMS │
 │ Outbound sync / Webhooks  (outbound)        │        │ CPI, PIM ... │
 │ /odata2webservices/{IO}   (inbound)         │ ◀───── │              │
 └─────────────────────────────────────────────┘        └──────────────┘
```

---

## Files in this phase

| # | File | Focus |
|---|------|-------|
| 16 | [16-occ-rest-apis.md](16-occ-rest-apis.md) | OCC architecture, request lifecycle, WsDTO, field levels, custom endpoints, errors, caching, testing |
| 16a | [16a-occ-customisation.md](16a-occ-customisation.md) | Every OCC customisation touch point: fields, request DTOs, bean overrides, `@RequestMappingOverride`, mappers, validators, errors, filters, security, caching, Swagger, Spartacus, Spock tests |
| 17 | [17-oauth2-security.md](17-oauth2-security.md) | OAuth2 roles, grant types, client setup, tokens, scopes, ASM, Spartacus login, security config |
| 18 | [18-integration-api.md](18-integration-api.md) | Integration Objects, inbound OData, hooks, outbound, outbound sync, webhooks, monitoring, CPI |

---

## Stepwise agenda (study in this order)

### Part A — OCC REST APIs (doc 16)

| Step | Topic | Outcome |
|------|-------|---------|
| A1 | What OCC is, and headless commerce | Explain OCC in one minute |
| A2 | Extensions: `ycommercewebservices` → `commercewebservices`, OCC extensions (`yocc`) | Know which extension to touch and why |
| A3 | URL anatomy: `/occ/v2/{baseSiteId}/...` | Read any OCC URL |
| A4 | Request lifecycle: Servlet filters → security → controller → facade → DataMapper | Draw the full flow |
| A5 | Context filters: BaseSite, User (`current`/`anonymous`), Cart, Language, Currency | Explain how the session is set per request |
| A6 | Controllers: `BaseController`, annotations, `@Secured`, Swagger annotations | Write a controller from memory |
| A7 | Data and WsDTO: `*-beans.xml`, Data vs WsDTO | Explain why there are two DTO layers |
| A8 | DataMapper (Orika) and the `fields` parameter: BASIC/DEFAULT/FULL, custom field mappings | Control the response shape |
| A9 | Step by step: build a custom endpoint end to end | Hands-on |
| A10 | Extending an OOTB endpoint and adding a field to an OOTB WsDTO | The most common real task |
| A11 | Validation and error handling: `ErrorWsDTO`, exception handlers, validators | Return proper 400/404/409 errors |
| A12 | Pagination, sorting, search queries | Build list endpoints |
| A13 | Caching (`@Cacheable`, `@CacheControl`), CORS, rate limits | Production readiness |
| A14 | The OCC checkout flow (cart → address → delivery → payment → order) | Explain the key interview flow |
| A15 | Swagger/OpenAPI, versioning, testing (integration tests, Postman) | Deliver and test |
| A16 | Interview Q&A | Revise |

### Part B — OAuth2 and security (doc 17)

| Step | Topic | Outcome |
|------|-------|---------|
| B1 | OAuth2 refresher: roles, tokens, scopes | Correct vocabulary |
| B2 | Extensions: `oauth2`, `authorizationserver`; endpoints | Know where tokens come from |
| B3 | `OAuthClientDetails`: every attribute | Configure a client |
| B4 | Grant types in Commerce: password, client_credentials, authorization_code + PKCE, refresh_token | Pick the right grant |
| B5 | Token storage and lifecycle: opaque vs JWT, validity, revoke, cleanup | Answer "where is the token stored?" |
| B6 | How OCC validates a token: resource server filter chain | Draw the flow |
| B7 | Roles and authorities: ROLE_CLIENT, ROLE_TRUSTED_CLIENT, ROLE_CUSTOMERGROUP, ROLE_CUSTOMERMANAGERGROUP | Secure endpoints correctly |
| B8 | Anonymous vs logged-in user, cart merge on login | Explain the Spartacus guest flow |
| B9 | ASM (customer emulation) with a trusted client | Explain the ASM flow |
| B10 | Securing custom endpoints, scopes, method security | Hands-on |
| B11 | Common errors: 401 vs 403, `invalid_grant`, `invalid_token` | Debug quickly |
| B12 | Security best practices and interview Q&A | Revise |

### Part C — Integration API (doc 18)

| Step | Topic | Outcome |
|------|-------|---------|
| C1 | Why the Integration API exists; OCC vs Integration API | Decide which to use |
| C2 | Extensions: `integrationservices`, `odata2services`, `odata2webservices`, `outboundservices`, `outboundsync`, `webhookservices`, backoffice modules | Know the moving parts |
| C3 | The Integration Object model: IO, IO Item, IO Item Attribute, root item, unique keys, `autoCreate` | Model an IO |
| C4 | Build an IO with ImpEx and in the Backoffice Integration UI | Hands-on |
| C5 | Inbound: `$metadata`, POST/PATCH (upsert), GET with `$filter`/`$expand`, `$batch` | Call the API |
| C6 | Localized, classification and virtual attributes | Handle advanced data |
| C7 | Pre-Persist and Post-Persist hooks | Add custom logic on inbound |
| C8 | Inbound security: basic auth vs OAuth, `InboundChannelConfiguration`, access groups | Secure inbound |
| C9 | Outbound: `ConsumedDestination`, credentials, `OutboundServiceFacade` | Push data to an external system |
| C10 | Outbound sync: delta detection, `OutboundChannelConfiguration`, cron job | Push changes automatically |
| C11 | Webhooks: `WebhookConfiguration`, events, filters | Push in near real time |
| C12 | Monitoring and troubleshooting: `InboundRequest`, `OutboundRequest`, payload storage | Debug production issues |
| C13 | Real flows: product import from PIM, order export to S/4 through CPI | Tell a project story |
| C14 | Performance, best practices, interview Q&A | Revise |

---

## Hands-on checklist (do these on a local Commerce instance)

- [ ] Get a `client_credentials` token and call `/occ/v2/electronics/products/search`
- [ ] Get a `password` token and create a cart, add an entry, and place an order through OCC only
- [ ] Call the same product endpoint with `fields=BASIC`, `DEFAULT`, `FULL` and a custom field list
- [ ] Create a custom OCC extension with one GET and one POST endpoint
- [ ] Add a custom attribute to `ProductWsDTO` without touching OOTB code
- [ ] Create an `OAuthClientDetails` with ImpEx and get a token for it
- [ ] Create an inbound IO `InboundProduct`, read `$metadata`, and POST a product
- [ ] Write a `PrePersistHook` and call it through the `Pre-Persist-Hook` header
- [ ] Configure a `ConsumedDestination` to a mock server (e.g. webhook.site) and send an order with `OutboundServiceFacade`
- [ ] Configure a webhook on `ItemSavedEvent` for Order
- [ ] Find the failed request in the `InboundRequest` / `OutboundRequest` monitoring views

---

## The one interview answer to master

> **"Walk me through placing an order from Spartacus until it reaches SAP ERP."**

1. Spartacus requests a token from `/authorizationserver/oauth/token` (password, or authorization code + PKCE) → gets an access token with `ROLE_CUSTOMERGROUP`.
2. It calls `POST /occ/v2/{site}/users/current/carts`, then `/entries`, `/addresses/delivery`, `/deliverymode`, `/paymentdetails`.
3. Each call passes through the Spring Security OAuth2 resource filter (token validated, user put in context), then the BaseSite, User and Cart matching filters (session context set), then the controller (`@Secured`) → facade → service → model.
4. The facade returns `Data` objects; the `DataMapper` maps them to `WsDTO`, filtered by the `fields` parameter.
5. `POST /users/current/orders?cartId=...` → `CommerceCheckoutService.placeOrder` → `OrderModel` saved → the `order-process` business process starts.
6. An action in the order process (or outbound sync / a webhook on the Order IO) calls `OutboundServiceFacade.send(order, "OutboundOrder", "s4Destination")`.
7. The Integration API serializes the order as OData JSON and posts it to CPI / S/4 using the credentials on the `ConsumedDestination`. The result is stored in `OutboundRequest` for monitoring.
8. S/4 sends status updates back through `/odata2webservices/InboundOrderStatus/...` → a Pre-Persist hook updates the order status → the order process continues.

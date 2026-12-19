# Interview Notes

## Q: Explain Hybris architecture

### Answer (about 2 minutes)

SAP Commerce is a **modular, extension-based platform built on Spring**. Each feature is an extension: core, facades, storefront, backoffice. Our custom code lives in our own extensions, listed in `localextensions.xml`. Data is defined in the **type system** (`items.xml`), and the build generates **Model** classes from it.

The code follows a **layered architecture**:
**Controller → Facade → Service → DAO → Model/DB**.

When a request hits the storefront, it first goes through a **chain of servlet filters**. These resolve the CMS site, catalog version, language, currency and session, and Spring Security runs here too. Then the **DispatcherServlet** routes the request to the right **controller** through handler mapping.

The controller only handles the web part. It calls a **Facade**, which is a simplified API for the frontend. The Facade calls **Services**, where the business logic lives. Services use **DAOs** with **FlexibleSearch** to read data, and **ModelService** to save it. Interceptors run on save for validation and defaults, and the platform cache sits in front of the database.

The Facade then uses **Converters and Populators** to turn Models into lightweight **Data objects**, so the UI never touches Models directly.

The controller then resolves a **CMS page**. The page template has slots and components, and each component renders through its own JSP. The HTML goes back to the browser.

Around this core there are **Solr** for search and listing pages, **CronJobs** and **Business Processes** for background work like order processing, **Impex** for data import, and **Backoffice/hMC** for business users. Because of these layers, the same Facades and Services also serve the **OCC REST APIs** for mobile or headless clients.

### Flow to draw on the whiteboard

```
Browser
   │  HTTP request
   ▼
Servlet filter chain  (CMS site, catalog version, language, currency, session, Spring Security)
   │
   ▼
DispatcherServlet  ──▶  handler mapping
   │
   ▼
Controller  (web only; resolves CMS page)
   │
   ▼
Facade  ──▶  Converter + Populators  (Model → Data)
   │
   ▼
Service  (business logic)
   │
   ├──▶ DAO (FlexibleSearch)  ── read
   └──▶ ModelService          ── save  (interceptors: prepare / validate)
   │
   ▼
Cache  ──▶  Database

Side systems:  Solr (search/PLP)  |  CronJobs & Business Processes  |  Impex  |  Backoffice/hMC  |  OCC REST
```

### Points to stress

- Filters run **before** the DispatcherServlet and set up the site/session context
- Converters/Populators are called **in the Facade**; the UI never sees Models
- Models come from `items.xml` (type system)
- Pages are **CMS-driven**: page template → slots → components → component JSPs
- Layers make the same Facades/Services reusable for **OCC REST**

---

## Q: Explain the request flow in OCC

### Answer (about 2 minutes)

OCC (Omni Commerce Connect) is the **REST API layer** of SAP Commerce, served by the `commercewebservices` extension under `/occ/v2/{baseSiteId}/...`. Spartacus, mobile apps and other headless clients use it. The big difference from the JSP storefront is that OCC is **stateless**: every request carries an **OAuth2 token**, and the server rebuilds the context on each call.

Take an add-to-cart example: `POST /occ/v2/electronics/users/current/carts/0001/entries`.

1. **Get a token first.** The client calls `/authorizationserver/oauth/token` (password grant for a logged-in user, client_credentials for a guest) and sends `Authorization: Bearer <token>` on every call.
2. The request reaches Tomcat and the `commercewebservices` web app. **Platform filters** activate the tenant, create a Hybris session for this request, and apply CORS.
3. **Spring Security** reads and validates the Bearer token (expiry, client, scope) and puts the authenticated user in the `SecurityContext`.
4. **Commerce context filters** set up the session from the URL, the way the storefront filters do:
   - `BaseSiteMatchingFilter`: `electronics` → current base site and catalog versions
   - Language/currency filters: from the `lang` and `curr` params
   - `UserMatchingFilter`: `current` = the token user, `anonymous` = guest; another user's id only for trusted clients (ASM)
   - `CartMatchingFilter`: loads cart `0001` (or a GUID for guests, or `current`) and **checks the user owns it**
5. The **DispatcherServlet** routes to the OCC **controller** method. `@Secured` checks the role, the JSON body is converted to a **WsDTO**, and validators run.
6. The controller maps the WsDTO to a Data object with **DataMapper** and calls the **Facade**. From here it's the same as the storefront: **Facade → Service → ModelService/DAO → DB**, with interceptors and Converters/Populators.
7. The Facade returns **Data** (e.g. `CartModificationData`). The controller maps it to a **WsDTO** with DataMapper, applying the **`fields`** param (BASIC / DEFAULT / FULL) so only the requested fields are returned.
8. Jackson writes the **JSON response**. Any exception goes to an `@ExceptionHandler`, which returns an `ErrorListWsDTO` with the right HTTP status.

So OCC reuses the same Facades and Services as the storefront. It only adds **token security, context filters, WsDTOs and the `fields` mapping** on top.

### Flow to draw on the whiteboard

```
Client (Spartacus / mobile)
   │  1. POST /authorizationserver/oauth/token  → access token
   │  2. POST /occ/v2/electronics/users/current/carts/0001/entries
   │     Authorization: Bearer <token>
   ▼
Tomcat → commercewebservices
   │
   ▼
Platform filters  (tenant, Hybris session, CORS)
   │
   ▼
Spring Security  (validate Bearer token → SecurityContext)
   │
   ▼
Commerce context filters
   BaseSite → Language/Currency → User (current/anonymous) → Cart (ownership check)
   │
   ▼
DispatcherServlet → OCC Controller  (@Secured, JSON → WsDTO, validation)
   │  DataMapper: WsDTO → Data
   ▼
Facade → Service → ModelService / DAO → DB
   │  Converter/Populator: Model → Data
   ▼
Controller: DataMapper Data → WsDTO  (applies ?fields=BASIC|DEFAULT|FULL)
   │
   ▼
Jackson → JSON response     (errors → @ExceptionHandler → ErrorListWsDTO)
```

### Points to stress

- OCC is **stateless**: user and cart come from the **token + URL**, not an HTTP session
- **Filters** rebuild the session context on every request, so Facades work unchanged
- **Ownership check** in `CartMatchingFilter`: use `users/current`, never trust a userId in the path
- **Two DTO layers**: Data (internal, from Facade) → WsDTO (public API contract)
- **`fields`** controls the response size, which matters for mobile performance
- Same Facades/Services as the storefront: OCC only adds the REST layer on top
- Details: `phase4-integration/16-occ-rest-apis.md` (section 3) and `17-oauth2-security.md`

---

## Q: Explain the cart and checkout flow

### Answer (about 2–3 minutes)

The cart in Hybris is a **`CartModel`** (it extends `AbstractOrderModel`, same as `OrderModel`) with **`CartEntryModel`** lines. It's linked to the user and the session, and the cart and the order share the same structure, which makes cart-to-order conversion simple.

**1. Cart creation**
The session cart is created **lazily**. Nothing is created until the user first adds a product. Then `CartService.getSessionCart()` uses the `CartFactory` to create a cart for the current user, site, currency and store.

**2. Add to cart**
Controller → **`CartFacade.addToCart(code, qty)`** → **`CommerceCartService.addToCart(CommerceCartParameter)`** → **`CommerceAddToCartStrategy`**. The strategy:
- checks the product is purchasable and **checks stock** (`CommerceStockService`), and the max quantity allowed
- **merges** into an existing entry for the same product, or creates a new entry
- runs **hooks** (`CommerceAddToCartMethodHook`, before and after), which are the standard extension point
- then **recalculates the cart**

It returns a **`CommerceCartModification`** with a status (`success`, `lowStock`, `noStock`, `maxOrderQuantityExceeded`…), which the UI shows as a message.

**3. Cart calculation**
**`CommerceCartCalculationStrategy`** → **`CalculationService`** calculates:
- the base price for each entry (Europe1 price rows: `PriceRow` by user/price group, currency, quantity)
- discounts and **taxes**
- the **delivery cost** (from the delivery mode / zone) and payment cost
- **promotions**: the **rule engine** (Drools) evaluates promotion rules and applies the discount actions, and the totals are recalculated

At the end the cart is marked `calculated = true`. Any change (quantity, address, delivery mode, voucher) triggers a recalculation.

**4. Login and cart merge**
When an anonymous user logs in, the **anonymous cart is merged** with the user's saved cart (`CommerceCartService.mergeCarts` / restore cart, called from the login success handler), so nothing they added is lost.

**5. Checkout steps** (Accelerator: a checkout step flow with step validators; facade: `AcceleratorCheckoutFacade` / `CheckoutFacade`)
1. **Delivery address**: `setDeliveryAddress()` saves it on the cart (and recalculates for taxes)
2. **Delivery mode**: `setDeliveryMode()`, choosing from modes valid for the address zone; the cart is recalculated
3. **Payment**: card details go to the **payment provider** (hosted page or tokenization, so the card number never touches Hybris); Hybris stores a **`PaymentInfoModel`** with the token
4. **Review / summary**: show totals, terms and conditions checkbox
5. **Place order**

**6. Place order**
`CheckoutFacade.placeOrder()`:
- **Validates** the cart: calculated, stock still available, address, delivery mode and payment set (`CommerceCartValidationStrategy`)
- **Authorizes the payment** (`authorizePayment`) with the payment provider, creating a `PaymentTransaction` entry
- **`CommerceCheckoutService.placeOrder()`** → **`CommercePlaceOrderStrategy`**:
  - recalculates if needed
  - **`OrderService.createOrderFromCart()`** clones the cart into an **`OrderModel`** with a new order code and status `CREATED`
  - runs **`CommercePlaceOrderMethodHook`** (before/after), e.g. to copy custom fields
  - **submits the order** → publishes `SubmitOrderEvent`
- Removes the cart from the session; the user gets a fresh cart next time
- Returns `OrderData` → the **order confirmation page**

**7. After the order: order fulfilment business process**
`SubmitOrderEvent` starts the **order process** (`order-process.xml`, a Business Process). Typical actions: check order → fraud check → **take payment (capture)** → reserve stock / **sourcing** → split into **consignments** (per warehouse) → send to warehouse/ERP → send **confirmation email** → wait for shipping events → order completed. Each action returns a transition (OK/NOK), and wait nodes pause for external events.

**OCC / Spartacus version**: same services and facades, called through REST:
`POST /users/current/carts` → `POST .../carts/{id}/entries` → `PUT .../addresses/delivery` → `PUT .../deliverymode` → `POST .../paymentdetails` → `POST /users/current/orders?cartId={id}`.

### Flow to draw on the whiteboard

```
ADD TO CART
Controller → CartFacade.addToCart
   → CommerceCartService.addToCart
       → CommerceAddToCartStrategy  (purchasable? stock? max qty? merge entry?)
           → hooks (CommerceAddToCartMethodHook)
       → CommerceCartCalculationStrategy
           → CalculationService  (price rows, taxes, delivery cost)
           → Promotion rule engine (Drools) → discounts → recalc totals
   ← CommerceCartModification (success / lowStock / noStock ...)

CHECKOUT
Delivery address → Delivery mode → Payment (token from PSP → PaymentInfo) → Review
      (each step updates the cart and recalculates)

PLACE ORDER
CheckoutFacade.placeOrder
   → validate cart (calculated, stock, address, delivery, payment)
   → authorizePayment (PSP) → PaymentTransaction
   → CommerceCheckoutService.placeOrder
       → CommercePlaceOrderStrategy
           → OrderService.createOrderFromCart  (clone Cart → Order, status CREATED)
           → CommercePlaceOrderMethodHook
           → submitOrder → SubmitOrderEvent
   → remove session cart → OrderData → confirmation page

FULFILMENT  (order-process.xml business process)
check order → fraud check → capture payment → sourcing → consignments
   → send to warehouse/ERP → confirmation email → wait for shipment → completed
```

### Points to stress

- **Cart and Order share `AbstractOrderModel`**, so place order is basically a **clone** of the cart
- **Session cart is created lazily**, and the anonymous cart is **merged on login**
- **Calculation** = price rows + taxes + delivery + **promotions (rule engine)**, re-run on every cart change
- Customize with **hooks** (`CommerceAddToCartMethodHook`, `CommercePlaceOrderMethodHook`) and by overriding **strategies** through Spring aliases, not by changing OOTB code
- **Payment**: tokenized by the PSP; **authorize** at place order, **capture** later in the order process
- After place order, everything is **asynchronous** in the **order business process**
- Same flow behind **OCC** for Spartacus/mobile
- Details: `phase3-commerce/11-cart-and-checkout.md`, `14-order-management.md`, `15-pricing.md`, `business-process/`

---

## Q: Explain the promotion flow

### Answer (about 2–3 minutes)

Since 6.0, promotions in Hybris run on the **Promotion Engine**, which is built on the **Rule Engine** (Drools). The older **legacy promotions** (Jalo-based `AbstractPromotion` types) are deprecated. The flow has two halves: **creating and publishing a rule** (business side), and **evaluating it on the cart** (runtime).

**Part 1: Create and publish (Backoffice)**

1. A business user goes to **Backoffice → Marketing → Promotion Rules** and creates a **`PromotionSourceRule`**, usually from a **template** (`PromotionSourceRuleTemplate`).
2. They build the rule from **conditions** (IF) and **actions** (THEN) in a drag-and-drop builder:
   - Conditions: cart total ≥ 100, qualifying products/categories, customer group, coupon code entered…
   - Actions: % or fixed discount on cart/entry, free gift, free delivery, fixed price, "spend X more" message…
3. They set **priority**, **rule group** (decides stacking and exclusivity), **max allowed runs**, **start/end dates**, and the **website/promotion group** (which site it applies to). It's saved with status **UNPUBLISHED**.
4. **Publish**: the rule is **compiled**:
   - Source rule (conditions/actions saved as JSON) → **Rule Compiler** → **intermediate representation** (RuleIr) using the condition/action **translators**
   - RuleIr → **DRL** (Drools Rule Language) → saved as a **`DroolsRuleModel`**
   - All rules of the module are built into a **KIE module / KieBase** and deployed (hot-swapped) into the rule engine
   - Status becomes **PUBLISHED**. No server restart or code deploy needed.

**Part 2: Evaluate on the cart (runtime)**

5. Any cart change (add to cart, quantity change, voucher, delivery mode) → **cart calculation** (`CommerceCartCalculationStrategy`) → **`PromotionsService.updatePromotions()`**, which uses the **`PromotionEngineService`**.
6. **Build facts**: the cart is converted into **RAOs** (Rule Aware Objects): `CartRAO`, `OrderEntryRAO`, `ProductRAO`, `CategoryRAO`, `UserRAO`, coupon RAOs… using RAO **populators/providers**. RAOs are lightweight copies of the data, so Drools never touches the Models.
7. **Fire rules**: the RAOs are inserted into a **Drools session** for the `promotions-engine` context. Drools matches every published rule's conditions against the facts, respecting **priority**, **rule groups** (exclusive vs stackable) and **max runs**.
8. **Actions** run on the RAOs: a fired rule calls a **`RuleExecutableAction`** (e.g. `RuleOrderPercentageDiscountRAOAction`), which creates result RAOs (`DiscountRAO`, `FreeProductRAO`…) and updates the cart RAO totals.
9. **Apply results to the cart**: **action strategies** (e.g. `DefaultOrderAdjustTotalActionStrategy`, `DefaultOrderEntryAdjustActionStrategy`) turn the results into real data:
   - **`PromotionResultModel`** + **`RuleBasedPromotionActionModel`**s are saved on the cart
   - Discounts are added as **`DiscountValue`s** on the cart or entries (free gift = a new entry)
   - **CalculationService** recalculates the totals
10. **Show it**: fired promotions and **potential promotions** ("spend 20 more to get free delivery") are converted to `PromotionResultData` and shown on the cart/checkout page (or returned through OCC as `appliedOrderPromotions`, `potentialOrderPromotions`…).

**Coupons**: the customer enters a code → `CouponFacade`/`VoucherFacade` applies it to the cart → the coupon becomes a fact (**qualifying coupons** condition) → the rule fires. At **place order** the coupon is **redeemed** (`CouponRedemption`), so single-use coupons can't be reused.

**Place order**: the cart is cloned into the order with its promotion results. Promotions are normally not re-evaluated on the order unless it's recalculated (e.g. returns/cancellations in OMS).

**Customization**:
- **Custom condition**: `RuleConditionDefinition` (Impex, with parameters) + a **condition translator** (`RuleConditionTranslator`) that writes it into RuleIr, plus a new RAO/populator if new data is needed
- **Custom action**: `RuleActionDefinition` + a **`RuleExecutableAction`** (changes the RAOs) + an **action strategy** (persists the result to the cart, e.g. loyalty points or cashback)
- Expose it to business users with a **template** in Backoffice

### Flow to draw on the whiteboard

```
CREATE & PUBLISH  (Backoffice, business user)
PromotionSourceRule  (template, conditions = IF, actions = THEN,
                      priority, rule group, max runs, dates, website)
   │  status UNPUBLISHED
   ▼  Publish
Rule Compiler:  conditions/actions (JSON) → translators → RuleIr → DRL
   → DroolsRuleModel → KIE module / KieBase deployed (hot swap)   status PUBLISHED

EVALUATE  (every cart calculation)
Cart change → CommerceCartCalculationStrategy
   → PromotionsService.updatePromotions → PromotionEngineService
       1. Build facts:  Cart → RAOs (CartRAO, OrderEntryRAO, ProductRAO, UserRAO, coupons)
       2. Drools session (promotions-engine context): match rules
              (priority, rule groups: exclusive/stackable, max runs)
       3. RuleExecutableAction → result RAOs (DiscountRAO, FreeProductRAO ...)
       4. Action strategies → PromotionResultModel + DiscountValue on cart/entries
   → CalculationService recalculates totals
   → UI / OCC: applied promotions + potential promotions ("spend X more")

COUPON:  apply code → coupon fact → rule fires → redeemed at place order
```

### Points to stress

- **Two halves**: **publish time** (compile source rule → Drools rules) and **runtime** (cart → RAOs → Drools → actions → cart)
- **Business users** create and publish promotions in **Backoffice**, with **no code deploy**
- **RAOs** decouple the rule engine from Models
- **Rule groups + priority + max runs** control stacking and conflicts
- Evaluated on **every cart calculation**, so heavy custom conditions hurt cart performance
- **Coupons** are just a condition; redeemed at place order
- **Extend** with custom condition/action definitions + translator + executable action + action strategy
- Legacy promotions (`AbstractPromotion`) are deprecated; the rule engine is the standard since 6.0
- Details: `phase3-commerce/13-promotions-and-vouchers.md`, `promotion/promotion-complete-flow.html`, `promotion/promotion-customisation-guide.html`

---

## Q: Explain the Solr search flow

### Answer (about 2–3 minutes)

SAP Commerce uses **Solr** for text search, category listing pages (PLP), **facets**, **sorting**, **autocomplete** and spellcheck. The key point: **listing and search results are read from the Solr index, not from the database.** That's why PLPs are fast, and also why "I changed the product but the listing still shows the old value" is almost always an indexing issue.

The flow has two halves: **indexing** (DB → Solr) and **searching** (Solr → page).

**Part 1: Configuration** (`solrfacetsearch`, usually set up with Impex)

- **`SolrFacetSearchConfig`** (e.g. `electronicsIndex`): links the Solr server config, the index config, the catalog versions (**Online**), languages and currencies
- **`SolrIndexedType`** (Product): which item type is indexed, plus the **indexer queries** (full / update / delete FlexibleSearch)
- **`SolrIndexedProperty`**: each field in the index (name, price, brand, category…): its type, localized/currency, **facet** settings, range sets, and the **value resolver** that produces its value
- **Sorts** and **query templates** (which fields free text searches and their boosts)

**Part 2: Indexing (DB → Solr)**

1. A **CronJob** (`SolrIndexerCronJob`) runs an operation:
   - **FULL**: nightly, re-indexes everything
   - **UPDATE**: every few minutes, items changed since `?lastIndexTime`
   - **DELETE**: removes items returned by the delete query
   - **PARTIAL_UPDATE**: updates only some fields (e.g. stock/price), called from code
2. **`IndexerService`** → **`IndexerStrategy`** runs the indexer query → gets product PKs → splits them into **batches** on worker threads.
3. For each batch, **`IndexerBatchStrategy`** loads the models, and for each indexed property the **value resolver** (`ValueResolver`, or the older `FieldValueProvider`) adds the field values: per language, per currency, categories, prices, stock…
4. It builds **`SolrInputDocument`s**, sends them to Solr and commits.
5. With **`TWO_PHASE`** mode, a full index is built into a **new** collection while the old one keeps serving searches, and then they are **swapped**. Search never shows empty or partial results.

**Part 3: Searching (Solr → page)**

6. The user searches "shirt" or opens a category. **`SearchPageController`** / **`CategoryPageController`** (or OCC `ProductsController.searchProducts`) calls **`ProductSearchFacade.textSearch()`** or `categorySearch()`.
7. → **`SolrProductSearchService`**. Converters build the **`SearchQuery`** from:
   - the facet search config of the **current site**
   - the **free text** and the **query template**
   - **facet filters** and **sort** from the query string (`q=shirt:relevance:brand:nike`)
   - pagination, user, language and currency (for the right localized fields and prices)
   - **Adaptive Search**: boosts/buries, promoted/excluded items and facet config set by merchandisers in Backoffice
8. **`FacetSearchService.search()`** sends the query to Solr (edismax query + filter queries + facets).
9. Solr returns a **`SolrSearchResponse`** → converted to **`SearchResultValueData`** (a map of the indexed fields with `includeInResponse`).
10. **`commerceSearchResultProductConverter`** (with populators) converts it to **`ProductData`**. The facade returns **`ProductSearchPageData`**: results, **facets with counts**, sorts, pagination, breadcrumbs, spelling suggestion.
11. The controller renders the PLP (or OCC maps it to `ProductSearchPageWsDTO` with `fields`).

**Note:** the **PDP** (product detail page) reads from the **database** through `ProductFacade`. Only listing/search pages use Solr.

**Adding a new field to the PLP or as a facet**: value resolver → `SolrIndexedProperty` (facet settings, `includeInResponse`) → add it to the query template if it should be searchable → a populator on `commerceSearchResultProductConverter` → the WsDTO field for OCC → **full index**.

### Flow to draw on the whiteboard

```
CONFIG
SolrFacetSearchConfig (site's index: Online catalog, languages, currencies)
   └ SolrIndexedType (Product) + indexer queries (full / update / delete)
       └ SolrIndexedProperty (name, price, brand ...) → ValueResolver

INDEXING  (DB → Solr)
CronJob (FULL nightly / UPDATE every few min / DELETE / PARTIAL_UPDATE)
   → IndexerService → IndexerStrategy: indexer query → PKs → batches (threads)
   → IndexerBatchStrategy: load models → value resolvers → SolrInputDocument
   → Solr → commit   (TWO_PHASE: build new collection, then swap)

SEARCHING  (Solr → page)
SearchPageController / CategoryPageController / OCC ProductsController
   → ProductSearchFacade.textSearch / categorySearch
       → SolrProductSearchService
           build SearchQuery: site config + free text + query template
                              + facet filters + sort + paging + lang/currency
                              + Adaptive Search boosts
           → FacetSearchService.search → Solr
           ← SolrSearchResponse → SearchResultValueData
       → commerceSearchResultProductConverter → ProductData
   ← ProductSearchPageData (results, facets + counts, sorts, pagination, breadcrumbs)
   → PLP JSP  /  OCC ProductSearchPageWsDTO
```

### Points to stress

- **PLP and search read from Solr; the PDP reads from the DB**
- **Two halves**: indexing (CronJobs, value resolvers) and searching (facade → Solr service → converters)
- **Full vs update index**: nightly full (TWO_PHASE, no downtime), frequent update using `?lastIndexTime`
- **Stale price/stock on the PLP**: the update query only checks `Product.modifiedtime`; extend it to `PriceRow`/`StockLevel`, or use a partial update from code
- **Value resolvers** (batch, `loadData` once) are preferred over old value providers
- **Adaptive Search** lets merchandisers boost/bury and configure facets with **no code**
- New field = value resolver + indexed property + populator + WsDTO + **full index**
- Details: `solr/01-solr-deep-dive.md` (sections 6 and 8), `solr/02-solr-interview-scenarios.md`

---

## Q: Explain the order management flow

### Answer (about 2–3 minutes)

Order management is everything that happens **after the customer clicks "Place Order"**: payment, fraud check, stock, splitting into shipments, warehouse, delivery, emails, and later cancellations and returns. In Hybris it's driven by the **Business Process Engine**: a set of **XML-defined processes** (`order-process.xml`, `consignment-process.xml`) made of **actions** (Spring beans) and **wait nodes** (pause for an external event). It runs **asynchronously**, so the customer gets the confirmation page immediately.

**1. Order is created**
At place order, the cart is **cloned into an `OrderModel`** (same `AbstractOrderModel` structure) with a new code and status **`CREATED`**, and the payment is already **authorized** (a `PaymentTransaction` with an AUTHORIZATION entry). Then `SubmitOrderEvent` → `SubmitOrderEventListener` → **`BusinessProcessService.startProcess()`** creates an **`OrderProcessModel`** for `order-process`.

**2. Order process (`order-process.xml`)**
Each step is an **action** bean (`AbstractSimpleDecisionAction` returns OK/NOK, `AbstractAction` returns custom transitions). A typical accelerator order process:
1. **Check order**: required data present (entries, address, payment)
2. **Check payment authorization** → order status `PAYMENT_AUTHORIZED`, or stop with `PAYMENT_NOT_AUTHORIZED`
3. **Fraud check** (`FraudService` / external provider): OK → continue; **POTENTIAL** → wait for a **CSA (customer service agent) to review** in Backoffice; FRAUD → cancel and notify
4. **Send order confirmation email** (starts an email process)
5. **Take payment** (**capture** the authorized amount) → `PAYMENT_CAPTURED`. Some projects capture later, at shipment.
6. **Split order** (`splitOrderAction`) → **sourcing**: group entries into **`ConsignmentModel`s** by warehouse / delivery mode / pickup store, then start a **consignment sub-process** for each one
7. **Wait** until all consignments are done (`ConsignmentProcessEnded`)
8. **Order completed** → status `COMPLETED`, send the "order shipped/completed" email

**3. Consignment process (`consignment-process.xml`)** (one per shipment)
- **Send the consignment to the warehouse** / ERP / WMS (warehouse management system) and **wait** for an event
- The external system calls back (OCC/Integration API/hot folder) → our code calls **`BusinessProcessService.triggerEvent("…_ShipmentConfirmed")`** → the process wakes up
- Update the consignment status (`READY` → `PICKPACK` → `SHIPPED`, or `READY_FOR_PICKUP` for click & collect), store the **tracking ID**, send the shipping email
- End → tells the parent order process this consignment is finished

**4. Statuses to know**
- **OrderStatus**: `CREATED` → `PAYMENT_AUTHORIZED` → `CHECKED_VALID` → `PAYMENT_CAPTURED` → `READY` → `COMPLETED` (plus `CANCELLED`, `CHECKED_INVALID`, `PAYMENT_NOT_AUTHORIZED`…)
- **ConsignmentStatus**: `READY` → `PICKPACK` → `SHIPPED` / `READY_FOR_PICKUP` → `PICKUP_COMPLETE`, or `CANCELLED`
- **PaymentTransactionEntry** types: `AUTHORIZATION`, `CAPTURE`, `REFUND_FOLLOW_ON`, `CANCEL`

**5. Cancellations and returns**
- **Cancel**: `OrderCancelService` checks the **cancel config** (allowed before shipping? partial cancel allowed?) → cancels entries/consignments → releases stock → **cancels the authorization or refunds** the payment → email
- **Return**: the customer or agent creates a **`ReturnRequestModel`** with **`ReturnEntry`s** (`ReturnService`) → **return process** (`return-process.xml`): approval → wait for goods received at the warehouse → **refund** through the payment provider (`RefundEntryModel`) → stock back in → email → `COMPLETED`

**6. Where it runs and how to debug**
- Process steps run on the **task engine** (`TaskService`) in the background, ideally on dedicated **backend/background-processing nodes**
- Every step is logged in **`ProcessTaskLog`**; you can see the current state and history in **Backoffice** (Order → Business Processes) or with FlexibleSearch on `BusinessProcess`
- A failed step can be **restarted or retried** from the failed action (`BusinessProcessService.restartProcess`), and actions can return a retry transition with a wait
- Many projects send orders to **SAP S/4HANA / SAP OMS / an external OMS** instead of running fulfilment in Hybris. Then the process mostly does: send order → wait for status updates → update the order.

**Customization**: write a new action bean (extends `AbstractSimpleDecisionAction`), register it in Spring, and add it to the process XML with transitions. For a new external callback, add a **wait node** with an event and trigger it from your integration code. Process XML changes need an **update system** to register the new definition.

### Flow to draw on the whiteboard

```
PLACE ORDER
Cart → clone → OrderModel (CREATED, payment AUTHORIZED)
   → SubmitOrderEvent → BusinessProcessService.startProcess("order-process")

ORDER PROCESS  (order-process.xml, async on task engine)
checkOrder
   → checkAuthorizeOrderPayment ─NOK─▶ PAYMENT_NOT_AUTHORIZED (end)
   → fraudCheck ─POTENTIAL─▶ wait for CSA review ─FRAUD─▶ cancel + notify
   → sendOrderPlacedNotification (email)
   → takePayment (capture) → PAYMENT_CAPTURED
   → splitOrder (sourcing) → Consignments ──▶ start consignment-process per consignment
   → wait: all consignments done
   → orderCompleted → COMPLETED + email

CONSIGNMENT PROCESS  (one per warehouse / shipment)
sendConsignmentToWarehouse (ERP / WMS)
   → WAIT for event  ◀── external system → triggerEvent("..._ShipmentConfirmed")
   → update status (PICKPACK → SHIPPED / READY_FOR_PICKUP), tracking id, shipping email
   → end → notify parent order process

AFTER
Cancel:  OrderCancelService → cancel entries → release stock → void auth / refund
Return:  ReturnRequest → return-process: approve → goods received → refund → stock back

DEBUG:  ProcessTaskLog, Backoffice (Order → Business Processes), restartProcess
```

### Points to stress

- **Asynchronous and process-driven**: the order process is XML (actions + wait nodes + transitions), run by the **task engine**
- **Authorize at place order, capture later** in the process
- **Consignments** = how one order is split into shipments; each has its **own sub-process**
- **Wait nodes + events** (`triggerEvent`) are how warehouses, ERP and CSAs plug in
- **Statuses**: OrderStatus on the order, ConsignmentStatus on each shipment, transaction entries for payment
- **Cancel and return** are their own services/processes with payment refund and stock release
- **Debug** with `ProcessTaskLog` and Backoffice, and **restart** a failed step
- Many real projects hand fulfilment to **S/4HANA or an external OMS**, and Hybris only tracks status
- Details: `phase3-commerce/14-order-management.md`, `business-process/01-business-process-deep-dive.md`

---

## Q: Explain the CCv2 architecture

### Answer (about 2–3 minutes)

**CCv2** (SAP Commerce Cloud in the public cloud) is SAP's managed **PaaS** (platform as a service) for SAP Commerce. SAP runs the infrastructure on a hyperscaler, mainly **Microsoft Azure**, using **Kubernetes**. As developers we **never touch servers**. We push code to Git, and everything else (build, deploy, scaling, DB, media, search, logs) is driven from the **Cloud Portal**.

**1. Code and build**
- Our code lives in our **Git repository** (GitHub/Azure DevOps/Bitbucket), connected to the Cloud Portal. Typical layout: `core-customize/` (Hybris backend with **`manifest.json`**) and `js-storefront/` (Composable Storefront/Spartacus).
- **`manifest.json`** is the heart of CCv2. It defines the Commerce version (`commerceSuiteVersion`), the **extensions**, **properties** per environment type (persona), the **aspects** with their webapps, and which tests run during the build.
- In the Cloud Portal we **create a build** from a branch or tag. SAP's **build service** compiles the code (`ant production`), runs the tests, and produces **Docker images**, one per aspect.

**2. Environments**
- Usually three: **d1** (development), **s1** (staging/UAT), **p1** (production). Each is a separate Kubernetes setup with its own DB, media, Solr and URLs.
- We **deploy a build** to an environment and choose:
  - **Data migration**: no migration / **migrate data** (= update system) / initialize (never on production)
  - **Deployment mode**: **rolling update** (zero downtime) / **recreate** (downtime, for breaking type-system changes)

**3. Aspects: how the application is split**
The same code runs as different **aspects**: groups of pods with a different set of webapps and properties, each **scaled separately**:

| Aspect | Runs | Used by |
|--------|------|---------|
| **`api`** | OCC (`/occ`), OAuth (`/authorizationserver`), OData (`/odata2webservices`) | Spartacus, mobile, integrations |
| **`accstorefront`** | JSP Accelerator storefront (legacy) | Shoppers, if not headless |
| **`backoffice`** | Backoffice, SmartEdit, HAC | Business users |
| **`backgroundProcessing`** | CronJobs, task engine (business processes), hot folders | Nobody directly: background work |
| **`admin`** | HAC; runs update system during deployment | Deployment |

Plus the **JS Storefront** app (Node.js server-side rendering for Spartacus), deployed alongside.

So a heavy cronjob or Backoffice export never slows down checkout, and the `api` aspect can **autoscale** on shopper traffic.

**4. Request path**
Browser → **CDN / WAF** (cache, DDoS protection) → **load balancer / ingress** → the right aspect by **endpoint** (custom domain, e.g. `api.mysite.com` → `api`, `backoffice.mysite.com` → `backoffice`). Endpoints are configured in the Cloud Portal with SSL certificates and **IP allowlists** (e.g. Backoffice only from the office VPN).

**5. Managed services (SAP runs them; we don't install anything)**
- **Database**: managed **Azure SQL Database** per environment, with automatic **backups** and point-in-time restore
- **Media**: **Azure Blob Storage** instead of a local `media` folder, served through the `mediaweb` webapp/CDN
- **Search**: managed **Solr** (cloud mode) pods; we only ship the Solr config in our extensions
- **Cloud Hot Folders**: files dropped into an **Azure Blob container** are imported (replaces server hot folders)
- **Clustering**: pods discover each other automatically for cache invalidation and cluster events

**6. Monitoring and operations**
- **Logs**: centralized in **OpenSearch Dashboards** (formerly Kibana), filtered by environment, aspect and pod
- **APM**: **Dynatrace** for response times, traces, slow SQL, memory and CPU
- **Cloud Portal**: deployments, builds, pod restarts, **environment/service properties** (secrets live here, not in Git), DB backups and restore, copying a database between environments
- No SSH: debugging is through logs, Dynatrace and HAC

**7. Integration**
External systems (S/4HANA through SAP Integration Suite (CPI), payment, ERP) call the **`api`** aspect: OCC or `/odata2webservices`. Outbound calls go out through **static egress IPs**, so partners can allowlist them. Event-based extensions can run side by side on **SAP BTP / Kyma**.

### Diagram to draw on the whiteboard

```
 ┌──────────────────────── BUILD & DEPLOY ────────────────────────┐
 │                                                                │
 │  Git repo                         Cloud Portal                 │
 │  core-customize/manifest.json ──▶ Build (ant production+tests) │
 │  js-storefront/ (Spartacus)        → Docker images per aspect  │
 │                                    → Deploy to d1 / s1 / p1    │
 │                                      (migrate data? rolling    │
 │                                       or recreate?)            │
 │                                    → images run in the         │
 │                                      ENVIRONMENT box below     │
 └────────────────────────────────────────────────────────────────┘

   Shoppers      Business users      S/4HANA / CPI / partners
       │               │                       │
       ▼               ▼                       ▼
 ┌────────────────────────────────────────────────────────────────┐
 │  CDN / WAF  (cache static content, DDoS protection)            │
 └───────────────────────────────┬────────────────────────────────┘
                                 ▼
 ┌────────────────────────────────────────────────────────────────┐
 │  Load balancer / ingress — ENDPOINTS: domain → aspect          │
 │  (SSL certs, IP allowlists, set up in Cloud Portal)            │
 └───────────────────────────────┬────────────────────────────────┘
                                 ▼
 ┌────────── ENVIRONMENT p1  (Kubernetes on Azure) ───────────────┐
 │                                                                │
 │  ┌───────────────┐   ┌───────────────┐   ┌───────────────┐     │
 │  │ JS Storefront │──▶│  api          │   │  backoffice   │     │
 │  │ Spartacus SSR │   │  /occ         │   │  /backoffice  │     │
 │  │ (Node.js)     │   │  /authz server│   │  /smartedit   │     │
 │  └───────────────┘   │  /odata2ws    │   │  /hac         │     │
 │                      │  (autoscale)  │   └───────────────┘     │
 │                      └───────────────┘                         │
 │  ┌───────────────────────┐   ┌───────────────┐  ┌──────────┐   │
 │  │ backgroundProcessing  │   │ accstorefront │  │ admin    │   │
 │  │ cronjobs, task engine,│   │ JSP (legacy)  │  │ update   │   │
 │  │ hot folders           │   │               │  │ system   │   │
 │  └───────────────────────┘   └───────────────┘  └──────────┘   │
 │                                                                │
 │            ▼  all aspects share the managed services  ▼        │
 │  ┌────────────┐ ┌────────────┐ ┌────────────┐ ┌────────────┐   │
 │  │ Azure SQL  │ │ Azure Blob │ │ Solr       │ │ Cloud Hot  │   │
 │  │ Database   │ │ (media)    │ │ (cloud)    │ │ Folders    │   │
 │  └────────────┘ └────────────┘ └────────────┘ └────────────┘   │
 └───────────────────────────────┬────────────────────────────────┘
                                 │ logs / metrics
                                 ▼
          OpenSearch Dashboards (logs)     Dynatrace (APM)
```

### Points to stress

- **Managed PaaS on Kubernetes (Azure)**: no servers, no SSH; everything through the **Cloud Portal**
- **`manifest.json`** defines version, extensions, properties and aspects; it replaces `localextensions.xml` and server config
- **Build → images → deploy** to **d1 / s1 / p1**, with **migrate data** and **rolling vs recreate**
- **Aspects** split the app (`api`, `backoffice`, `backgroundProcessing`, `accstorefront`, `admin`) so each **scales separately** and background jobs never hurt shoppers
- **Managed services**: Azure SQL, Blob media, Solr, Cloud Hot Folders
- **Endpoints** map domains to aspects, with SSL and IP allowlists; a CDN/WAF sits in front
- **Ops**: OpenSearch logs, Dynatrace, properties/secrets in the Portal, backups and DB copy
- Details: `version-upgrade/01-version-upgrade-deep-dive.md` (section 3)

---

## Q: Explain the Spartacus (Composable Storefront) architecture

### Answer (about 2–3 minutes)

**Spartacus**, now officially **SAP Composable Storefront**, is SAP's **headless storefront** for SAP Commerce. It's an **Angular** single-page application, shipped as a set of **npm libraries** (`@spartacus/core`, `@spartacus/storefront`, plus feature libraries like `@spartacus/cart`, `@spartacus/checkout`, `@spartacus/user`, `@spartacus/asm`, `@spartacus/smartedit`…). It talks to Commerce **only through OCC REST APIs**. The idea: **we don't fork the code; we install the libraries and customize through configuration and extension points**, so we can upgrade like any npm dependency.

**1. Setup**
- Create an Angular app and run **`ng add @spartacus/schematics`**. It installs the libraries and generates the config (base site, OCC URL, features).
- Features are **lazy-loaded modules**: cart, checkout, my-account and so on load only when the user needs them.

**2. Configuration**
Everything is driven by config (`provideConfig`):
- **Backend**: `occ.baseUrl` (e.g. `https://api.mysite.com`), `prefix: '/occ/v2/'`, and the **endpoint** templates (with `fields` levels)
- **Site context**: base site, languages, currencies, and how they appear in the URL (`/electronics-spa/en/USD/...`)
- **Routing**: URL patterns for product, category, cart and other pages
- **i18n**, **page layout** (which slots show for each page template and breakpoint), **CMS component mapping**

**3. CMS-driven pages**
Most pages are **not hard-coded routes**. For each URL Spartacus:
1. Calls the **OCC CMS API** (`/cms/pages?pageType=ProductPage&code=123`) → gets the page **template**, **slots** and the **components** in each slot (just like the accelerator's CMS)
2. **Layout config** decides how the slots are arranged for that template
3. **CMS component mapping** maps each component's `typeCode` (e.g. `ProductAddToCartComponent`) to an **Angular component**, which renders with the CMS data

So business users still build and edit pages in **SmartEdit**, and Spartacus renders them.

**4. Layered architecture (inside each feature)**
```
Angular UI component  (storefront / feature "components" lib)
   → Facade            (public API of the feature, e.g. ActiveCartFacade, ProductService)
   → State / service   (NgRx store, or the newer Query/Command pattern: caching, loading, errors)
   → Connector         (backend-agnostic: "load product", "add entry")
   → Adapter           (OCC implementation: OccProductAdapter → builds the OCC URL)
   → Converters        (normalizers: OCC JSON → Spartacus model; serializers: model → OCC JSON)
   → HTTP (with interceptors: auth token, site context, error handling)
   → OCC REST API on Commerce
```
Because of the **connector/adapter** split, you can point a feature at a different backend (or a custom endpoint) by replacing only the adapter.

**5. Cross-cutting pieces**
- **Auth**: `AuthService` with the **OAuth2** flow against `/authorizationserver/oauth/token`; an **HTTP interceptor** adds the `Bearer` token and refreshes it; anonymous users get a guest cart by GUID
- **Site context** service: keeps base site, language and currency in the URL and sends them to OCC as `lang`/`curr`
- **Event service**: typed events (cart updated, page viewed…) used for tracking/analytics and loose coupling
- **Routing**: Angular router + Spartacus semantic routes, with CMS-driven route guards

**6. Server-side rendering (SSR)**
- Runs on **Angular Universal / Angular SSR** with a **Node.js (Express)** server. The first page is rendered on the server (for **SEO** and fast first paint), then Angular takes over in the browser.
- **Transfer state** avoids calling OCC twice (server and browser).
- In **CCv2** it's deployed as the **JS Storefront** app next to the `api` aspect, usually behind a CDN.

**7. How to customize (without forking)**
| Need | How |
|------|-----|
| Replace a whole CMS component | **CMS component mapping**: map the `typeCode` to your own Angular component |
| Change part of a page | **Outlets** (`cxOutletRef`): replace/add before/after a named outlet |
| Change behaviour/logic | **Dependency injection**: provide your own implementation of a facade/service |
| Extra field from the backend | Add it to the **OCC `fields`** endpoint config, extend the TypeScript model (module augmentation) and, if needed, a **normalizer** |
| New backend call | Your own **connector + OCC adapter** + facade |
| Layout changes | **Layout config** (slots per template/breakpoint) |
| Styling | Theming with SCSS variables / CSS custom properties |

**Backend side** of any new UI feature: an **OCC endpoint** (or extra `fields` on an existing one), plus a WsDTO and populator, plus for a new CMS component: the `items.xml` type and its WsDTO mapping.

### Diagram to draw on the whiteboard

```
 Browser
   │ 1st request
   ▼
 CDN ──▶ JS Storefront (Node.js SSR, Angular Universal)  ──┐  renders first page (SEO)
   │                                                       │  transfer state → browser
   ▼  then the SPA runs in the browser                     │
 ┌──────────────────────── Spartacus app (Angular) ────────▼──────────────┐
 │                                                                        │
 │  Config: occ baseUrl/endpoints, site context, routing, layout, i18n    │
 │                                                                        │
 │  Page = CMS:  OCC /cms/pages → template + slots + components           │
 │      layout config → slots    component mapping: typeCode → Angular    │
 │                                                                        │
 │  Feature libs (lazy loaded): product, cart, checkout, user, asm ...    │
 │   ┌──────────────────────────────────────────────────────────────┐     │
 │   │ UI component → Facade → State (NgRx / Query-Command)         │     │
 │   │   → Connector → OCC Adapter → Normalizers/Serializers        │     │
 │   └──────────────────────────────────────────────────────────────┘     │
 │  Cross-cutting: AuthService + token interceptor, site context,         │
 │                 event service, routing, outlets                        │
 └───────────────────────────────────┬────────────────────────────────────┘
                                     │ HTTPS + Bearer token
                                     ▼
 SAP Commerce  api aspect:  /authorizationserver/oauth/token
                            /occ/v2/{site}/cms/pages, /products, /users/current/carts ...
                                     │
                                     ▼
              Facades → Services → DB / Solr   (SmartEdit edits the CMS pages)
```

### Points to stress

- **Headless**: Angular SPA + **OCC only**; the backend logic stays in Commerce
- **Libraries, not a fork**: installed with schematics, upgraded via npm, customized through **config, CMS mapping, outlets and DI**
- **CMS-driven**: pages, slots and components come from OCC; business users still use **SmartEdit**
- **Layers**: component → facade → state → **connector → adapter → normalizer** → OCC
- **SSR** (Node/Angular Universal) for **SEO** and first-load speed; runs as the JS Storefront in CCv2
- **OAuth2** token in an HTTP interceptor; guest cart by GUID
- Every new UI feature usually needs **backend work too**: OCC endpoint/`fields`, WsDTO, populator
- Details: `phase4-integration/16-occ-rest-apis.md`, `17-oauth2-security.md`, `version-upgrade/01-version-upgrade-deep-dive.md` (section 4)

---

## Q: Explain the CMS and SmartEdit architecture

### Answer (about 2–3 minutes)

The **WCMS** (Web Content Management System) lets business users build and change storefront pages **without a code deploy**. Content lives in the database as items in a **content catalog**, and **SmartEdit** is the visual tool to edit it. The same CMS data feeds both the **JSP Accelerator** and **Spartacus** (through OCC).

**1. The CMS data model**
```
CMSSite (electronics)
 └─ ContentCatalog (electronicsContentCatalog)
     ├─ Staged  (business users edit here)
     └─ Online  (shoppers see this; filled by catalog sync)
         └─ Page  (AbstractPage: ContentPage, ProductPage, CategoryPage, CatalogPage…)
             ├─ PageTemplate  (layout: which slot positions exist, which JSP/layout renders it,
             │                 shared slots like header/footer via ContentSlotForTemplate)
             └─ ContentSlot  (a position on the page: "Section1", "HeaderLinks"…
                 │            linked to a page via ContentSlotForPage)
                 └─ Components  (AbstractCMSComponent: CMSParagraphComponent, BannerComponent,
                                 ProductCarouselComponent, CMSLinkComponent, NavigationComponent…)
 + Restrictions  (on pages/components: time, user group, category, product…)
 + Navigation nodes (menus), media, page labels/URLs
```
- **Pages** are what you open by URL; a **template** gives the layout; **slots** are positions in the template; **components** are the content blocks inside slots.
- **Shared slots** (header, footer) are defined once on the template, so every page using it shows them. A page can override a slot.
- **Restrictions** decide who sees a page or component, e.g. a banner only for a customer group or a date range.
- A **default page** for each type (`defaultPage=true`) is the fallback, e.g. one ProductPage for all products, or a specific page for one category.

**2. How a page is resolved and rendered (Accelerator)**
1. The CMS filter sets the **current site and content catalog version** (Online, or Staged in preview).
2. The controller (e.g. `ProductPageController`) asks **`CMSPageService`** for the page: `getPageForProduct()`, `getPageForCategory()`, `getPageForLabelOrId("homepage")`. It picks the best page that passes the **restrictions**, or the default page.
3. The page's **template JSP** contains `<cms:pageSlot position="Section1">` tags.
4. For each slot, each **component** is rendered by its **component renderer**: either a plain JSP (`/cms/{typecode}.jsp`) or a **component controller** (`AbstractCMSComponentController`) that loads data and then renders the JSP.

**In Spartacus**: the same thing through OCC. `/occ/v2/{site}/cms/pages?pageType=ProductPage&code=123` returns the template, slots and components as JSON, and Spartacus maps each `typeCode` to an Angular component.

**3. SmartEdit**
- A separate **Angular web app** at `/smartedit` (on the **backoffice** aspect in CCv2), built from the `smartedit*`, `cmssmartedit*` and `personalizationsmartedit*` extensions.
- It loads the **storefront inside an iframe** in **preview mode**: a **preview ticket** makes the storefront show the **Staged** catalog version, a chosen date/time, user and language.
- The storefront adds **SmartEdit markup** to every slot and component (`smarteditaddon` for the accelerator, `@spartacus/smartedit` for Spartacus). SmartEdit uses it to draw **decorators**: edit, drag, drop, delete, visibility.
- All changes go through **REST APIs**: `cmswebservices`, `cmssmarteditwebservices`, `previewwebservices`, which use the **`cmsfacades`** layer. They save to the **Staged** version.
- Main features:
  - **Modes**: Preview, Basic edit, Advanced edit (slots, shared slots, restrictions), Versioning
  - **Pages list**: create pages from templates, restore, trash
  - **Component editing**: forms are **generated from the component type's attributes** (component type structure)
  - **Restrictions** and **page/slot/component visibility**
  - **Versions** (save and roll back a page) and **workflows** (approval before publishing)
  - **Personalization**: segments, customizations and variations, to show different content to different customers
  - **Synchronize**: push a page and its slots/components from **Staged → Online**, so shoppers see it

**4. Publishing: Staged → Online**
Business users edit **Staged** and preview it. Publishing is a **catalog synchronization**: per page from SmartEdit, or a full **content catalog sync job** from Backoffice. Shoppers only ever see **Online**. CMS data is cached (region cache), so changes appear once the sync clears the cache.

**5. Building a custom CMS component** (a common interview question)
1. **Type**: `items.xml`, e.g. `PromoTileComponent extends SimpleCMSComponent` with attributes (title, media, link), deployed in an extension
2. **Allow it in slots**: add it to the slot's valid component types (`ComponentTypeGroup` / slot restrictions via Impex)
3. **SmartEdit editor**: works automatically from the attributes; customize field types/labels with the component type structure config if needed; add localization labels
4. **Rendering**:
   - Accelerator: `promotilecomponent.jsp` (or a component controller if it needs data)
   - Spartacus: OCC returns its attributes; map `PromoTileComponent` → an Angular component in the CMS component mapping
5. **Data**: create instances with Impex or in SmartEdit, then **sync** to Online

### Diagram to draw on the whiteboard

```
 CMS MODEL
 CMSSite → ContentCatalog [Staged | Online]
   Page (Content/Product/Category) ──uses──▶ PageTemplate (layout, shared slots)
     └─ ContentSlot (position) ──▶ Components (Paragraph, Banner, Carousel, Link ...)
   + Restrictions (time, user group, category)   + Navigation nodes   + Default pages

 EDITING  (business user)
 ┌──────────────────────────── SmartEdit (/smartedit, Angular) ───────────────────────────┐
 │  Storefront in iframe (preview ticket → Staged, date, user, language)                  │
 │    page markup from smarteditaddon / @spartacus/smartedit → decorators (edit, drag)    │
 │  Modes: preview / basic / advanced / versioning   Personalization   Workflows          │
 └───────────────────────────────┬────────────────────────────────────────────────────────┘
                                 │ REST: cmswebservices, cmssmarteditwebservices,
                                 │       previewwebservices  →  cmsfacades
                                 ▼
                          Staged content catalog
                                 │  Synchronize (page sync / catalog sync job)
                                 ▼
                          Online content catalog
                                 │
 RENDERING  (shopper)            ▼
 Accelerator:  CMS filter → Controller → CMSPageService.getPageFor...(restrictions)
               → template JSP <cms:pageSlot> → component renderer / component controller → JSP
 Spartacus:    OCC /cms/pages?pageType=... → template + slots + components (JSON)
               → CMS component mapping (typeCode → Angular component)
```

### Points to stress

- **Page → Template → Slot → Component**, all stored as items in a **content catalog** (Staged/Online)
- **Restrictions** and **default pages** decide which page/component a user sees
- **SmartEdit** edits **Staged** through REST APIs, shows the real storefront in an **iframe** via a **preview ticket**
- **Sync Staged → Online** publishes; shoppers only see Online
- The **same CMS data** renders in the **Accelerator (JSPs)** and **Spartacus (OCC + component mapping)**
- **Personalization**, **versioning** and **workflows** are built into SmartEdit
- **Custom component** = `items.xml` type + allowed in slot + SmartEdit labels + renderer (JSP or Angular mapping) + sync
- SmartEdit replaced the old **WCMS cockpit** from 6.x

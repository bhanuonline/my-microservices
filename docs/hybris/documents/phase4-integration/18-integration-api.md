# 18. Integration API (Integration Objects, OData, Outbound, Webhooks)

## What is the Integration API?

The **Integration API module** is SAP Commerce's framework for **system-to-system data exchange** without writing controllers. You **model** an *Integration Object* (IO): a graph of item types and attributes. Commerce then automatically gives you:

- **Inbound:** an **OData v2 REST service** at `/odata2webservices/{IntegrationObject}` to create, update and read that data
- **Outbound:** a way to **serialize the same graph to JSON** and POST it to an external system (on demand, through delta sync, or through webhooks)

```
           INBOUND                                         OUTBOUND
 PIM / ERP / CPI                                    SAP Commerce
      │  POST /odata2webservices/InboundProduct/Products    │ Order saved / cron / process action
      ▼                                                     ▼
┌──────────────────────────────┐         ┌─────────────────────────────────────┐
│ odata2webservices            │         │ OutboundServiceFacade.send(...)     │
│  → odata2services            │         │  → IO → JSON payload                │
│  → integrationservices (IO)  │         │  → ConsumedDestination (URL+creds)  │
│  → ModelService (upsert)     │         │  → RestTemplate → external system   │
└──────────────────────────────┘         └─────────────────────────────────────┘
              ▲  same Integration Object definition used for both directions  ▲
```

---

## 1. Why It Exists: OCC vs Integration API

| | OCC | Integration API |
|---|---|---|
| Audience | Shoppers' channels (Spartacus, apps) | Back-end systems (ERP, PIM, OMS, CRM, CPI) |
| Shape | Business operations (add to cart, place order) | **Data** CRUD on item types |
| Business logic | Full commerce logic through facades | Persistence + interceptors (+ your hooks) |
| Protocol | Custom REST + JSON | **OData v2** (standard: `$metadata`, `$filter`, `$expand`, `$batch`) |
| New endpoint | Code: controller, WsDTO, facade | **No code**: model an IO (ImpEx/Backoffice) |
| Auth | OAuth2 customer/client tokens | Basic auth (integration users) or OAuth |
| Outbound | — | Yes: outbound sync, webhooks |
| Typical use | "Customer adds product to cart" | "ERP sends 50,000 price updates every night" |

**Rule of thumb:** a customer-facing *action* goes through OCC. *Data replication* between systems goes through the Integration API.

---

## 2. Extensions

| Extension | Role |
|-----------|------|
| `integrationservices` | Core: Integration Object item types and services, the IO → item conversion engine |
| `odata2services` | Builds the OData v2 EDMX model from an IO, handles requests and persistence |
| `odata2webservices` | Web module: `/odata2webservices/*` endpoints |
| `integrationbackoffice` | Backoffice **Integration UI Tool**: model IOs visually, export ImpEx, test payloads |
| `outboundservices` | `OutboundServiceFacade`; sends IO payloads to destinations |
| `outboundsync` | Delta detection based **automatic outbound sync** (cron job) |
| `webhookservices` (+ `webhookbackoffice`) | Event-driven outbound (webhooks) |
| `inboundservices` / `integrationmonitoring*` | Monitoring: `InboundRequest`, `OutboundRequest` items and views |
| `apiregistryservices` | Destinations: `ConsumedDestination`, `DestinationTarget`, `Endpoint`, credentials |
| `deltadetection` | Change tracking (stream-based) used by outbound sync |

```xml
<!-- localextensions.xml (typical) -->
<extension name="integrationservices"/>
<extension name="odata2services"/>
<extension name="odata2webservices"/>
<extension name="integrationbackoffice"/>
<extension name="outboundservices"/>
<extension name="outboundsync"/>
<extension name="webhookservices"/>
<extension name="integrationmonitoringbackoffice"/>
```

---

## 3. The Integration Object Model

```
IntegrationObject  (code = "InboundProduct", integrationType = INBOUND)
 │
 ├── IntegrationObjectItem  code="Product"         type=Product        root=true
 │     ├── Attribute  "code"            → Product.code              unique=true
 │     ├── Attribute  "name"            → Product.name (localized)
 │     ├── Attribute  "catalogVersion"  → Product.catalogVersion    unique=true  → item "CatalogVersion"
 │     ├── Attribute  "supercategories" → Product.supercategories                → item "Category"
 │     └── Attribute  "unit"            → Product.unit                           → item "Unit"
 │
 ├── IntegrationObjectItem  code="CatalogVersion"  type=CatalogVersion
 │     ├── Attribute  "version"  unique=true
 │     └── Attribute  "catalog"  unique=true  → item "Catalog"
 ├── IntegrationObjectItem  code="Catalog"         type=Catalog
 │     └── Attribute  "id"  unique=true
 ├── IntegrationObjectItem  code="Category"        type=Category
 │     ├── Attribute "code" unique=true
 │     └── Attribute "catalogVersion" unique=true → "CatalogVersion"
 └── IntegrationObjectItem  code="Unit"            type=Unit
       └── Attribute "code" unique=true
```

### Concepts you must know

| Concept | Meaning |
|---------|---------|
| **IntegrationObject** | Named API (`InboundProduct`); becomes the OData service name |
| **IntegrationObjectItem** | One item type in the graph; becomes an OData **EntityType**; its `code` (pluralized) becomes the **EntitySet** (`Products`) |
| **IntegrationObjectItemAttribute** | One attribute exposed; points to an `AttributeDescriptor`; can reference another IO item (`returnIntegrationObjectItem`) |
| **root** | The main item of the IO (exactly one). Outbound and webhooks send the root; inbound payloads usually start at the root |
| **unique** | Builds the **integration key**; how an existing item is found for **upsert**. Must uniquely identify the item (like ImpEx `[unique=true]`) |
| **integrationKey** | Auto-generated OData key: unique attribute values joined with `\|` (e.g. `ABC123\|Staged\|electronicsProductCatalog`) |
| **autoCreate** | If the referenced item doesn't exist, create it (otherwise the reference must already exist → error) |
| **integrationType** | `INBOUND` / `OUTBOUND` (informational/classification; drives UI filters) |
| Virtual attribute | Computed value through a script/bean (`IntegrationObjectVirtualAttributeDescriptor`) |
| Classification attribute | Exposes classification features (`IntegrationObjectItemClassificationAttribute`) |

### Upsert logic (very commonly asked)

```
POST payload for Product
  → build integrationKey from unique attributes (code + catalogVersion(version, catalog(id)))
  → FlexibleSearch for an existing item with these values
      ├─ found     → UPDATE the provided attributes only
      └─ not found → CREATE (all mandatory attributes must be present)
  → nested items resolved the same way (or autoCreate)
  → modelService.saveAll() → interceptors run → one transaction
```

So **POST = create-or-update** in the Integration API, much like ImpEx `INSERT_UPDATE`.

---

## 4. Step by Step: Build an Inbound IO

### Option A: Backoffice Integration UI

1. Backoffice → **Integration UI Tool** → *Modeling* → **Create** → code `InboundProduct`, root type `Product`
2. Tick the attributes (code, name, catalogVersion, supercategories…), mark **unique** keys, tick **autoCreate** where needed
3. Expand the referenced types (CatalogVersion → Catalog) and select their unique attributes
4. **Save** → then *Export* to get the ImpEx (commit it to your project)
5. Use **"Create Payload"/test** to see a sample JSON

### Option B: ImpEx (source-controlled)

```impex
INSERT_UPDATE IntegrationObject ; code[unique = true] ; integrationType(code)
                                ; InboundProduct      ; INBOUND

INSERT_UPDATE IntegrationObjectItem ; integrationObject(code)[unique = true] ; code[unique = true] ; type(code)     ; root[default = false]
                                    ; InboundProduct                         ; Product             ; Product        ; true
                                    ; InboundProduct                         ; CatalogVersion      ; CatalogVersion ;
                                    ; InboundProduct                         ; Catalog             ; Catalog        ;
                                    ; InboundProduct                         ; Category            ; Category       ;
                                    ; InboundProduct                         ; Unit                ; Unit           ;

INSERT_UPDATE IntegrationObjectItemAttribute ; integrationObjectItem(integrationObject(code), code)[unique = true] ; attributeName[unique = true] ; attributeDescriptor(enclosingType(code), qualifier) ; returnIntegrationObjectItem(integrationObject(code), code) ; unique[default = false] ; autoCreate[default = false]
                                             ; InboundProduct:Product                                              ; code                         ; Product:code                                        ;                                                            ; true                    ;
                                             ; InboundProduct:Product                                              ; name                         ; Product:name                                        ;                                                            ;                         ;
                                             ; InboundProduct:Product                                              ; description                  ; Product:description                                 ;                                                            ;                         ;
                                             ; InboundProduct:Product                                              ; catalogVersion               ; Product:catalogVersion                              ; InboundProduct:CatalogVersion                              ; true                    ;
                                             ; InboundProduct:Product                                              ; supercategories              ; Product:supercategories                             ; InboundProduct:Category                                    ;                         ; true
                                             ; InboundProduct:Product                                              ; unit                         ; Product:unit                                        ; InboundProduct:Unit                                        ;                         ;
                                             ; InboundProduct:Product                                              ; approvalStatus               ; Product:approvalStatus                              ;                                                            ;                         ;
                                             ; InboundProduct:CatalogVersion                                       ; version                      ; CatalogVersion:version                              ;                                                            ; true                    ;
                                             ; InboundProduct:CatalogVersion                                       ; catalog                      ; CatalogVersion:catalog                              ; InboundProduct:Catalog                                     ; true                    ;
                                             ; InboundProduct:Catalog                                              ; id                           ; Catalog:id                                          ;                                                            ; true                    ;
                                             ; InboundProduct:Category                                             ; code                         ; Category:code                                       ;                                                            ; true                    ;
                                             ; InboundProduct:Category                                             ; catalogVersion               ; Category:catalogVersion                             ; InboundProduct:CatalogVersion                              ; true                    ;
                                             ; InboundProduct:Unit                                                 ; code                         ; Unit:code                                           ;                                                            ; true                    ;
```

> Enums such as `approvalStatus` (ArticleApprovalStatus) are exposed as a nested object with `code` in many versions; add an IO item for the enum type if the UI requires it.

---

## 5. Calling the Inbound OData Service

### 5.1 Metadata (the contract)

```bash
curl -k -u integrationadmin:password \
  "https://localhost:9002/odata2webservices/InboundProduct/\$metadata"
```

This returns the EDMX XML: entity types, keys (`integrationKey`), properties and navigation properties. Share it with the integrating team or with CPI.

### 5.2 Create / update (upsert)

```bash
curl -k -u integrationadmin:password -X POST \
  -H "Content-Type: application/json" -H "Accept: application/json" \
  -H "Accept-Language: en" \
  "https://localhost:9002/odata2webservices/InboundProduct/Products" \
  -d '{
    "code": "ECO-1001",
    "name": "Eco Bottle",
    "description": "Reusable bottle",
    "catalogVersion": { "version": "Staged", "catalog": { "id": "electronicsProductCatalog" } },
    "supercategories": [ { "code": "eco", "catalogVersion": { "version": "Staged", "catalog": { "id": "electronicsProductCatalog" } } } ],
    "unit": { "code": "pieces" }
  }'
```

Response `201 Created`:

```json
{ "d": { "code": "ECO-1001", "integrationKey": "ECO-1001|Staged|electronicsProductCatalog", "name": "Eco Bottle", "...": "..." } }
```

### 5.3 Localized values

- The `Accept-Language` / `Content-Language` header sets the language for simple localized fields
- Multiple languages in one payload: use the `localizedAttributes` collection:

```json
"localizedAttributes": [
  { "language": "en", "name": "Eco Bottle" },
  { "language": "de", "name": "Öko-Flasche" }
]
```

### 5.4 Partial update (PATCH)

```bash
PATCH /odata2webservices/InboundProduct/Products('ECO-1001|Staged|electronicsProductCatalog')
{ "name": "Eco Bottle v2" }
```

### 5.5 Read (GET) with OData options

```
GET /odata2webservices/InboundProduct/Products?$top=20&$skip=0&$inlinecount=allpages
GET /odata2webservices/InboundProduct/Products?$filter=catalogVersion/version eq 'Staged'
GET /odata2webservices/InboundProduct/Products('ECO-1001|Staged|electronicsProductCatalog')?$expand=supercategories,catalogVersion/catalog
GET /odata2webservices/InboundProduct/Products/$count
```

| Option | Use |
|--------|-----|
| `$filter` | Filter (support for operators is limited compared with full OData; navigation filters are partly supported) |
| `$expand` | Include nested items (not expanded by default!) |
| `$top` / `$skip` | Paging (keep pages small) |
| `$count` / `$inlinecount` | Totals |
| `$orderby` | Sorting (where supported) |

### 5.6 Batch: many items in one call

`POST /odata2webservices/InboundProduct/$batch` with a `multipart/mixed` body containing **changesets**. Each changeset is **one transaction**: all succeed or all roll back. This is useful for bulk loads from CPI.

### 5.7 Delete

`DELETE /odata2webservices/InboundProduct/Products('<integrationKey>')`. It is only allowed if the user has remove permission. Use it with care.

---

## 6. Pre-Persist and Post-Persist Hooks

Hooks add **custom logic around inbound persistence** without writing controllers.

| Hook | When | Typical use |
|------|------|-------------|
| `PrePersistHook` | After the payload is converted to models, **before save** | Enrich/default values, validate, map external codes, **skip** saving an item |
| `PostPersistHook` | **After save**, in the same request | Trigger a sync, start a process, send an event, log |

```java
public class ProductDefaultsPrePersistHook implements PrePersistHook
{
    @Override
    public Optional<ItemModel> execute(final ItemModel item, final PersistenceContext context)
    {
        if (item instanceof ProductModel product)
        {
            if (product.getApprovalStatus() == null)
            {
                product.setApprovalStatus(ArticleApprovalStatus.CHECK);
            }
            if (StringUtils.isBlank(product.getCode()))
            {
                throw new IllegalArgumentException("Product code is mandatory");   // → 400 response
            }
        }
        return Optional.of(item);      // Optional.empty() → item is NOT persisted
    }
}
```

```java
public class ProductIndexPostPersistHook implements PostPersistHook
{
    @Override
    public void execute(final ItemModel item, final PersistenceContext context)
    {
        if (item instanceof ProductModel product)
        {
            eventService.publishEvent(new ProductImportedEvent(product.getCode()));
        }
    }
}
```

```xml
<bean id="productDefaultsPrePersistHook" class="com.my.integration.hooks.ProductDefaultsPrePersistHook"/>
<bean id="productIndexPostPersistHook"   class="com.my.integration.hooks.ProductIndexPostPersistHook">
    <property name="eventService" ref="eventService"/>
</bean>
```

The caller chooses the hook through **request headers**, using the bean name:

```
Pre-Persist-Hook:  productDefaultsPrePersistHook
Post-Persist-Hook: productIndexPostPersistHook
```

> Hooks run per request. Logic that must **always** run belongs in an **interceptor** (Validate/Prepare), not a hook, because a hook can be omitted by the caller.

---

## 7. Inbound Security

### Default: Basic authentication with integration users

```impex
INSERT_UPDATE Employee ; uid[unique=true]   ; password    ; groups(uid)
                       ; pim_integration    ; <strong-pw> ; integrationadmingroup
```

| Group | Rights |
|-------|--------|
| `integrationadmingroup` | Full access to all IOs |
| `integrationcreategroup` / `integrationviewgroup` / `integrationdeletegroup` | Create/update, read, delete on IOs |
| Custom groups | Combine with **type access rights** (`UserRight` / `#% impex.setAccessRights`) for least privilege |

The request user also needs type-level permissions on every item type in the IO (read/change/create/remove), so you can restrict a user to only product data.

### OAuth for inbound

Configure an `InboundChannelConfiguration` for the IO:

```impex
INSERT_UPDATE InboundChannelConfiguration ; integrationObject(code)[unique=true] ; authenticationType(code)
                                          ; InboundProduct                       ; OAUTH
```

Then call with a bearer token from `/authorizationserver/oauth/token` (client_credentials with an integration client). **CPI typically uses OAuth client credentials or basic auth over HTTPS.**

### Best practices

- One technical user/client **per source system** → clear audit trail
- Least privilege: only the types and IOs needed
- IP allow-listing on CCv2 endpoints; HTTPS only; rotate secrets

---

## 8. Outbound: Sending Data to External Systems

### 8.1 Destination configuration (`apiregistryservices`)

```
DestinationTarget  (group of destinations, e.g. "s4hana")
   └── ConsumedDestination  id="s4OrderDestination", url="https://cpi.../http/orders"
         ├── endpoint       → Endpoint (name, version, specUrl)
         └── credential     → BasicCredential(username/password)
                              or ConsumedOAuthCredential(clientId, secret, oAuthUrl)
```

```impex
INSERT_UPDATE Endpoint ; id[unique=true]     ; version[unique=true] ; name                ; specUrl
                       ; s4OrderEndpoint     ; v1                   ; S4 Order Endpoint   ; https://cpi.example.com/http/orders

INSERT_UPDATE ConsumedOAuthCredential ; id[unique=true] ; clientId   ; clientSecret ; oAuthUrl
                                      ; cpiOAuthCred    ; cpi-client ; <secret>     ; https://cpi.example.com/oauth/token

INSERT_UPDATE DestinationTarget ; id[unique=true]
                                ; s4hana

INSERT_UPDATE ConsumedDestination ; id[unique=true]     ; url                                  ; endpoint(id, version) ; credential(id) ; destinationTarget(id)
                                  ; s4OrderDestination  ; https://cpi.example.com/http/orders  ; s4OrderEndpoint:v1    ; cpiOAuthCred   ; s4hana
```

For OAuth credentials, Commerce fetches and caches the token from `oAuthUrl` (client credentials) automatically.

### 8.2 Outbound IO

Model `OutboundOrder` (root `Order`, with entries, product code, addresses, payment info, totals) exactly like the inbound IO, with `integrationType = OUTBOUND`.

### 8.3 Send programmatically: `OutboundServiceFacade`

```java
public class SendOrderToErpAction extends AbstractSimpleDecisionAction<OrderProcessModel>
{
    private OutboundServiceFacade outboundServiceFacade;

    @Override
    public Transition executeAction(final OrderProcessModel process)
    {
        final OrderModel order = process.getOrder();

        final ResponseEntity<Map> response = outboundServiceFacade
                .send(order, "OutboundOrder", "s4OrderDestination")     // item, IO code, destination id
                .blockingFirst();                                      // RxJava Observable

        if (response.getStatusCode().is2xxSuccessful())
        {
            order.setExportStatus(ExportStatus.EXPORTED);
            modelService.save(order);
            return Transition.OK;
        }
        order.setExportStatus(ExportStatus.NOTEXPORTED);
        modelService.save(order);
        return Transition.NOK;   // → retry / wait node / alert
    }
}
```

What happens inside:

```
send(order, "OutboundOrder", "s4OrderDestination")
  → load IO definition → convert OrderModel graph → Map → JSON (OData-style)
  → resolve ConsumedDestination → URL + credentials (Basic or OAuth token)
  → RestTemplate POST (with optional CSRF token fetch for SAP OData targets)
  → save OutboundRequest (status, payload, error) for monitoring
  → return Observable<ResponseEntity<Map>>
```

### 8.4 Outbound sync: automatic delta push

Delta detection tracks which items **changed since the last run**, and a cron job sends only those.

```impex
INSERT_UPDATE OutboundChannelConfiguration ; code[unique=true]   ; integrationObject(code) ; destination(id)
                                           ; productToPimChannel ; OutboundProduct         ; pimProductDestination

INSERT_UPDATE OutboundSyncStreamConfigurationContainer ; id[unique=true]
                                                       ; productSyncContainer

INSERT_UPDATE OutboundSyncStreamConfiguration ; streamId[unique=true] ; container(id)        ; itemTypeForStream(code) ; outboundChannelConfiguration(code) ; whereClause
                                              ; productStream         ; productSyncContainer ; Product                 ; productToPimChannel                ; {catalogVersion} IN ({{SELECT {pk} FROM {CatalogVersion} WHERE {version}='Online'}})

INSERT_UPDATE OutboundSyncJob ; code[unique=true] ; streamConfigurationContainer(id)
                              ; productSyncJob    ; productSyncContainer

INSERT_UPDATE OutboundSyncCronJob ; code[unique=true]  ; job(code)      ; sessionLanguage(isoCode)
                                  ; productSyncCronJob ; productSyncJob ; en
```

```
Cron runs → for each stream: find changed items (delta detection hash/versions)
         → OutboundServiceFacade.send(item, IO, destination)
         → success → mark as consumed (won't be resent)
         → failure → retried in the next run (retry settings), recorded in OutboundRequest
```

> Setting `autoGenerate=true` on the `OutboundChannelConfiguration` in newer versions creates the stream/job/cronjob for you.

### 8.5 Webhooks: event-driven, near real time

```impex
INSERT_UPDATE WebhookConfiguration ; integrationObject(code)[unique=true] ; destination(id)[unique=true] ; eventType[default='de.hybris.platform.webhookservices.event.ItemSavedEvent'] ; filterLocation
                                   ; OutboundOrder                        ; omsOrderWebhookDestination  ;                                                                               ; script://orderPlacedFilter
```

```
OrderModel saved → ItemSavedEvent (create/update) → WebhookConfiguration matched by IO root type
  → optional filter (Groovy script / bean) decides "send or not"
  → OutboundServiceFacade.send(...) asynchronously → destination
```

| Option | Trigger | Latency | Best for |
|--------|---------|---------|----------|
| `OutboundServiceFacade` in code | Your code (process action) | Immediate | Business-step-driven (order export) |
| Outbound sync | Cron + delta detection | Minutes | Bulk master data (products, prices, stock) |
| Webhooks | Item saved/deleted events | Near real time | Notifications to microservices / event consumers |

---

## 9. Monitoring and Troubleshooting

### Monitoring items

| Item | Contains |
|------|----------|
| `InboundRequest` | IO, status (SUCCESS/ERROR), user, timestamp, **payload** (media), errors (`InboundRequestError`), `sapPassport` / message id |
| `OutboundRequest` | IO, destination, status, payload, error message, response |

View them in Backoffice → *Integration UI Tool* → **Monitoring** (Inbound/Outbound requests).

```properties
# enable payload storage (costs DB/media space; disable or clean in prod as per policy)
inboundservices.monitoring.enabled=true
inboundservices.monitoring.success.payload.retention=false
inboundservices.monitoring.error.payload.retention=true
outboundservices.monitoring.enabled=true
```

(Exact property names vary slightly by release. Check your version's `project.properties` in `inboundservices`/`outboundservices`.)

### Common errors

| Error | Cause | Fix |
|-------|-------|-----|
| `400 missing_key` / `invalid_key` | Unique attributes missing in the payload | Send all unique attributes, including nested ones (catalogVersion → catalog) |
| `400 missing_nav_property` / item not found | Referenced item doesn't exist and `autoCreate=false` | Create the references first, or set `autoCreate` |
| `400 ambiguous` | Unique keys don't identify a single item | Fix unique key modeling |
| `400 missing_property` | Mandatory attribute missing on create | Include it, or default it in a Pre-Persist hook / InitDefaults interceptor |
| `403` | The user lacks type rights / IO group | Add the group or access rights |
| `404 invalid_entity_type` | Wrong EntitySet name (`Products` vs `Product`) | Check `$metadata` |
| Outbound `401/403` | Wrong destination credentials, expired OAuth secret | Fix the `ConsumedDestination` credential |
| Outbound timeouts | Slow target | Async (webhook/sync), increase timeouts, use a retry policy |
| Wrong language values | Missing `Accept-Language` / `Content-Language` | Send the header, or use `localizedAttributes` |

### Debug checklist

1. Check `$metadata`: is the field even in the IO?
2. Check the `InboundRequest` / `OutboundRequest` entry and its stored payload
3. Enable DEBUG for `de.hybris.platform.odata2services` / `integrationservices` / `outboundservices` locally
4. Reproduce with the same payload in Postman as the same user
5. Check interceptors and hooks that might throw

---

## 10. Real Project Flows

### Flow A: Product import from PIM

```
PIM ──(nightly export)──▶ CPI ──($batch, 500 products/changeset)──▶ /odata2webservices/InboundProduct/$batch
                                                                     │
                                         Pre-Persist hook: map PIM category codes, default approvalStatus
                                                                     │
                                         Product saved in STAGED catalog
                                                                     │
                                         Catalog sync job (Staged → Online) ──▶ Solr indexing
```

Key points: **write only to Staged**, then sync. Use `$batch` for throughput and keep changesets moderate (transaction size). Monitor `InboundRequest` errors and send an error report back to PIM.

### Flow B: Order export to S/4HANA

```
Customer places order (OCC) → order-process
  → action "sendOrderToErp": OutboundServiceFacade.send(order, "OutboundOrder", "s4OrderDestination")
      → CPI iFlow maps OData JSON → IDoc/BAPI/OData for S/4
  → wait node "waitForErpConfirmation"
S/4 → CPI → POST /odata2webservices/InboundOrderStatus/Orders  { code, status: "CONFIRMED" }
  → Post-Persist hook raises event "ErpOrderConfirmedEvent_<orderCode>"
  → order-process continues → consignments → shipping
```

### Flow C: Stock updates from warehouse (high frequency)

```
WMS → /odata2webservices/InboundStockLevel/StockLevels  (upsert by productCode + warehouse)
   → small payloads, many calls → keep the IO minimal (no expands), use $batch, no heavy hooks
```

### Flow D: Customer events to a marketing platform (webhooks)

```
Customer registered (Customer saved) → webhook (filter: only new customers with consent)
   → marketing/CDP endpoint
```

---

## 11. Performance and Best Practices

1. **Model minimal IOs.** Expose only what the partner needs; separate IOs per use case (`InboundProduct`, `InboundPrice`, `InboundStock`)
2. **Unique keys must be indexed** in the DB (they drive the upsert lookup)
3. **Use `$batch`** for bulk; tune changeset size (e.g. 100–500 items)
4. **Avoid deep `$expand`** on GET; page with `$top`/`$skip`
5. **Interceptors run on every save:** heavy interceptors make imports slow; consider session flags or dedicated import logic
6. **Write to Staged, sync to Online.** Never write product content directly to Online
7. **Disable success payload retention** in production; keep error payloads; clean up the monitoring items regularly
8. **Outbound:** go asynchronous (process actions with retries, outbound sync, webhooks); never call ERP synchronously inside an OCC request
9. **Idempotency:** design inbound so that a resend doesn't duplicate data (upsert by unique key helps)
10. **Version IOs** (`InboundProductV2`) when the contract changes incompatibly
11. **Source control:** export IO definitions to ImpEx and keep them in your project, not only in Backoffice

---

## 12. Integration API vs Other Options

| Option | When |
|--------|------|
| Integration API (OData) | Standard data replication with ERP/PIM/CPI; low code |
| OCC | Customer-facing, business-logic-heavy operations |
| Hot folders (CSV/ImpEx via files, `acceleratorservices` / cloud hot folders) | Very large file-based bulk loads (CCv2 cloud hot folders on Azure Blob) |
| Custom Spring REST controller | Very specific non-CRUD operations that don't fit OCC or OData |
| SAP Integration Suite (CPI) | Middleware in between: mapping, routing, protocol conversion (IDoc ↔ OData) |
| Kyma / SAP BTP extensions | Event-driven side-by-side microservices (Commerce events → Kyma functions) |

---

## 13. Interview Q&A

**Q1. What is the Integration API module?**
A low-code framework where you model Integration Objects (graphs of item types and attributes). Commerce automatically exposes them as OData v2 services for inbound CRUD and uses the same definitions to serialize outbound payloads to external systems.

**Q2. What is an Integration Object made of?**
`IntegrationObject` (the API), `IntegrationObjectItem` (each type, one of them the root), and `IntegrationObjectItemAttribute` (each exposed attribute, with unique/autoCreate flags and references to other IO items).

**Q3. How does the API decide between insert and update?**
It builds the `integrationKey` from the attributes marked `unique` (including nested references), looks the item up, then updates it if found or creates it otherwise. It works like ImpEx `INSERT_UPDATE`.

**Q4. What is `integrationKey`?**
An auto-generated OData key: the unique attribute values joined with `|`, e.g. `ECO-1001|Staged|electronicsProductCatalog`. It is used in URLs like `Products('...')`.

**Q5. How do you add custom logic to inbound requests?**
With a `PrePersistHook` (modify, validate or skip before save) or a `PostPersistHook` (after save), selected through the `Pre-Persist-Hook` / `Post-Persist-Hook` headers. Mandatory rules belong in interceptors.

**Q6. How do you send data to an external system?**
Model an outbound IO and configure a `ConsumedDestination` (URL + Basic/OAuth credential). Then call `OutboundServiceFacade.send(item, ioCode, destinationId)`, or use outbound sync (delta + cron) or webhooks (events).

**Q7. Outbound sync vs webhooks?**
Outbound sync is cron-based delta detection, suited to bulk master data with retries. Webhooks are event-driven (`ItemSavedEvent`), near real time, and suited to notifications.

**Q8. How is the inbound API secured?**
Basic auth with integration users in `integrationadmingroup` or the create/view/delete groups, plus type access rights; or OAuth through `InboundChannelConfiguration`. Always over HTTPS, with one technical user per system.

**Q9. How do you troubleshoot a failed integration?**
Check the `InboundRequest`/`OutboundRequest` monitoring (status, stored payload, error), validate against `$metadata`, replay in Postman as the same user, and check the logs for interceptor or hook errors.

**Q10. OCC vs Integration API: which would you use for an ERP price feed?**
The Integration API: it is data replication, standard OData, low code, supports `$batch`, and is monitored. OCC is for customer-facing business operations.

**Q11. How would you import 1 million products?**
Prefer file-based hot folders or ImpEx in batches for the initial load. For deltas, use the Integration API `$batch` with moderate changesets, write to Staged, minimal hooks and interceptors, unique-key indexes, and then catalog sync plus Solr indexing.

**Q12. How does Commerce integrate with S/4HANA?**
Through SAP Integration Suite (CPI) iFlows. Commerce uses outbound IOs and destinations to send orders and customers; S/4 sends master data, prices, stock and order statuses back through inbound IOs (OData). SAP also provides prebuilt integration extensions/IOs for S/4.

---

## 14. Summary

| Concept | Key class / config |
|---------|-------------------|
| Model | `IntegrationObject`, `IntegrationObjectItem` (root), `IntegrationObjectItemAttribute` (unique, autoCreate) |
| Inbound URL | `/odata2webservices/{IO}/{EntitySet}`, `$metadata`, `$batch` |
| Upsert key | `integrationKey` from unique attributes |
| Custom logic | `PrePersistHook`, `PostPersistHook` (request headers) |
| Inbound security | Basic auth + integration groups / OAuth via `InboundChannelConfiguration` |
| Destinations | `ConsumedDestination`, `Endpoint`, `DestinationTarget`, `BasicCredential` / `ConsumedOAuthCredential` |
| Outbound send | `OutboundServiceFacade.send(item, io, destination)` |
| Delta push | `OutboundChannelConfiguration` + stream config + `OutboundSyncCronJob` |
| Event push | `WebhookConfiguration` (`ItemSavedEvent`, filters) |
| Monitoring | `InboundRequest`, `OutboundRequest` (Backoffice Integration UI Tool) |

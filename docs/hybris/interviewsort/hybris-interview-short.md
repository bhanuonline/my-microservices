# SAP Commerce (Hybris) — Short Interview Q&A (All Topics)

> Quick revision sheet. Every answer is 1–3 lines. For details, see `../documents/<topic>/`.

## Contents
1. [Architecture & Basics](#1-architecture--basics)
2. [Extensions & Build](#2-extensions--build)
3. [Type System (items.xml)](#3-type-system-itemsxml)
4. [ImpEx](#4-impex)
5. [FlexibleSearch](#5-flexiblesearch)
6. [ServiceLayer, Models, Interceptors](#6-servicelayer-models-interceptors)
7. [Platform Services](#7-platform-services)
8. [Spring & Bean Override](#8-spring--bean-override)
9. [DTOs, Converters, Populators](#9-dtos-converters-populators)
10. [Facades, Controllers, Accelerator, Addons](#10-facades-controllers-accelerator-addons)
11. [Catalog, Product, Sync](#11-catalog-product-sync)
12. [Pricing](#12-pricing)
13. [Cart & Checkout](#13-cart--checkout)
14. [Promotions & Rule Engine](#14-promotions--rule-engine)
15. [Order Management & Fulfilment](#15-order-management--fulfilment)
16. [Business Process](#16-business-process)
17. [CronJobs](#17-cronjobs)
18. [Events, Cluster, Cache](#18-events-cluster-cache)
19. [Solr Search](#19-solr-search)
20. [CMS / WCMS / SmartEdit](#20-cms--wcms--smartedit)
21. [Users, Security, Access](#21-users-security-access)
22. [OCC, Spartacus, OAuth2](#22-occ-spartacus-oauth2)
23. [Integration API & Data Loading](#23-integration-api--data-loading)
24. [Backoffice](#24-backoffice)
25. [Performance](#25-performance)
26. [CCv2, Deployment, Testing, Debugging](#26-ccv2-deployment-testing-debugging)
27. [Tricky One-Liners](#27-tricky-one-liners)

---

## 1. Architecture & Basics

**Q: What is SAP Commerce?**
A Java/Spring e-commerce platform for B2C and B2B: product catalog, CMS, cart and checkout, orders, promotions, search and APIs. It is built from extensions on top of a core platform.

**Q: Main layers?**
Persistence (type system, DB) → ServiceLayer (models, services, DAOs) → Facades (DTOs) → Controllers (storefront MVC or OCC REST) → UI (JSP accelerator or Spartacus).

**Q: Jalo vs ServiceLayer?**
Jalo is the old persistence layer and is deprecated. The ServiceLayer uses Models + Spring services + interceptors. Always use the ServiceLayer.

**Q: What is a tenant?**
An isolated data set (`master`, `junit`). Real projects use `master`. `junit` is for integration tests.

**Q: What is HAC?**
The Hybris Administration Console: initialise/update, Groovy/FlexibleSearch console, cache, cluster, logging and config.

**Q: Initialise vs Update system?**
Initialise **drops all data** and recreates the schema + essential/project data. Update keeps the data and adds new types/attributes and selected ImpEx. Never initialise production.

**Q: Essential data vs project data?**
Essential data is the minimum the system needs (languages, currencies, users). Project data is sample/store data. Both are loaded from `resources/<ext>/import/` or `@SystemSetup`.

---

## 2. Extensions & Build

**Q: What is an extension?**
A module with its own `items.xml`, spring, beans, resources and web part. The platform = many extensions.

**Q: Key extension files?**
`extensioninfo.xml` (name, dependencies, web module), `project.properties`, `<ext>-items.xml`, `<ext>-beans.xml`, `<ext>-spring.xml`, and `localextensions.xml` (in config, the list of loaded extensions).

**Q: How do you create an extension?**
`ant extgen` (choose a template like `yempty`) or `ant modulegen` (accelerator module: core, facades, storefront, fulfilmentprocess, …).

**Q: Common ant targets?**
`ant clean all` (full build), `ant all`, `ant initialize`, `ant updatesystem`, `ant unittests`, `ant integrationtests`, `ant production`.

**Q: What does `requires-extension` do?**
It declares a dependency, which controls build and load order, so your spring overrides load after the original.

**Q: local.properties vs project.properties?**
`project.properties` holds the extension defaults. `config/local.properties` overrides them per environment. Read values with `configurationService`.

---

## 3. Type System (items.xml)

**Q: Main items.xml sections?**
`atomictypes`, `collectiontypes`, `enumtypes`, `maptypes`, `relations`, `itemtypes`.

**Q: Create a new type?**
`<itemtype code="X" extends="GenericItem" autocreate="true" generate="true">` with `<deployment table="..." typecode="..."/>`, then attributes.

**Q: Add an attribute to an OOTB type?**
`<itemtype code="Product" autocreate="false" generate="false">` + attribute, then build and update system.

**Q: autocreate / generate?**
`autocreate=true` creates a new type (false = extend an existing one). `generate=true` generates the Model/Jalo classes.

**Q: Why is a deployment table needed?**
Without it, the type is stored in its parent's table (for example `genericitems`), which is slow and crowded. Give new top-level types their own table, with a typecode > 10000.

**Q: Persistence types?**
`property` (stored in the DB), `dynamic` (calculated by an `attributeHandler`, not stored), `jalo` (legacy).

**Q: Relation vs collection type?**
A relation (1:n or m:n) is stored properly, in a link table or a FK, and can be queried. A collection type is stored as a comma-separated PK string in one column, so avoid it for big or searchable data.

**Q: Dynamic attribute example?**
`fullName` = firstName + lastName, calculated by a `DynamicAttributeHandler` bean.

**Q: Localized attribute?**
`type="localized:java.lang.String"`. It's stored in the `*lp` table, one row per language.

**Q: Can you remove an attribute or change its type easily?**
No. Update doesn't drop columns or convert types. You need a migration plan (a new attribute + data copy).

---

## 4. ImpEx

**Q: What is ImpEx?**
A CSV-like language to import and export data (INSERT, UPDATE, INSERT_UPDATE, REMOVE).

**Q: Example?**
```
INSERT_UPDATE Product; code[unique=true]; name[lang=en]; catalogVersion(catalog(id),version)[unique=true]
; P001 ; Shirt ; myProductCatalog:Staged
```

**Q: Common modifiers?**
`[unique=true]`, `[lang=en]`, `[default=...]`, `[translator=...]`, `[mode=append]`, `[dateformat=...]`, `[allownull=true]`.

**Q: Macros?**
`$catalogVersion=catalogVersion(catalog(id[default=$catalog]),version[default=Staged])[unique=true]`, reused across lines.

**Q: How do you run ImpEx?**
HAC → Console → ImpEx Import, `@SystemSetup`, `resources/<ext>/import`, Backoffice, the hot folder, or `importService` in code.

**Q: Scripting in ImpEx?**
Use the `#%groovy%` or `#%beanshell%` blocks and `impex.setLocale(...)`. Useful for conditional logic. Avoid heavy logic.

---

## 5. FlexibleSearch

**Q: What is FlexibleSearch?**
SQL-like queries on types, not tables. `{}` wraps types and attributes, and it is translated into real SQL.

**Q: Example?**
```sql
SELECT {p.pk} FROM {Product AS p} WHERE {p.code} = ?code
```

**Q: Subquery syntax?**
`{{ SELECT ... }}`.

**Q: Exclude subtypes?**
`{Product!}`.

**Q: Where do you write queries?**
In DAOs, using `flexibleSearchService.search(query)` or `searchUnique`.

**Q: Why always use parameters (`?code`)?**
For SQL injection safety and query cache reuse.

**Q: Paging?**
`query.setStart()`, `setCount()`, `setNeedTotal()`, or `PaginatedFlexibleSearchService`.

**Q: Search restrictions?**
WHERE filters added automatically per user or group (for example, a customer sees only their own orders). Disable them with `searchRestrictionService.disableSearchRestrictions()` inside `sessionService.executeInLocalView`.

**Q: GenericSearch vs FlexibleSearch?**
GenericSearch builds queries with an object API. FlexibleSearch is the string query language and the common choice.

---

## 6. ServiceLayer, Models, Interceptors

**Q: What is a Model?**
A generated POJO per type (`ProductModel`), managed by `ModelService`.

**Q: Create and save?**
`modelService.create(X.class)` → set fields → `modelService.save(x)`. Also `saveAll`, `remove`, `refresh`.

**Q: Interceptor types?**
`InitDefaults` (on create), `Prepare` (before save, adjust data), `Validate` (before save, throw on invalid), `Load` (after load), `Remove` (before remove).

**Q: Register an interceptor?**
An `InterceptorMapping` bean with `interceptor` + `typeCode`.

**Q: Prepare vs Validate?**
Prepare changes data (set a code, a timestamp). Validate only checks and throws `InterceptorException`.

**Q: Service vs DAO?**
A DAO holds only queries. A service holds business logic and calls DAOs. A facade calls services and converts to DTOs.

---

## 7. Platform Services

**Q: Most-used services?**
`ModelService`, `FlexibleSearchService`, `UserService`, `SessionService`, `ConfigurationService`, `CatalogVersionService`, `CommonI18NService`, `EventService`, `MediaService`, `KeyGenerator`.

**Q: Run code as admin / without restrictions?**
`sessionService.executeInLocalView(new SessionExecutionBody(){...}, userService.getAdminUser())`.

**Q: Read a property?**
`configurationService.getConfiguration().getString("key", "default")`.

**Q: Generate order numbers?**
A `KeyGenerator` (`orderCodeGenerator`) backed by a `NumberSeries`.

---

## 8. Spring & Bean Override

**Q: Override an OOTB bean?**
Extend `DefaultX`, then in your extension's spring.xml use `<alias name="customX" alias="x"/>` + `<bean id="customX" parent="defaultX" class="..."/>`. Your extension must `requires-extension` the original.

**Q: Why aliases?**
Consumers inject the alias, so the implementation can be swapped without touching them.

**Q: Add to an OOTB list or map?**
`listMergeDirective`, `mapMergeDirective`, or `modifyPopulatorList` for converters.

**Q: Core vs web context?**
Core: services, facades. Web (child context): controllers, filters, interceptors. A web bean must be overridden in the web context.

**Q: Override works locally but not on the server?**
Usually load order: `requires-extension` is missing. Also check that the spring file is registered and the extension is in `localextensions.xml`.

---

## 9. DTOs, Converters, Populators

**Q: Why DTOs?**
Facades must not expose Models (DB-bound, lazy). DTOs are generated from `*-beans.xml`.

**Q: Converter vs populator?**
A converter creates the target and runs a list of populators. A populator copies one group of fields.

**Q: Add a field to the PDP?**
items.xml attribute → `ProductData` in beans.xml → populator → `modifyPopulatorList` on `productConverter` (or a `ProductOption`) → JSP/Spartacus. For OCC, also add it to `ProductWsDTO` + `fieldSetLevelMapping`.

**Q: Configurable populators?**
`getProductForCodeAndOptions(code, [BASIC, PRICE, STOCK])`. Only the requested option populators run, which is faster.

**Q: Modifiable vs configurable populator?**
Modifiable (`modifyPopulatorList`): add or remove a populator in a converter's **fixed list**, so it always runs. Configurable (`productConfiguredPopulator` + `configurablePopulatorModification`): an **option → populators map**, and only the `ProductOption`s the caller passes run. Use modifiable for cheap fields needed everywhere, and configurable for expensive or page-specific fields.

**Q: Reverse populator?**
Data → Model, for forms and APIs (for example addresses). It never saves; the service saves.

**Q: Data → WsDTO in OCC?**
The DataMapper (Orika) with the `fields` parameter (BASIC/DEFAULT/FULL).

---

## 10. Facades, Controllers, Accelerator, Addons

**Q: What is the accelerator?**
A template storefront (`yacceleratorstorefront`) plus modules for B2C/B2B. You generate your own copy with `modulegen`.

**Q: What is an addon?**
An extension that adds storefront features (JSP, controllers, web beans) without editing the storefront. Install it with `ant addoninstall -Daddonnames=x -DaddonStorefront.yacceleratorstorefront=mystorefront`.

**Q: Storefront request flow?**
Filters (site, session, cart restore) → Spring MVC controller → facade → service → DAO, then JSP + CMS components for rendering.

**Q: Accelerator vs Spartacus?**
The accelerator is a server-rendered JSP storefront (deprecated direction). Spartacus is an Angular SPA that calls OCC, and is the recommended approach.

---

## 11. Catalog, Product, Sync

**Q: Catalog vs catalog version?**
A catalog (product or content) has versions: **Staged** (editing) and **Online** (live). Every product belongs to a catalog version.

**Q: Catalog synchronisation?**
A sync job copies Staged → Online for the changed items. Configure root types and attributes. Run it from Backoffice or a CronJob.

**Q: Why do my changes not show on the site?**
You edited Staged and didn't sync, or the cache or Solr index isn't updated yet.

**Q: Variants?**
A base product + `VariantProduct` subtypes (for example `ApparelSizeVariantProduct`) with variant attributes (size, colour). Only variants are sellable.

**Q: Classification?**
Flexible features (a ClassificationSystem → classes → attributes) assigned to categories without changing items.xml. Read with `classificationService`.

**Q: Category structure?**
Categories with `supercategories`. A product links to categories, and a category can link to a classification class.

**Q: Media?**
A `MediaModel` in a `MediaContainer` with `MediaFormat`s. Stored in a media storage (local, S3, Azure Blob).

---

## 12. Pricing

**Q: How are prices stored?**
`PriceRow` (product/productGroup, user/userGroup, currency, unit, minQty, dates, price, net). This is the Europe1 model.

**Q: How is a price picked?**
The Europe1 price factory matches product, user group, currency, quantity and date, and the most specific row wins.

**Q: Discounts and taxes?**
`DiscountRow` and `TaxRow`, with user price groups, user discount groups and user tax groups.

**Q: Custom pricing (for example from ERP)?**
Override `priceService`/`PriceFactory`, or use the commerce price service with a custom strategy. Cache the results.

**Q: Net vs gross?**
Controlled by `BaseStore.net`. B2B is usually net, B2C gross.

---

## 13. Cart & Checkout

**Q: Cart service?**
`CartService` (session cart), `CommerceCartService` (add/update with validations and hooks), and `CartFacade` on top.

**Q: Add-to-cart flow?**
`CartFacade.addToCart` → `CommerceCartService.addToCart` → `CommerceAddToCartStrategy` (stock check, merge entries, hooks) → `calculationService.calculate`.

**Q: Anonymous cart merge on login?**
`CartRestorationStrategy` / `commerceCartService.mergeCarts` restores the anonymous cart and merges it into the user's saved cart.

**Q: Checkout steps?**
Delivery address → delivery mode → payment → review → place order. Each step is validated.

**Q: Place order flow?**
`CheckoutFacade.placeOrder` → `CommerceCheckoutService.placeOrder` → cart cloned into an `OrderModel` → `SubmitOrderEvent` → the order business process starts.

**Q: Cart calculation?**
`calculationService.calculate(cart)`: prices, discounts, taxes, delivery cost, totals. Promotions are applied through the promotion engine.

**Q: Hooks?**
`CommerceAddToCartMethodHook`, `CommercePlaceOrderMethodHook`, and others: extension points before/after, without overriding strategies.

---

## 14. Promotions & Rule Engine

**Q: Promotion engine?**
Rule-based promotions (`promotionengineservices`) on top of the **Drools** rule engine. Rules are built in Backoffice with conditions + actions.

**Q: Flow?**
Promotion rule (Backoffice) → compile into a Drools rule (DRL) → publish to a rule engine module → at cart calculation, facts (RAO objects) are evaluated → actions applied (discounts, free gift).

**Q: What are RAOs?**
Rule-Aware Objects (`CartRAO`, `OrderEntryRAO`): lightweight copies of the cart that are given to Drools.

**Q: Custom condition or action?**
Define a `RuleConditionDefinition` / `RuleActionDefinition` (ImpEx), a translator (condition → DRL), an action strategy, and RAO population if new data is needed.

**Q: Vouchers?**
A serial or single-code voucher, linked to a promotion through a "qualifying coupon" condition (`couponservices`).

**Q: Rule not applying?**
Check that it's published to the right module, its status, the dates, the website/promotion group, the priority and stackability, and that the RAO data is present.

---

## 15. Order Management & Fulfilment

**Q: Order statuses?**
`OrderStatus` (CREATED, PAYMENT_CAPTURED, COMPLETED, CANCELLED…) and `ConsignmentStatus` per shipment.

**Q: Consignment?**
The part of an order shipped from one warehouse. The order process splits the order into consignments.

**Q: Cancel or return?**
`OrderCancelService` (full or partial) and `ReturnService` / the return process (`ReturnRequest`, refund).

**Q: OMS?**
The Order Management module: sourcing (choosing the warehouse), allocation, and the warehousing/ASM flows.

---

## 16. Business Process

**Q: What is it?**
A persisted, async, multi-step flow defined in XML (`action`, `wait`, `notify`, `split`/`join`, `end`) and run by the task engine.

**Q: Create and start?**
`businessProcessService.createProcess(code, "order-process")` → set data → save → `startProcess`.

**Q: Action base classes?**
`AbstractSimpleDecisionAction` (OK/NOK), `AbstractProceduralAction` (always OK), `AbstractAction` (custom transitions).

**Q: Resume a waiting process?**
`businessProcessService.triggerEvent(processCode + "_EventName")`, optionally with a choice. Add a `<timeout>`.

**Q: Temporary error?**
Throw `RetryLaterException` with a delay. For a real error, restart with `restartProcess(process, "actionId")`.

**Q: Register the XML?**
A `ProcessDefinitionResource` bean.

**Q: Business process vs workflow?**
A process is system-driven. A workflow is human-driven (Backoffice tasks).

---

## 17. CronJobs

**Q: Create a CronJob?**
Job class extends `AbstractJobPerformable<CronJobModel>` and `perform()` returns a `PerformResult(CronJobResult, CronJobStatus)`. Spring bean `parent="abstractJobPerformable"`. ImpEx for `ServicelayerJob` + `CronJob` + `Trigger`.

**Q: Trigger?**
A cron expression (`0 0 2 * * ?`) or an interval.

**Q: Custom parameters?**
Create a CronJob subtype in items.xml with extra attributes.

**Q: Abort a CronJob?**
Override `isAbortable()` to return true and check `clearAbortRequestedIfNeeded(cronJob)` in loops.

**Q: Run on a specific node?**
`CronJob.nodeID` or node groups (`nodeGroup`).

---

## 18. Events, Cluster, Cache

**Q: Create an event?**
Event `extends AbstractEvent`. Listener `extends AbstractEventListener<T>` with `onEvent`, as a bean with `parent="abstractEventListener"`. Publish with `eventService.publishEvent`.

**Q: Sync or async?**
Plain events are sync (same thread and transaction). `ClusterAwareEvent` events are async and can go to other nodes.

**Q: Send to all nodes?**
Implement `ClusterAwareEvent` and return true from `canPublish(PublishEventContext)`. The payload must be serialisable (PKs and codes).

**Q: Publish after commit?**
`TransactionAwareEvent` with `publishOnCommitOnly()=true`.

**Q: Platform cache?**
A region cache per node (entity, query, typesystem). It is invalidated on all nodes automatically on save.

**Q: Configure the platform cache?**
`regioncache.entityregion.size`, `regioncache.querycacheregion.size`, `*.evictionpolicy` (LRU/LFU/FIFO). Tune using the hits and evictions in HAC → Monitoring → Cache.

**Q: Create a custom cache?**
Hybris way: a `CacheKey` (type code, tenant, `equals`/`hashCode`) + an `EHCacheRegion` bean with `handledTypes`, used with `cacheController.getWithLoader(key, loader)`. Simple way: Spring `@Cacheable` with a JCache/ehcache manager and a TTL. Both are per node.

**Q: Clear a custom cache on all nodes?**
A cluster-aware "clear cache" event, with a listener on each node that clears its local cache. HAC clear cache affects only one node.

**Q: Cluster config?**
`clustermode=true`, a unique `cluster.id`, JGroups (TCP/UDP), `cluster.node.groups`. Check with the HAC cluster ping.

---

## 19. Solr Search

**Q: How does search work?**
Products are indexed into Solr. Search, facets and sorting are answered by Solr (not the DB), and the PLP/search page uses the Solr results.

**Q: Main config?**
`SolrFacetSearchConfig` → `SolrIndexedType` (Product) → `SolrIndexedProperty` (name, price, category, facets) + `SolrServerConfig` + `SolrSearchQueryTemplate`.

**Q: Full vs update index?**
A full index rebuilds everything (nightly). An update/delta index covers the changed items (frequent CronJob). There is also partial update per property.

**Q: Custom indexed field?**
A `SolrIndexedProperty` + a `FieldValueProvider` (or a value resolver) bean that computes the value.

**Q: Price changed, but the PLP shows the old price?**
The update query checks only `Product.modifiedtime`, and a PriceRow/StockLevel change doesn't touch the product. Extend the update query with joins, or trigger a (partial) update for those PKs.

**Q: Where does PLP data come from?**
Solr (`SearchResultValueData`, fields with `includeInResponse`), converted by `commerceSearchResultProductConverter`. Not the DB.

**Q: Product changed but not visible in search?**
The index isn't updated (run the update/full index), the item isn't synced to Online, or the property isn't indexed.

**Q: Boosting / relevance?**
Search profiles and boost rules (`adaptivesearch`), plus the query template's field boosts.

---

## 20. CMS / WCMS / SmartEdit

**Q: CMS structure?**
`ContentCatalog` → `ContentPage` (uses a `PageTemplate`) → `ContentSlot`s → `CMSComponent`s.

**Q: Custom component?**
1. items.xml: extend `SimpleCMSComponent`.
2. JSP, or a renderer/controller (`AbstractCMSComponentController`).
3. Add the component type to valid slot types.
4. For Spartacus, map the component typecode to an Angular component.

**Q: How is a page resolved?**
By page label/URL, or by the product/category page template and restrictions (`CMSRestriction`: time, user group, category).

**Q: SmartEdit?**
WYSIWYG editing of CMS content on the Staged content catalog. Sync to Online to publish.

---

## 21. Users, Security, Access

**Q: User types?**
`Employee`, `Customer` (B2C), `B2BCustomer` (with a `B2BUnit`), and `UserGroup`s.

**Q: Anonymous user?**
The `anonymous` customer, used for guests before login.

**Q: Password encoding?**
`PasswordEncoderService` with `pbkdf2` (default) or `bcrypt`.

**Q: Storefront login?**
Spring Security: `AcceleratorAuthenticationProvider` + `UserDetailsService`, then the cart is restored and merged.

**Q: Access rights?**
Type and attribute permissions (read, change, create, remove) per group in Backoffice/ImpEx, plus search restrictions for row-level filtering.

**Q: Backoffice access?**
The user must be in a group with backoffice login rights (for example `backofficeadmingroup`) and have a principal-specific perspective config.

**Q: Customer support agent?**
ASM (Assisted Service Module): an agent logs in and acts on behalf of a customer (`asagentgroup`).

---

## 22. OCC, Spartacus, OAuth2

**Q: What is OCC?**
The Omni Commerce Connect REST API (`/occ/v2/{baseSiteId}/...`) from `commercewebservices`.

**Q: OCC request flow?**
Filters (base site, user, cart, language, currency) → OAuth2 security → controller → facade → DataMapper → WsDTO JSON.

**Q: Custom OCC endpoint?**
In an OCC extension (`yocc` template): a controller with `@Controller` and `@RequestMapping("/{baseSiteId}/...")`, `@Secured`, a facade call, then `dataMapper.map(data, XWsDTO.class, fields)`.

**Q: Override an OOTB endpoint?**
`@RequestMappingOverride` on your controller method.

**Q: OAuth2 grant types?**
`password` (login), `client_credentials` (trusted client / anonymous), `refresh_token`, `authorization_code`.

**Q: Token endpoint?**
`/authorizationserver/oauth/token`. Clients are configured as `OAuthClientDetails` via ImpEx.

**Q: `current` vs `anonymous` in URLs?**
`/users/current` is the logged-in user (from the token). `/users/anonymous` is a guest cart.

**Q: Spartacus?**
An Angular storefront that talks only to OCC. CMS-driven layouts. Customise by mapping CMS components and extending services.

---

## 23. Integration API & Data Loading

**Q: Integration API?**
You define Integration Objects (which types and attributes to expose), which are then available as OData at `/odata2webservices/{IO}`.

**Q: Inbound vs outbound?**
Inbound: an external system posts OData into Commerce. Outbound: Commerce sends data out (`OutboundServiceFacade`, outbound sync, webhooks).

**Q: Outbound sync?**
Change detection (deltadetection) plus a CronJob that sends changed items through an Integration Object to a destination.

**Q: Webhooks?**
Send an Integration Object payload to a URL on item save events.

**Q: Hot folder?**
Drop CSV files into a folder (or Azure blob in CCv2), and Spring Integration converts them to ImpEx and imports them. Used for bulk product, price and stock loads.

**Q: Integration with S/4HANA?**
Usually through SAP CPI (Cloud Integration): Commerce outbound IO → CPI → S/4 (IDoc/OData), and back the other way.

---

## 24. Backoffice

**Q: Backoffice customisation?**
`*-backoffice-config.xml` (widgets: list view, editor area, explorer tree, wizards) in a backoffice extension.

**Q: Add an attribute to the editor area?**
`<context type="Product" component="editor-area" merge-by="type">` → `<editorArea:section>` → `<editorArea:attribute qualifier="x"/>`.

**Q: Reset the Backoffice config after changes?**
Use F4 admin mode → reset everything, or set `backoffice.cockpitng.reset.triggers=start,login` in dev.

**Q: Custom action button?**
A CockpitNG action definition (`definition.xml` + an action class implementing `CockpitAction`).

---

## 25. Performance

**Q: Slow page, where do you look first?**
DB queries (N+1, missing indexes, unparameterised queries), heavy populators in loops, remote calls without cache, cache sizes, Solr vs DB use.

**Q: Common fixes?**
- Use Solr for listings.
- Use `ProductOption` to load less.
- Use `saveAll` and batches.
- Add DB indexes in items.xml (`<indexes>`).
- Use paged queries.
- Cache remote results.
- Move work to async (events or processes).

**Q: Big data CronJob?**
Page through data, use `modelService.detach` or session clear to free memory, use batches, and run it on a background node group.

**Q: Monitoring tools?**
HAC (cache stats, JDBC logging, thread dumps), Dynatrace in CCv2, and the slow-query log.

---

## 26. CCv2, Deployment, Testing, Debugging

**Q: CCv2 build?**
`manifest.json` defines extensions, aspects (`accstorefront`, `backoffice`, `backgroundProcessing`, `api`), properties and webapps. Build in the Cloud Portal → deploy to an environment.

**Q: Aspects?**
Node types with their own webapps and properties. For example, `backgroundProcessing` runs CronJobs and the task engine.

**Q: Deployment data migration modes?**
`NONE`, `UPDATE` (update system), `INITIALIZE` (never in prod).

**Q: Tests?**
- `@UnitTest`: JUnit + Mockito, no platform.
- `@IntegrationTest`: `ServicelayerTransactionalTest`, junit tenant.
- Spock/Groovy for OCC.
- Run with `ant unittests` / `integrationtests`.

**Q: Debug locally?**
`./hybrisserver.sh debug` (port 8000) and attach the IDE. Use the HAC Groovy console to call beans live.

**Q: Logs?**
`log4j2` properties per package. Change levels at runtime in HAC → Platform → Logging. In CCv2, use Kibana/OpenSearch.

---

## 27. Tricky One-Liners

| Question | Answer |
|---|---|
| Changes not visible on the site? | Staged vs Online: run sync, then re-index Solr / clear the custom cache |
| HAC clear cache on a 4-node cluster? | Clears one node only; use a cluster-aware event |
| Bean override ignored? | Missing `requires-extension`, so the load order is wrong |
| Field null on the PDP? | Populator not registered for that converter/option |
| Field missing in OCC? | Not in the WsDTO or in `fieldSetLevelMapping` |
| Customer sees another's order? | Search restrictions disabled or not configured |
| Where do queries go? | DAO |
| Facade returns a Model? | Never; always a DTO |
| Save in a populator? | Never |
| Long work after Place Order? | Event → business process, not sync in the request |
| Process waiting forever? | Add a `<timeout>` to the `<wait>` |
| Need committed data in a listener? | `TransactionAwareEvent` |
| Collection type vs relation? | Relation for anything big or searchable |
| Initialise in production? | Never; use update |
| Remove an attribute via update? | Not possible; plan a migration |
| Promotion not firing? | Not published / wrong website / dates / priority |
| Product not in search? | Not indexed / not synced / property not indexed |
| Run code as admin? | `sessionService.executeInLocalView(..., adminUser)` |
| Price lookup model? | Europe1 PriceRow: product + user group + currency + qty + date |
| Order number generation? | `KeyGenerator` / NumberSeries |

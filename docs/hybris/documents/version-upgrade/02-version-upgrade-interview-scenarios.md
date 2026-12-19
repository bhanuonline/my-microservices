# Hybris 6.2 → 2211-jdk21: Interview Scenarios

## 30-second answer

**"You worked on 6.2. What do you know about the latest version?"**

> "The current version is SAP Commerce Cloud **2211**, now on the **2211-jdk21** line with Java 21 and Spring 6. Since 2211, SAP doesn't ship big versions anymore. It ships monthly update releases instead. The core I worked with in 6.2 is still the same: type system, ServiceLayer, Impex, converters and populators, cronjobs, Solr and promotions. What changed is around it. It runs on **CCv2** with manifest.json and aspects. The storefront is headless, with **Composable Storefront** (Spartacus) over **OCC**. Data Hub was replaced by the **Integration API**. hMC and the cockpits are gone, so it's Backoffice and SmartEdit now. And the jdk21 line moved from `javax` to `jakarta`."

## 2-minute story

> "My hands-on project was Hybris 6.2: an accelerator-based B2C site on-premise. I built custom item types, populators, cronjobs, Solr value providers and promotion rules, and Data Hub flows to SAP ERP.
>
> Since then I've caught up on the newer versions. The biggest change for a developer is **CCv2**. You don't deploy to servers anymore. You push to Git, create a build in the Cloud Portal from `manifest.json`, and deploy to d1, s1 or p1 with *migrate data* and a rolling update or recreate. The app is split into **aspects**: `api` for OCC, `backoffice`, and `backgroundProcessing` for cronjobs, so each one scales separately. Logs come from OpenSearch and Dynatrace, not SSH.
>
> Frontend is now **headless**. The JSP accelerator is deprecated, and Composable Storefront in Angular calls **OCC v2**. Customization goes into an OCC extension on top of `commercewebservices` instead of copying `ycommercewebservices`. Integration moved from Data Hub to the **Integration API**: integration objects exposed as OData, plus outbound sync and webhooks, usually with SAP CPI in the middle.
>
> On the platform side, Jalo logic belongs in interceptors (ServiceLayer Direct), hMC config becomes Backoffice config, and with **2211-jdk21** we're on Java 21 and Spring 6, so `javax.servlet` becomes `jakarta.servlet`. I've practised this locally: OCC extension, an integration object, and the jakarta migration. My core Hybris knowledge transfers directly."

---

## Scenario Q&A

**Q1. Which is the latest SAP Commerce version, and why is it still called 2211?**
2211, specifically the **2211-jdk21** line, with monthly updates (2211-jdk21.x). Since 2211 SAP uses **continuous innovation**: one version plus regular backward-compatible update releases, instead of a new major version every year. Big platform changes come as a framework update line with a deadline. For JDK 21 the adoption date was 31 Aug 2026.

**Q2. What's different between 2211 and 2211-jdk21?**
Same features, new framework: **Java 21, Spring 6, Tomcat 10.1, Jakarta EE** (`jakarta.*` packages), and Spring Security 6. Custom code that uses `javax.servlet`, `javax.validation`, `javax.annotation`, old Spring Security APIs or non-Jakarta libraries must be migrated.

**Q3. You have a custom filter from 6.2. It fails to compile on 2211-jdk21. Why?**
It imports `javax.servlet.Filter`/`HttpServletRequest`. Tomcat 10.1 and Spring 6 use `jakarta.servlet.*`. Change the imports, and also check third-party libs, because a lib compiled against `javax.servlet` fails at runtime with `ClassNotFoundException`/`NoClassDefFoundError`.

**Q4. How do you deploy in CCv2?**
Commit to Git → Cloud Portal → **Build** (from branch/tag; SAP runs the build from `manifest.json`) → **Deploy** the build to an environment, choosing the data migration mode (none / migrate data = updatesystem / initialize) and the deployment mode (rolling update / recreate). Check logs in OpenSearch, then smoke test.

**Q5. When do you choose Recreate instead of Rolling update?**
When old and new pods can't run against the same DB at the same time, e.g. breaking type-system changes (removed or retyped attributes) or big data migrations. Rolling update is for zero-downtime releases with additive changes.

**Q6. Where does `localextensions.xml` go in CCv2?**
`manifest.json` → `extensions` list (or `useConfig.extensions` pointing to a file). The build generates `localextensions.xml`. Properties go in `manifest.json` / `useConfig.properties` per aspect and persona, and secrets go in Cloud Portal environment properties.

**Q7. A cronjob is slowing down storefront traffic in CCv2. What do you do?**
Run it on the **`backgroundProcessing`** aspect. Set `cluster.node.groups` on that aspect and the `nodeGroup` on the cronjob/trigger, so `api` and storefront pods never pick it up.

**Q8. How do you debug a production issue without SSH?**
OpenSearch/Kibana logs filtered by aspect and pod, **Dynatrace** for traces and slow SQL, HAC (thread dumps, FlexibleSearch console, Groovy if allowed), Cloud Portal for pod restarts and deployments. Reproduce on s1 with a prod-like DB copy.

**Q9. The business wants a new field on the PDP. You're on Composable Storefront. What's the backend work?**
Add the attribute (`items.xml`) → populate it into `ProductData` (populator) → add it to `ProductWsDTO` (`*-beans.xml` in the OCC extension) → field mapping/`fields` level (DEFAULT/FULL) → Spartacus requests it via `fields` and shows it in an Angular component. If it's searchable, add a Solr indexed property too.

**Q10. In 6.2 you copied ycommercewebservices. What do you do now?**
Use OOTB `commercewebservices` and create an **OCC extension** (`ant extgen`, template `yocc`). Add controllers, WsDTOs and populators there, and use bean overrides or `@RequestMappingOverride` to change OOTB behaviour. That way updates from SAP aren't blocked by a copied template.

**Q11. How do you replace Data Hub for product import from S/4HANA?**
Integration API: define an **Integration Object** (e.g. `InboundProduct`: Product, Category, Catalog, Unit) in Backoffice, and CPI posts OData to `/odata2webservices/InboundProduct/Products`. Use pre-persist hooks for custom logic, and the Integration monitoring in Backoffice for errors.

**Q12. How do you send orders to an external OMS in the new versions?**
**Outbound sync** (delta detection on the Order integration object + cronjob, sends to a consumed destination) or **webhooks** (an `OrderPlacedEvent` triggers a POST of the integration object payload). For guaranteed delivery and mapping, route through SAP CPI.

**Q13. hMC is gone. Your 6.2 extension had an `hmc.xml` for a custom type. What now?**
Create `*-backoffice-config.xml` in a backoffice extension: editor area (tabs/sections/attributes), list view columns, advanced search, create wizard. Build, then redeploy Backoffice config (or reset everything) in Backoffice.

**Q14. Your 6.2 code put logic in a Jalo class setter. After the upgrade it doesn't run. Why?**
**ServiceLayer Direct**: `modelService.save()` no longer goes through Jalo, so Jalo overrides are skipped. Move the logic to a **PrepareInterceptor/ValidateInterceptor**, or to a **DynamicAttributeHandler** for computed attributes.

**Q15. How would you plan an upgrade from 6.2 to 2211-jdk21?**
Assess (custom extensions, Jalo, hMC, Data Hub, accelerator, libs) → follow SAP upgrade guides for each major in between → code fixes (removed extensions, Jalo → interceptors, Java 8 → 21, `javax` → `jakarta`, Spring 6, OCC extension) → `updatesystem` on a prod DB copy → CCv2 setup (manifest, aspects, media to blob, DB migration) → regression and performance tests → cutover with a content freeze. Storefront: keep accelerator short term, plan Composable Storefront.

**Q16. Is the accelerator storefront still supported?**
It's **deprecated**. Existing sites still run on the `accstorefront` aspect, but there's no new investment in it. SAP's strategic storefront is Composable Storefront. New projects go headless. For jdk21, JSP code also needs the jakarta migration.

**Q17. What Java 21 features would you use in Hybris code?**
Text blocks for FlexibleSearch queries, records for internal value objects (not for generated models/DTOs), switch expressions and pattern matching for type checks, `var`, sequenced collections, and virtual threads for many blocking outbound calls, used carefully with Hybris session/tenant context.

**Q18. Why is the `api` aspect separate from `backoffice`?**
Different load patterns and scaling. Shopper traffic through OCC autoscales, while Backoffice has few heavy users with big sessions. Separating them means a Backoffice export can't slow checkout, and each can have its own properties and webapps.

**Q19. What is Adaptive Search, and why does it matter now?**
A Backoffice tool for merchandisers to boost/bury/promote products and configure facets and sorts per search profile (global, category, catalog) without code. Many 6.2-era custom boosting hacks should be replaced by it.

**Q20. What stays the same, so you can be productive from day one?**
`items.xml` and the type system, ModelService/FlexibleSearch, interceptors, Spring XML and bean overriding, facades, converters and populators, Impex, cronjobs, business processes, catalog sync, Solr config model, promotion rule engine, the cache and the event system.

---

## Rapid-fire

| Question | Answer |
|----------|--------|
| Latest version (Dec 2026)? | SAP Commerce Cloud **2211-jdk21** (monthly updates 2211-jdk21.x) |
| Java version? | **Java 21** (2211 was Java 17; 6.2 was Java 8) |
| Spring version? | **Spring 6** (6.2 was Spring 4) |
| Servlet container? | **Tomcat 10.1** (Jakarta) |
| Package rename? | `javax.servlet` → `jakarta.servlet` (also validation, annotation, xml.bind) |
| JDK 21 adoption deadline? | **31 Aug 2026** |
| Release model since 2211? | Continuous innovation: one version, monthly updates |
| Where is the version set in CCv2? | `commerceSuiteVersion` in `manifest.json` |
| CCv2 environments? | d1 (dev), s1 (staging), p1 (production) |
| CCv2 aspects? | api, backoffice, backgroundProcessing, accstorefront, admin |
| Logs in CCv2? | OpenSearch/Kibana; APM in Dynatrace |
| Media in CCv2? | Azure Blob storage |
| Hot folders in CCv2? | Cloud Hot Folders (Azure Blob) |
| Storefront today? | Composable Storefront (Spartacus, Angular) over OCC |
| Accelerator status? | Deprecated |
| OCC base extension? | `commercewebservices` + your OCC extension (`yocc` template) |
| OCC version? | v2 only |
| OAuth endpoint? | `/authorizationserver/oauth/token` |
| Data Hub replacement? | Integration API (Integration Objects, OData v2) |
| OData URL? | `/odata2webservices/{IntegrationObject}` |
| Push data out? | Outbound sync, webhooks |
| Middleware to S/4? | SAP Integration Suite (CPI) |
| hMC replacement? | Backoffice |
| WCMS cockpit replacement? | SmartEdit |
| Jalo logic replacement? | Interceptors / DynamicAttributeHandler (ServiceLayer Direct) |
| Merchandising search tuning? | Adaptive Search |
| Side-by-side extensions? | SAP BTP / Kyma with Commerce events |
| Storefront library version line? | Composable Storefront 221121.x |

# Hybris 6.2 → SAP Commerce Cloud 2211-jdk21: Deep Dive

> Written December 2026. SAP ships monthly update releases, so check the SAP Help Portal release notes for the exact latest patch number (e.g. 2211-jdk21.2x) before an interview.

---

## 1. Version Timeline

| Version | Approx. year | What to remember |
|---------|--------------|------------------|
| **6.0 – 6.2** | 2016 – 2017 | **You are here.** Java 8, Spring 4, JSP Accelerator, Backoffice + legacy cockpits, Data Hub, on-premise or CCv1 |
| 6.3 – 6.7 | 2017 – 2018 | SmartEdit grows, Adaptive Search, Personalization, Backoffice improvements; last "6.x" numbered releases |
| **1808 / 1811** | 2018 | New **YYMM** naming. Integration API (Integration Objects, OData) appears. **CCv2** (Commerce Cloud in the public cloud) starts |
| **1905** | 2019 | **Java 11**, Spring 5. **Spartacus** 1.0 released for it. OCC extension concept. Legacy cockpits/hMC gone |
| **2005** | 2020 | Use `commercewebservices` directly + OCC extensions (no more copying `ycommercewebservices`) |
| 2011 / 2105 | 2020 – 2021 | Webhooks, outbound sync improvements, more Backoffice/SmartEdit features |
| **2205** | 2022 | **Java 17**. Accelerator storefront deprecated. Spartacus renamed **Composable Storefront** |
| **2211** | Nov 2022 | **Last "big" version.** From here: **continuous innovation** — monthly update releases `2211.1`, `2211.2`, … `2211.4x` |
| **2211-jdk21** | Sept 2025 → | **Current line.** Java 21, **Spring 6**, Tomcat 10.1, **jakarta.\*** namespace. Updates `2211-jdk21.1`, `.2` … `.2x` |

Key dates for the JDK 21 move: SAP set **31 August 2026** as the adoption date for `2211-jdk21`. After that, new builds on the Java 17 line are blocked in CCv2. So in December 2026, **every CCv2 project should be on 2211-jdk21**.

The matching storefront line is **Composable Storefront 221121.x**, e.g. 221121.18 supports 2211-jdk21.10 to .18.

> Exact feature-to-release mapping above is approximate. In an interview, saying "around 1905" or "since the 2005 release" is fine. Nobody expects the exact patch.

### Why is the latest still called "2211"?

**Continuous innovation model.** Before 2211, SAP shipped a new major version about every 6–12 months (1905, 2005, 2011, 2105, 2205), and every upgrade was a project. From 2211 onward:

- There is **one** version: 2211
- SAP ships **update releases** roughly every month: new features (behind feature toggles where risky), bug fixes and security patches
- Updates are **backward compatible**, so you take them like patches instead of running an upgrade project
- Big platform changes (like JDK 21 + Spring 6) come as a **framework update** with a separate line (`2211-jdk21`) and a deadline

---

## 2. What Did NOT Change (your 6.2 skills still apply)

Say this clearly in interviews. Roughly 70% of day-to-day backend work is the same.

| Area | Still the same |
|------|----------------|
| Type system | `*-items.xml`, itemtypes, relations, enums, deployment tables, `ant all` generates models |
| ServiceLayer | `ModelService`, `FlexibleSearchService`, `SessionService`, `UserService`, … |
| Interceptors | Prepare / Validate / Remove / Load / Init-Defaults interceptors |
| Facades & DTOs | Facades, `*-beans.xml`, Converters + Populators, `ConfiguredPopulator` |
| Spring | `*-spring.xml`, aliases for bean override, `<bean parent=…>` |
| Impex | Same syntax, still used for essential/project data |
| CronJobs / Business Process | `AbstractJobPerformable`, `process.xml` definitions, actions |
| Promotions | Rule engine (Drools based), Promotion Rules in Backoffice |
| Solr | `SolrFacetSearchConfig`, value providers, full/update index |
| Catalog | Staged/Online, catalog sync, catalog versions |
| Cache, events, tenants | Region cache, `EventService`, cluster events |
| Build | `ant` build system, extension structure (`extensioninfo.xml`, `localextensions.xml`) |

---

## 3. CCv2 — The Biggest Change for a 6.2 Developer

In 6.2 you usually had servers (on-premise or CCv1, managed by SAP or a hoster): you could SSH, copy WARs/zips, tail `console.log`, run `ant` on the box.
In **CCv2** (SAP Commerce Cloud in the public cloud) **you never touch a server**. Everything runs in **Kubernetes on Azure** (or other hyperscalers), driven by the **Cloud Portal**.

```
 Git repo (your code + manifest.json)
        │  Cloud Portal: "Create Build" (branch/tag)
        ▼
 Build (SAP runs ant production in a container) ──▶ build artifact (image)
        │  Cloud Portal: "Deploy to environment"
        ▼
 Environment d1 / s1 / p1  (dev / staging / production)
   ├─ aspect: accstorefront        (only if you still run JSP storefront)
   ├─ aspect: api                  (OCC: /occ, /authorizationserver, /odata2webservices)
   ├─ aspect: backoffice           (/backoffice, SmartEdit)
   ├─ aspect: backgroundProcessing (cronjobs, task engine, business processes)
   └─ aspect: admin                (HAC, runs update/initialize during deploy)
 DB: SAP HANA / Azure SQL (managed)   Media: Azure Blob   Solr: managed Solr Cloud
```

### 3.1 `manifest.json` (replaces localextensions.xml + server config)

Lives in `core-customize/manifest.json`. SAP's build reads it to generate `localextensions.xml` and the properties per aspect.

```json
{
  "commerceSuiteVersion": "2211-jdk21.18",
  "useCloudExtensionPack": false,
  "extensions": [
    "mycore", "myfacades", "myocc", "mybackoffice",
    "commercewebservices", "smartedit", "personalizationsmartedit",
    "adaptivesearchsolr", "integrationbackoffice", "outboundsync"
  ],
  "useConfig": {
    "properties": [
      { "location": "hybris/config/common.properties" },
      { "location": "hybris/config/prod.properties", "persona": "production" }
    ],
    "extensions": { "location": "hybris/config/localextensions.xml", "exclude": [] }
  },
  "properties": [
    { "key": "mycore.feature.enabled", "value": "true" }
  ],
  "aspects": [
    {
      "name": "backoffice",
      "webapps": [
        { "name": "hac", "contextPath": "/hac" },
        { "name": "mediaweb", "contextPath": "/medias" },
        { "name": "backoffice", "contextPath": "/backoffice" },
        { "name": "smartedit", "contextPath": "/smartedit" }
      ]
    },
    {
      "name": "api",
      "properties": [ { "key": "spring.session.enabled", "value": "false" } ],
      "webapps": [
        { "name": "commercewebservices", "contextPath": "/occ" },
        { "name": "oauth2", "contextPath": "/authorizationserver" },
        { "name": "odata2webservices", "contextPath": "/odata2webservices" },
        { "name": "mediaweb", "contextPath": "/medias" }
      ]
    },
    {
      "name": "backgroundProcessing",
      "properties": [ { "key": "cluster.node.groups", "value": "integration,yHotfolderCandidate,backgroundProcessing" } ],
      "webapps": [ { "name": "hac", "contextPath": "" }, { "name": "mediaweb", "contextPath": "/medias" } ]
    }
  ],
  "tests": { "extensions": ["mycore", "myfacades"], "annotations": ["UnitTests", "IntegrationTests"] }
}
```

Things to remember:
- `commerceSuiteVersion` = **the upgrade lever**. Changing `2211-jdk21.17` → `.18` is how you take an update
- **`persona`**: `development` / `staging` / `production` — environment-specific properties
- Secrets go in **Cloud Portal environment properties / service properties**, not in Git

### 3.2 Aspects — why they matter

An **aspect** = a group of pods running the same code with a different set of webapps and properties. Each scales separately.

| Aspect | Runs | Why separate |
|--------|------|--------------|
| `api` | OCC, OAuth, OData | Traffic from Spartacus/mobile; autoscale on load |
| `accstorefront` | JSP storefront (legacy) | Only if you're not headless yet |
| `backoffice` | Backoffice, SmartEdit, HAC | Business users; heavy sessions |
| `backgroundProcessing` | CronJobs, task engine, hot folders | Long jobs must not slow down shoppers |
| `admin` | HAC, used at deploy time | Runs `updatesystem`/initialize |

So a 6.2 habit like "run the cronjob on node 1" becomes: assign the job to the **`backgroundProcessing`** node group (`cluster.node.groups` + `nodeGroup` on the trigger/cronjob).

### 3.3 Deployment

| Option | Choice |
|--------|--------|
| Data migration | **No migration** / **Migrate data** (= `updatesystem`) / **Initialize database** (wipes data — never on prod) |
| Mode | **Rolling update** (zero downtime, only if no type-system breaking change) / **Recreate** (downtime) |

Rule: if your release changes `items.xml` in a way old pods can't handle (removed attribute, changed type), use **Recreate**. Additive changes usually work with **Rolling update + Migrate data**.

### 3.4 Logs, monitoring, debugging without SSH

| 6.2 habit | CCv2 way |
|-----------|----------|
| `tail -f console.log` | **OpenSearch Dashboards / Kibana** from Cloud Portal (filter by aspect, pod, level) |
| JMX / jvisualvm on server | **Dynatrace** (APM, traces, slow SQL) |
| Thread dump with `jstack` | HAC → Monitoring → Thread dump, or Dynatrace |
| Copy files to `/hotfolder` | **Cloud Hot Folders** → Azure Blob container |
| `media` folder on NFS | **Azure Blob storage** media (`azurecloudhotfolder`, `azurecloud` extensions) |
| Change `local.properties` on server | Cloud Portal → environment → service properties, then restart |
| Run Groovy on prod | HAC Scripting (still works; often restricted by role/policy) |

### 3.5 Local development for CCv2

You still run Commerce **locally** like in 6.2 (`ant clean all`, `./hybrisserver.sh`). Typical modern setup:
- Repo layout `core-customize/` (backend) + `js-storefront/` (Spartacus)
- Use `manifest.json` locally with SAP's **cloud build tooling** or a community tool (e.g. `sap-commerce-gradle-plugin`) to generate `localextensions.xml` from the manifest
- Docker for Solr / DB locally

---

## 4. Storefront: Accelerator JSP → Composable Storefront (Spartacus)

In 6.2: `yacceleratorstorefront` → `ant extgen`/`modulegen` → JSP + tag files + Spring MVC controllers, all server-rendered, stateful session.

Today:

| | Accelerator (6.2) | Composable Storefront (today) |
|--|--|--|
| Tech | JSP, Spring MVC, jQuery | **Angular**, TypeScript, RxJS, NgRx |
| Where it runs | Inside Hybris (`accstorefront` aspect) | Separate **JS Storefront** app (Node SSR) in CCv2 |
| Data | Direct facade calls | **OCC REST** only |
| Session | HTTP session | Stateless, **OAuth2 token** |
| CMS | WCMS cockpit, then SmartEdit | **SmartEdit**; pages/slots/components come from OCC CMS API |
| Status | **Deprecated** (since ~2205; plan migration) | Strategic |
| Versioning | Bundled | Own release line (e.g. 221121.x) |

How a PDP renders in Spartacus:

```
Browser ─▶ Spartacus (Angular, SSR)
   │ GET /occ/v2/{site}/cms/pages?pageType=ProductPage&code=123  → page, slots, component list
   │ GET /occ/v2/{site}/products/123?fields=...                   → product data
   ▼
 Angular maps each CMS component typeCode (e.g. ProductImagesComponent) → an Angular component
```

What a **backend** developer must know:
- Every new UI feature needs an **OCC endpoint** or extra `fields` on an existing one
- A new **CMS component type** (`items.xml`) needs a WsDTO mapping so Spartacus gets its attributes, and an Angular component mapped to its `typeCode`
- SSR + CDN caching means **cache headers** on OCC matter

---

## 5. OCC: `ycommercewebservices` → `commercewebservices` + OCC extensions

Covered in detail in `phase4-integration/16-occ-rest-apis.md` (including "OCC v1 vs v2"). Summary of what's new since 6.2:

| 6.2 | Today |
|-----|-------|
| Copy `ycommercewebservices` template → `mycommercewebservices`, edit its controllers | Use OOTB **`commercewebservices` as-is**; put your code in an **OCC extension** (`ant extgen` with template `yocc`) that plugs in via `extensioninfo.xml` (`<webmodule>` not needed) |
| v1 + v2 APIs existed | **Only v2** |
| `spring-security-oauth2` inside the webservices | Separate **`oauth2` extension**, `/authorizationserver/oauth/token`; in jdk21 line moved to Spring Security 6 / Spring Authorization Server based implementation (check migration guide for your custom OAuth code) |
| Override controller by copying | `@RequestMappingOverride`, bean overrides, extra populators, WsDTO field mappings |
| Swagger optional | Swagger/OpenAPI built-in at `/occ/v2/swagger-ui` |

---

## 6. Integration: Data Hub → Integration API

| 6.2 | Today |
|-----|-------|
| **Data Hub** (separate app, raw → canonical → target items) | **Removed.** Replaced by the **Integration API** |
| Custom SOAP/REST, hot folders, Impex over SFTP | **Integration Objects** defined in Backoffice/Impex, exposed as **OData v2** at `/odata2webservices/{IntegrationObject}` |
| Custom code to push data out | **Outbound sync** (on change, via delta detection + cronjob) and **Webhooks** (event → HTTP POST) |
| SAP PI/PO | **SAP Integration Suite (CPI)** as middleware to S/4HANA |
| Custom extension code for everything | **Side-by-side extensions** on **SAP BTP / Kyma** using Commerce events + APIs |

Example: S/4HANA product import today:
```
S/4HANA ─(IDoc/OData)─▶ SAP CPI ─(POST /odata2webservices/InboundProduct/Products)─▶ Commerce
                                       Integration Object "InboundProduct" → ProductModel
```
Details: `phase4-integration/18-integration-api.md`.

---

## 7. Java 8 → 21 and Spring 4 → 6 (the 2211-jdk21 change)

### 7.1 Java language features you should use now

| Java | Feature | Example |
|------|---------|---------|
| 10 | `var` | `var entries = cart.getEntries();` |
| 11 | `String` helpers, `HttpClient` | `" a ".isBlank()`, `strip()`, `lines()` |
| 14 | **Switch expressions** | see below |
| 15 | **Text blocks** | multi-line FlexibleSearch queries |
| 16 | **Records** | immutable DTOs for internal code |
| 16 | **Pattern matching `instanceof`** | `if (item instanceof ProductModel p) …` |
| 17 | **Sealed classes** | restricted hierarchies |
| 21 | **Pattern matching in switch**, **record patterns** | see below |
| 21 | **Virtual threads** | `Executors.newVirtualThreadPerTaskExecutor()` for many blocking calls |
| 21 | Sequenced collections | `list.getFirst()`, `getLast()` |

```java
// Text block for FlexibleSearch — much cleaner than string concatenation in 6.2
private static final String QUERY = """
        SELECT {p.pk} FROM {Product AS p}
        WHERE {p.catalogVersion} = ?cv
          AND {p.approvalStatus} = ?status
        """;

// Pattern matching + switch expression
String label = switch (item) {
    case VariantProductModel v -> "Variant of " + v.getBaseProduct().getCode();
    case ProductModel p        -> "Product " + p.getCode();
    default                    -> "Other";
};

// Record for an internal value object (NOT for *-beans.xml DTOs, those are still generated)
public record StockCheck(String productCode, long available, boolean inStock) {}
```

Note: Hybris **models** (`*Model`) and **beans.xml DTOs** are still generated classes — you don't turn them into records.

### 7.2 `javax.*` → `jakarta.*` (the most common compile error)

Spring 6 and Tomcat 10.1 use **Jakarta EE 9+**, so packages were renamed:

| Old (6.2 … 2211 JDK17) | New (2211-jdk21) |
|------------------------|------------------|
| `javax.servlet.*` | `jakarta.servlet.*` |
| `javax.servlet.http.HttpServletRequest` | `jakarta.servlet.http.HttpServletRequest` |
| `javax.validation.*` | `jakarta.validation.*` |
| `javax.annotation.PostConstruct` / `Resource` | `jakarta.annotation.*` |
| `javax.persistence`, `javax.xml.bind` (JAXB) | `jakarta.persistence`, `jakarta.xml.bind` |
| JSP taglib URIs `http://java.sun.com/jsp/jstl/core` | `jakarta.tags.core` (old URIs still accepted by many containers — test) |

**Not** renamed: `javax.sql`, `javax.crypto`, `javax.net` (these are JDK, not Jakarta EE).

```java
// 6.2
import javax.servlet.FilterChain;
import javax.servlet.http.HttpServletRequest;
// 2211-jdk21
import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
```

Tip: IntelliJ "Migrate packages and classes → Java EE to Jakarta EE", or OpenRewrite recipes, do most of it.

### 7.3 Spring 6 / Spring Security 6

| Topic | Change |
|-------|--------|
| Baseline | Spring 6 needs **Java 17+** and **Jakarta EE 9+** |
| Spring Security | `WebSecurityConfigurerAdapter` removed → `SecurityFilterChain` bean; `antMatchers` → `requestMatchers`; `authorizeRequests` → `authorizeHttpRequests` |
| OAuth2 | Old `spring-security-oauth2` project is dead → Spring Authorization Server / Spring Security 6 resource server |
| XML config | Hybris still uses XML `*-spring.xml` heavily — still works |
| Removed APIs | Some deprecated Spring/SAP APIs removed; check SAP's "Framework Update" migration notes |

```java
// Spring Security 6 style (if you have Java config in a custom webapp)
@Bean
SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
    http.authorizeHttpRequests(auth -> auth
            .requestMatchers("/public/**").permitAll()
            .anyRequest().authenticated())
        .csrf(csrf -> csrf.ignoringRequestMatchers("/api/**"));
    return http.build();
}
```

---

## 8. Backoffice, SmartEdit, hMC

| 6.2 | Today |
|-----|-------|
| **hMC** (deprecated but often still used) | **Removed.** Use **Backoffice** |
| Product Cockpit, CMS Cockpit (WCMS), Print/Report cockpits | **Removed.** Product management = Backoffice perspectives (Product Cockpit perspective); CMS = **SmartEdit** |
| Backoffice config via `*-backoffice-config.xml` | Same mechanism, many new widgets; still `ant all` + "Redeploy" in Backoffice for config changes |
| SmartEdit (early) | Main CMS tool, works with Spartacus; **Personalization** (segments, customizations) in SmartEdit |

If your custom item needed an hMC tab in 6.2 (`hmc.xml`), today you write `*-backoffice-config.xml` (editor area, list view, search, wizard).

---

## 9. Search: Solr + Adaptive Search

- Solr versions went up (Solr 6/7 in 6.x → Solr 8/9 in 2211 line; check your patch release notes). Config model (`SolrFacetSearchConfig`, value providers) is the same
- CCv2 runs **Solr in cloud mode** managed by SAP; you don't touch `solrconfig.xml` on the server, you ship config through your extension
- **Adaptive Search** (from 6.x, now standard): business users boost/bury/promote products and tune facets per category/search profile **in Backoffice**, no code deploy
- Free-text query templates + search profiles replace a lot of custom boosting code from 6.2

Details: `solr/01-solr-deep-dive.md`.

---

## 10. Persistence: Jalo → ServiceLayer Direct

In 6.2, `modelService.save()` went **ServiceLayer → Jalo layer → DB**. Jalo was still there under the hood, and old code used `JaloSession`, `*.getInstance()` etc.

Today: **ServiceLayer Direct (SLD)** writes models to DB **without Jalo** (`persistence.legacy.mode=false`, default in newer versions).

Consequences for 6.2 code:
- Business logic in **Jalo classes** (`MyProduct extends GeneratedMyProduct` with overridden `setX`) is **not called** in SLD → move it into **interceptors** or services
- Jalo attribute handlers → **dynamic attribute handlers** (`DynamicAttributeHandler`)
- `JaloSession` usage → `SessionService`

---

## 11. Other New Things Worth Knowing

| Feature | One line |
|---------|----------|
| **Assisted Service Module (ASM)** | Agent logs in as/for a customer; works in Spartacus too |
| **B2B / B2B OCC** | Full B2B APIs for Spartacus B2B (org management, approvals) |
| **SAP Customer Data Cloud** (Gigya) | Login/consent instead of Commerce-only login |
| **SAP Order Management / S/4HANA integration** | Standard integration packages instead of custom code |
| **Feature toggles** | Monthly updates ship some features switched off; enable via properties |
| **Spock / JUnit 5** | Groovy Spock tests are common; Commerce test frameworks updated |
| **Security hardening** | Default stricter CSRF, password policies, HAC restrictions, CSP headers |
| **Cloud Extension Pack** | Optional extra features for CCv2 (`useCloudExtensionPack` in manifest) |

---

## 12. How an Upgrade from 6.2 Works (story you can tell)

You cannot jump 6.2 → 2211 in one patch, but you also don't install every version. Typical plan:

1. **Assess**: list custom extensions, Jalo logic, hMC configs, Data Hub flows, accelerator customizations, third-party libs
2. **Read SAP upgrade guides** for each major in between (6.3 … 2211) — they list removed extensions/APIs and required DB changes. Usually you go to 2211 directly in code, but follow every guide's migration steps
3. **Code changes**
   - Remove deleted extensions (hMC, cockpits, Data Hub adapters) from `localextensions.xml` → `manifest.json`
   - Jalo logic → interceptors / dynamic attributes
   - Java 8 → 17 → 21 compile fixes; `javax` → `jakarta`; Spring 4 → 6
   - `mycommercewebservices` copy → `commercewebservices` + OCC extension
   - hMC config → Backoffice config
4. **Data**: build on new version, run **`ant updatesystem`** against a **copy of prod DB**; fix type-system conflicts
5. **Cloud**: create `manifest.json`, aspects; migrate media to Azure Blob, DB via SAP's migration tooling (commerce DB sync / data migration)
6. **Storefront**: keep accelerator short term (deprecated) or go headless with Composable Storefront (often phase 2)
7. **Test**: unit + integration tests, regression of checkout/promotions/search, performance test
8. **Cutover**: freeze content, final data sync, deploy to p1 with migrate data, smoke test, switch DNS

### 2211 (JDK 17) → 2211-jdk21 (the 2025–2026 upgrade)

1. Change `commerceSuiteVersion` to `2211-jdk21.x`
2. `javax.*` → `jakarta.*` in all custom code + JSP taglibs (if accelerator)
3. Spring Security / OAuth customizations → Spring Security 6 API
4. Upgrade third-party libraries to Jakarta-compatible versions (old ones using `javax.servlet` fail at runtime)
5. Composable Storefront → matching `221121.x` libraries
6. Build, run tests, deploy to d1/s1, regression test, then p1 before the deadline

---

## 13. Summary Table

| 6.2 concept | Today |
|-------------|-------|
| On-premise / CCv1 | **CCv2** (Cloud Portal, manifest.json, aspects) |
| localextensions.xml on server | `manifest.json` → generated |
| SSH + console.log | OpenSearch/Kibana, Dynatrace |
| JSP Accelerator | **Composable Storefront** (Spartacus) — accelerator deprecated |
| ycommercewebservices copy | `commercewebservices` + OCC extension |
| Data Hub | **Integration API** (OData), outbound sync, webhooks, CPI |
| hMC, cockpits | **Backoffice**, **SmartEdit** |
| Jalo logic | Interceptors, dynamic attributes (**ServiceLayer Direct**) |
| Java 8, Spring 4, javax | **Java 21, Spring 6, jakarta** |
| Yearly major release | **2211 + monthly updates**, `2211-jdk21` framework line |
| Local hot folder | Cloud Hot Folders on Azure Blob |
| Custom boosting code | **Adaptive Search** in Backoffice |

---

## Sources

- [Framework Update (2211-jdk21) — SAP Help](https://help.sap.com/docs/SAP_COMMERCE_CLOUD_PUBLIC_CLOUD/251a1313585a498eb998c2f974f4f338/8f27d88c881f44988000788362909617.html)
- [Release Notes for 2211-jdk21 Updates — SAP Help](https://help.sap.com/docs/SAP_COMMERCE_CLOUD_PUBLIC_CLOUD/75d4c3895cb346008545900bffe851ce/236dcbe0ff5d4bd0bdf177b7f151cc66.html)
- [Composable Storefront release policy — SAP Help](https://help.sap.com/docs/COMPOSABLE_STOREFRONT_TUA/ed4f27be6c3b43f78115d1af6b823544/ba62c2c708ec4751a2612a512177419b.html)
- [SAP Commerce Cloud JDK 21 Upgrade: Act Before August 31, 2026 — Akkodis](https://www.akkodis.com/en/blog/articles/sap-commerce-cloud-jdk21-upgrade-guide)
- [SAP Commerce Cloud Java 21 & Spring 6 Migration — Spadoom](https://www.spadoom.com/en/blog/sap-commerce-cloud-java-21-spring-6-migration/)

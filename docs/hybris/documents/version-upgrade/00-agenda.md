# From Hybris 6.2 to SAP Commerce Cloud 2211-jdk21: What Changed and What to Learn

## Why this topic matters

You worked on **Hybris 6.2** (around 2016–2017). The current line is **SAP Commerce Cloud 2211-jdk21** (Java 21 + Spring 6), which gets **monthly update releases** (2211-jdk21.x). Between those two there are roughly **8 years and about 15 releases** of change.

In an interview, the first question after "I worked on 6.2" will be:
*"6.2 is very old. What do you know about the latest version, CCv2 and Spartacus?"*

The good news: **the core is the same.** Type system (`items.xml`), ServiceLayer, models, interceptors, Converters/Populators, Facades, CronJobs, Business Processes, Solr, Impex, Flexible Search and the promotion engine all still work the way you know them. What changed is mostly **around** the core:

```
          6.2 (what you know)                          2211-jdk21 (today)
 ┌────────────────────────────────┐       ┌──────────────────────────────────────────┐
 │ On-premise / CCv1 servers      │  ───▶ │ CCv2 public cloud: Cloud Portal,         │
 │ You SSH, deploy, see logs      │       │ manifest.json, builds, aspects, no SSH   │
 ├────────────────────────────────┤       ├──────────────────────────────────────────┤
 │ JSP Accelerator storefront     │  ───▶ │ Composable Storefront (Spartacus,        │
 │ (server-side, stateful)        │       │ Angular) over OCC REST — headless        │
 ├────────────────────────────────┤       ├──────────────────────────────────────────┤
 │ ycommercewebservices (copy it) │  ───▶ │ commercewebservices + OCC extensions     │
 ├────────────────────────────────┤       ├──────────────────────────────────────────┤
 │ Data Hub, custom SOAP/REST     │  ───▶ │ Integration API (OData), outbound sync,  │
 │                                │       │ webhooks, SAP CPI / Integration Suite    │
 ├────────────────────────────────┤       ├──────────────────────────────────────────┤
 │ Java 8, Spring 4, javax.*      │  ───▶ │ Java 21, Spring 6, Tomcat 10.1, jakarta.*│
 ├────────────────────────────────┤       ├──────────────────────────────────────────┤
 │ hMC + legacy cockpits          │  ───▶ │ Backoffice + SmartEdit only              │
 ├────────────────────────────────┤       ├──────────────────────────────────────────┤
 │ Big release every year         │  ───▶ │ One version (2211) + monthly updates     │
 └────────────────────────────────┘       └──────────────────────────────────────────┘
              SAME CORE: items.xml, ServiceLayer, Impex, FlexibleSearch,
              Converters/Populators, CronJobs, Business Process, Solr, Promotions
```

---

## Files in this topic

| # | File | Focus |
|---|------|-------|
| 01 | [01-version-upgrade-deep-dive.md](01-version-upgrade-deep-dive.md) | Version timeline, CCv2, Composable Storefront, OCC, Integration API, Java 21/Spring 6/jakarta, Backoffice/SmartEdit, Solr/Adaptive Search, persistence changes, upgrade steps |
| 02 | [02-version-upgrade-interview-scenarios.md](02-version-upgrade-interview-scenarios.md) | 30-sec answer, 2-min story, scenario Q&A, rapid-fire table |

Related docs you already have: OCC → `phase4-integration/16-occ-rest-apis.md`, OAuth2 → `17-oauth2-security.md`, Integration API → `18-integration-api.md`, Solr → `solr/`.

---

## Stepwise agenda (study in this order)

Priority: ⭐⭐⭐ = must know for any interview, ⭐⭐ = expected, ⭐ = nice to have.

### Part A: Big picture (1 day)

| Step | Topic | Priority | Outcome |
|------|-------|----------|---------|
| A1 | Version timeline 6.2 → 6.7 → 1808 … 2211 → 2211-jdk21 | ⭐⭐⭐ | Say which version is latest and why it's still called "2211" |
| A2 | Continuous innovation: one version + monthly updates | ⭐⭐⭐ | Explain why there's no "2311" or "2405" |
| A3 | What stayed the same vs what changed | ⭐⭐⭐ | Reassure the interviewer that your core skills apply |

### Part B: CCv2 cloud (2–3 days) — the biggest gap from 6.2

| Step | Topic | Priority | Outcome |
|------|-------|----------|---------|
| B1 | Cloud Portal: subscriptions, environments (d1, s1, p1), builds, deployments | ⭐⭐⭐ | Walk through "code → build → deploy" |
| B2 | `manifest.json`: extensions, aspects, properties, storefront addons, tests | ⭐⭐⭐ | Write a manifest from memory |
| B3 | Aspects: `backoffice`, `accstorefront`, `api`, `backgroundProcessing`, `admin` | ⭐⭐⭐ | Explain why cronjobs run on a separate aspect |
| B4 | Deployment modes: rolling update vs recreate; update system vs initialize | ⭐⭐ | Pick the right mode for a release |
| B5 | Logs and monitoring: OpenSearch/Kibana, Dynatrace, Cloud ALM | ⭐⭐ | Debug prod without SSH |
| B6 | Media on Azure Blob, Cloud Hot Folders, endpoints, CDN | ⭐⭐ | Replace "copy file to server" patterns |

### Part C: Headless storefront + OCC (3–4 days)

| Step | Topic | Priority | Outcome |
|------|-------|----------|---------|
| C1 | Why headless; Accelerator JSP is deprecated | ⭐⭐⭐ | Explain the move to Composable Storefront |
| C2 | Composable Storefront (Spartacus) basics: Angular, CMS-driven, OCC adapters | ⭐⭐ | Explain how a PDP renders in Spartacus |
| C3 | OCC v2, `commercewebservices`, OCC extensions (`yocc` template) | ⭐⭐⭐ | Build a custom endpoint |
| C4 | OAuth2 in the new versions: clients, grants, tokens | ⭐⭐⭐ | Explain login from Spartacus |
| C5 | SmartEdit with Spartacus | ⭐ | Explain how business edits pages |

### Part D: Integration (2 days)

| Step | Topic | Priority | Outcome |
|------|-------|----------|---------|
| D1 | Data Hub is gone → Integration API (Integration Objects, `odata2webservices`) | ⭐⭐⭐ | Explain inbound product import from S/4HANA |
| D2 | Outbound sync and webhooks | ⭐⭐ | Push orders/customers out on change |
| D3 | SAP Integration Suite (CPI), Kyma / BTP extensions, event-driven | ⭐⭐ | Explain "side-by-side extension" |

### Part E: Java 21 + Spring 6 platform (2–3 days)

| Step | Topic | Priority | Outcome |
|------|-------|----------|---------|
| E1 | Java 8 → 11 → 17 → 21 language features (var, records, text blocks, switch, pattern matching, virtual threads) | ⭐⭐⭐ | Use modern Java in your code |
| E2 | `javax.*` → `jakarta.*` namespace (Servlet, Validation, Annotation…) | ⭐⭐⭐ | Migrate a filter/controller |
| E3 | Spring 4 → 6, Spring Security 6 (no `WebSecurityConfigurerAdapter`) | ⭐⭐ | Read new security config |
| E4 | Tomcat 10.1, library upgrades, removed deprecated APIs | ⭐ | Fix compile errors after upgrade |

### Part F: Platform features you missed (2 days)

| Step | Topic | Priority | Outcome |
|------|-------|----------|---------|
| F1 | hMC and legacy cockpits removed → Backoffice only (Product Cockpit is now Backoffice perspectives) | ⭐⭐⭐ | Configure Backoffice instead of hMC |
| F2 | SmartEdit (replaces WCMS cockpit), Personalization | ⭐⭐ | Explain CMS editing today |
| F3 | Adaptive Search, Solr Cloud mode, newer Solr | ⭐⭐ | Boost/bury products without code |
| F4 | ServiceLayer Direct (persistence without Jalo) | ⭐⭐ | Explain why Jalo is legacy |
| F5 | Assisted Service Module, B2B, Customer Data Cloud integration | ⭐ | Know they exist |

### Part G: Upgrade project (1 day)

| Step | Topic | Priority | Outcome |
|------|-------|----------|---------|
| G1 | Upgrade path: 6.2 → 2211 (stepwise, migration guides, `ant updatesystem`) | ⭐⭐⭐ | Describe a real upgrade plan |
| G2 | Moving from 2211 (JDK 17) to 2211-jdk21 | ⭐⭐⭐ | Describe the jakarta/Spring 6 migration |
| G3 | Regression testing, data migration, cutover | ⭐⭐ | Tell an upgrade story in 2 minutes |

---

## Hands-on checklist

- [ ] Download the latest 2211-jdk21 (SAP Software Center / Launchpad) and run it locally with the `cx` recipe
- [ ] Write a `manifest.json` with aspects and run a build locally (`ant` with `cloud` config), or in a trial CCv2 subscription if you have one
- [ ] Generate an OCC extension with `ant extgen` (template `yocc`) and add one endpoint
- [ ] Run Composable Storefront locally against your local OCC (`ng new` + `ng add @spartacus/schematics`)
- [ ] Create an Integration Object in Backoffice and POST a product through `/odata2webservices`
- [ ] Rewrite an old `javax.servlet.Filter` as `jakarta.servlet.Filter`
- [ ] Write one class using records, `switch` expressions and pattern matching

---

## Day-by-day plan (about 2 weeks)

| Days | Focus |
|------|-------|
| 1 | Part A: timeline, continuous innovation, what stayed the same |
| 2–4 | Part B: CCv2, manifest, aspects, logs |
| 5–7 | Part C: OCC, OAuth2, Composable Storefront |
| 8–9 | Part D: Integration API, CPI |
| 10–11 | Part E: Java 21, jakarta, Spring 6 |
| 12 | Part F: Backoffice, SmartEdit, Adaptive Search |
| 13 | Part G: upgrade story |
| 14 | Revise with `02-version-upgrade-interview-scenarios.md` |

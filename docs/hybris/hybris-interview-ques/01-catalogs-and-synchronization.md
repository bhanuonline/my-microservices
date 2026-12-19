# A. Catalogs and Synchronization: Interview Guide

> Questions covered
> 1. **How does catalog synchronization work?** (with an example)
> 2. **How would you debug a synchronization that takes too long with a large catalog?**
>
> Deeper background: [../documents/phase3-commerce/12-product-catalog.md](../documents/phase3-commerce/12-product-catalog.md)

---

## Part 0: Background You Need First (30-second recap)

- A **Catalog** (e.g. `electronicsProductCatalog`) has **Catalog Versions**, normally **Staged** and **Online**.
- Business users edit **Staged** (Backoffice, ImpEx, PIM via the Integration API). The storefront, OCC and Solr read **Online**.
- **Synchronization** = copying changes from Staged → Online. It is the "publish" button of Hybris.
- Only **catalog-aware** item types are synchronized: types that have a `catalogVersion` and are marked catalog items (Product, Category, Media, MediaContainer, PriceRow with catalogVersion, CMS items in a content catalog, KeywordModel, ProductReference…). Non-catalog items (Unit, Currency, User, StockLevel, Warehouse) are **not copied**, only **referenced**.

### How a type becomes catalog-aware (`items.xml`)

You need to define three things:
1. catalogVersion attribute.
2. catalogItemType property.
3. Unique key attribute.

```xml
<itemtype code="Product" ...>
    <custom-properties>
        <property name="catalogItemType"><value>java.lang.Boolean.TRUE</value></property>
        <property name="catalogVersionAttributeQualifier"><value>"catalogVersion"</value></property>
        <property name="uniqueKeyAttributeQualifier"><value>"code"</value></property>
    </custom-properties>
    ...
</itemtype>
```

The **unique key** (`code`) + **catalogVersion** identify the item. That is how sync finds the *counterpart* of a Staged item in Online.

Q . How to verify in Java
   Hybris provides CatalogTypeService.

---

# Question 1: How does catalog synchronization work?

## Short answer (say this first, ~45 seconds)

> "Synchronization copies catalog-aware items from a source catalog version, usually Staged, to a target, usually Online. It is a cron job: a `CatalogVersionSyncCronJob` running a `CatalogVersionSyncJob` that defines the source, the target, the root types, languages, and which attributes to copy.
>
> The job works in phases. First it **scans** the source for items whose modified time is newer than the last sync, using the `ItemSyncTimestamp` table, so it's a **delta** sync. Then worker threads **copy** each item: they find or create the counterpart in Online by unique key, copy the attributes, and **translate references**. A reference to a Staged category becomes a reference to the Online category with the same code, while references to non-catalog items like Unit stay the same. References whose target isn't synced yet are kept as **pending** and resolved at the end. Optionally it **removes** Online items that no longer exist in Staged. Finally it updates the timestamps, so the next run only takes new changes. After that, Solr indexing makes the changes visible in search."

## The building blocks

| Item type | Role |
|-----------|------|
| `CatalogVersionSyncJob` (extends `SyncItemJob`) | The **definition**: source version, target version, root types, settings |
| `CatalogVersionSyncCronJob` (extends `SyncItemCronJob`) | One **execution** (status, result, logs, and a "full sync" flag) |
| `ItemSyncTimestamp` | One row per (source item, target item, sync job): **when** it was last synced and the source's modified time at that moment. This is the memory that enables delta sync |
| `SyncAttributeDescriptorConfig` | Per-attribute rules: include or exclude, copy by value, untranslatable |
| `CatalogVersionSyncScheduleMedia` | The stored "to-do list" (schedule) produced by the scan phase |
| `CatalogSynchronizationService` | Service API to run syncs from code |

### Important job attributes

| Attribute | Meaning |
|-----------|---------|
| `sourceVersion` / `targetVersion` | e.g. `electronicsProductCatalog:Staged` → `:Online` |
| `rootTypes` | **Ordered** list of types to sync, e.g. `Category, Product, MediaContainer, Media, PriceRow`. Their partOf / related items come along |
| `syncLanguages` | Which languages' localized values are copied |
| `createNewItems` | Create items that don't exist in the target yet (true by default) |
| `removeMissingItems` | Delete target items whose source is gone |
| `syncAttributeConfigurations` | Include, exclude or special-handle single attributes |
| `maxThreads` | Number of parallel copy workers |
| `enableTransactions` | Copy each item inside a transaction |
| `copyCacheSize` | Cache size of source → target lookups during a run |
| `syncPrincipals` / `syncPrincipalsOnly` | Who is allowed to run it from Backoffice |

### ImpEx: defining a sync job

```impex
INSERT_UPDATE CatalogVersionSyncJob ; code[unique=true]          ; sourceVersion(catalog(id),version)       ; targetVersion(catalog(id),version)       ; createNewItems ; removeMissingItems ; maxThreads ; syncLanguages(isocode) ; rootTypes(code)
                                    ; sync electronicsPC:Staged->Online ; electronicsProductCatalog:Staged ; electronicsProductCatalog:Online ; true           ; true               ; 8          ; en,de                  ; Category,Product,MediaContainer,Media,PriceRow,ProductReference
```

## The sync process step by step

```
                    CatalogVersionSyncCronJob started (Backoffice / cron trigger / code)
                                         │
 ┌───────────────────────────────────────▼───────────────────────────────────────┐
 │ PHASE 1: SCAN (build the schedule)                                            │
 │ for each rootType (in order):                                                 │
 │   find source items in Staged                                                 │
 │   compare item.modifiedtime with ItemSyncTimestamp.lastSyncSourceModifiedTime │
 │     - no timestamp           → NEW      → schedule "create"                   │
 │     - modified after last    → CHANGED  → schedule "update"                   │
 │     - unchanged              → skip                                            │
 │   (removeMissingItems) target items without a source → schedule "remove"      │
 │ result → schedule media (list of PK pairs)                                    │
 └───────────────────────────────────────┬───────────────────────────────────────┘
                                         ▼
 ┌───────────────────────────────────────────────────────────────────────────────┐
 │ PHASE 2: COPY (maxThreads worker threads)                                     │
 │ for each scheduled item:                                                       │
 │   a. find counterpart in Online (unique key + target catalogVersion)          │
 │      or create it                                                              │
 │   b. copy attributes that are included in sync:                               │
 │      - simple values (code, name[en,de], description, ean...) → copied        │
 │      - reference to a CATALOG item (supercategories, images, references)      │
 │            → TRANSLATED to its Online counterpart                             │
 │            → if counterpart doesn't exist yet → PENDING attribute             │
 │      - reference to a NON-catalog item (unit, approvalStatus enum,            │
 │        europe1PriceFactory_PTG) → same reference copied                       │
 │      - partOf items (e.g. owned sub-items) → copied deep, along with parent   │
 │   c. save target (→ interceptors run!)                                        │
 │   d. update ItemSyncTimestamp (lastSyncTime, lastSyncSourceModifiedTime)      │
 └───────────────────────────────────────┬───────────────────────────────────────┘
                                         ▼
 ┌───────────────────────────────────────────────────────────────────────────────┐
 │ PHASE 3: PENDING REFERENCES                                                   │
 │ resolve attributes that pointed to items not yet available in Online          │
 └───────────────────────────────────────┬───────────────────────────────────────┘
                                         ▼
 ┌───────────────────────────────────────────────────────────────────────────────┐
 │ PHASE 4: REMOVE (if removeMissingItems) → delete orphan Online items          │
 └───────────────────────────────────────┬───────────────────────────────────────┘
                                         ▼
 CronJob result SUCCESS / ERROR / FAILURE  → (usually) Solr update index on Online
```

### Why `rootTypes` order matters

Categories should sync **before** products. Products reference categories (`supercategories`); if the categories are already in Online, the references translate immediately. Otherwise they become **pending** and need an extra pass, which is slower.

---

## Worked example

**Setup:** `electronicsProductCatalog` with Staged and Online. Online already contains product `CAM-100` and category `cameras`.

**On Monday, a merchandiser does three things in Staged:**

1. Changes `CAM-100` name (en) from "Canon 200D" to "Canon EOS 200D" and adds a new image
2. Creates a new category `mirrorless` and a new product `CAM-200` in it
3. Deletes the old product `CAM-050` from Staged

**State before the sync**

```
STAGED                                   ONLINE
──────────────────────────────           ──────────────────────────────
Category cameras                         Category cameras
Category mirrorless  (NEW)               —
Product CAM-050      (deleted)           Product CAM-050
Product CAM-100  name="Canon EOS 200D"   Product CAM-100  name="Canon 200D"
   images: [img1(staged), img2(staged)]     images: [img1(online)]
   unit: pieces                             unit: pieces
Product CAM-200      (NEW)               —
   supercategories: [mirrorless(staged)]
```

**Run the sync job "sync electronicsPC:Staged->Online"**

| Phase | What happens |
|-------|-------------|
| Scan: Category | `cameras` unchanged → skip. `mirrorless` has no `ItemSyncTimestamp` → **create** |
| Scan: Product | `CAM-100` modifiedtime > lastSyncSourceModifiedTime → **update**. `CAM-200` new → **create** |
| Scan: Media | `img2` new → **create** |
| Scan: remove | Online `CAM-050` has no Staged source → **remove** (removeMissingItems=true) |
| Copy `mirrorless` | New Online category `mirrorless` created |
| Copy `CAM-100` | `name[en]` copied. `images`: `img1(staged)` → translated to `img1(online)`; `img2(staged)` → its Online counterpart. If not yet copied → **pending**. `unit=pieces` (non-catalog) → same reference |
| Copy `CAM-200` | Created in Online. `supercategories=[mirrorless(staged)]` → translated to `mirrorless(online)`, which already exists because Category is synced first |
| Copy `img2` | Created in Online |
| Pending | `CAM-100.images` now resolves `img2(online)` ✓ |
| Remove | Online `CAM-050` deleted |
| Timestamps | Updated for `mirrorless`, `CAM-100`, `CAM-200`, `img2` |

**After the sync**

```
ONLINE
Category cameras, Category mirrorless
Product CAM-100  name="Canon EOS 200D", images=[img1(online), img2(online)]
Product CAM-200  supercategories=[mirrorless(online)]
(CAM-050 removed)
```

**The next run on Tuesday** with no changes → the scan finds nothing to do → the job finishes in seconds. That is **delta sync** in action.

**Then:** a Solr *update* index job on the Online catalog version makes `CAM-200` searchable, and the CMS/product pages show the new name. *Sync publishes the data; indexing publishes the search.*

---

## Ways to run a sync

| Way | When |
|-----|------|
| Backoffice → Catalog → Catalog Versions → *Synchronize* (or per item: "Sync" action on a product) | Manual publish, single items |
| Cron trigger on the `CatalogVersionSyncCronJob` | Scheduled, e.g. every 30 min or nightly |
| HAC / ImpEx (`"#% ... performCronJob"`-style script) | Ops tasks |
| Code: `CatalogSynchronizationService` | After imports, from a business process |
| Workflow / approval process → sync action | Approval-based publishing |

```java
// full sync of a catalog version pair
catalogSynchronizationService.synchronizeFully(stagedVersion, onlineVersion);

// sync only selected items with a given job
final SyncItemJobModel job = catalogSynchronizationService.getSyncJob(stagedVersion, onlineVersion, null);
final SyncConfig config = new SyncConfig();
config.setCreateSavedValues(Boolean.FALSE);
config.setForceUpdate(Boolean.FALSE);
config.setLogToDatabase(Boolean.FALSE);
config.setSynchronous(Boolean.TRUE);
catalogSynchronizationService.performSynchronization(List.of(product), job, config);
```

(Method names vary slightly by version; check `CatalogSynchronizationService` in yours.)

### Full vs partial vs selective

| Mode | What it does |
|------|-------------|
| **Partial (delta, default)** | Only items changed since the last sync |
| **Full sync** (flag on the cron job) | Re-checks and copies **everything**, ignoring timestamps. Slow; use it after corruption or a manual DB fix |
| **Selective (item sync)** | Only the chosen items (Backoffice "sync item", `performSynchronization`) |

### Sync status in Backoffice

Each catalog item shows a sync indicator: **green** = in sync, **red** = changed in Staged and not yet synced, **grey** = not applicable / no counterpart. It is computed from `modifiedtime` vs `ItemSyncTimestamp`.

---

## Customising sync

| Need | How |
|------|-----|
| Don't publish an attribute (e.g. internal notes, Staged-only data) | `SyncAttributeDescriptorConfig` with `includedInSync=false` |
| Copy a reference as is, without translating it | `untranslatable=true` on the attribute config |
| Copy a related item deeply instead of translating | `copyByValue=true` |
| Skip certain items (locked products, unapproved items) | Subclass `CatalogVersionSyncJob` and override the copy decision (see the Multicountry example in doc 12) |
| Logic after a sync (clear caches, trigger indexing, notify) | Listen to the sync cron job finishing (after-job event / trigger the next job) |
| Different sync per country or brand | Separate jobs (or a custom job) with different root types and languages |

```impex
INSERT_UPDATE SyncAttributeDescriptorConfig ; syncJob(code)[unique=true]          ; attributeDescriptor(enclosingType(code),qualifier)[unique=true] ; includedInSync ; copyByValue ; untranslatable
                                            ; sync electronicsPC:Staged->Online   ; Product:internalBuyerNotes                                      ; false          ; false       ; false
```

---

# Question 2: How would you debug a sync that takes too long with a large catalog?

## Short answer (structured, ~1 minute)

> "I'd approach it in four steps: **measure, find the bottleneck, fix, prevent**.
>
> 1. **Measure:** how many items does each run actually process? Is it really a delta, or is every item seen as changed? Which phase is slow (scan, copy, pending, or remove)? I'd look at the cron job logs, enable DEBUG logging for the synchronization package, and count changed items with FlexibleSearch.
> 2. **Find the bottleneck:** thread dumps during the run, DB slow-query logs, and APM like Dynatrace on CCv2. The usual suspects are: everything being marked changed because a mass update touched `modifiedtime`; huge relations such as classification feature values and price rows; expensive interceptors or listeners that fire on every copied item; too many or too few threads; DB lock contention with indexing or imports running at the same time; and a bloated `ItemSyncTimestamp` table.
> 3. **Fix:** limit root types and attributes, tune `maxThreads` against the DB pool, make interceptors cheap or skip them during sync, avoid mass touches, split the job, schedule it off-peak on a background node, and clean up orphaned timestamps.
> 4. **Prevent:** monitor the run time and item counts, and test sync time with production-sized data before go-live."

## Detailed debugging runbook

### Step 1: Measure and quantify

| Check | How |
|-------|-----|
| Duration trend | Backoffice → CronJobs → the sync cron job → start/end time history. Did it get slow suddenly (a change) or gradually (data growth)? |
| Items processed | Cron job log / result; enable DEBUG on `de.hybris.platform.catalog.jalo.synchronization` (in local/staging) |
| Is it really a delta? | Count changed items (below) |
| Which phase is slow | Log timestamps: a long gap before copying = **scan**; steady slow progress = **copy**; long tail = **pending/remove** |
| Data volume | Products, categories, media, `ProductFeature`, `PriceRow` counts per catalog version |

```sql
-- How many products changed since their last sync? (FlexibleSearch in HAC)
SELECT COUNT({p.pk})
FROM {Product AS p
      JOIN ItemSyncTimestamp AS t ON {t.sourceItem} = {p.pk}}
WHERE {p.catalogVersion} = ?stagedPk
  AND {p.modifiedtime} > {t.lastSyncSourceModifiedTime}

-- Products that were never synced
SELECT COUNT({p.pk}) FROM {Product AS p}
WHERE {p.catalogVersion} = ?stagedPk
  AND NOT EXISTS ({{ SELECT {t.pk} FROM {ItemSyncTimestamp AS t} WHERE {t.sourceItem} = {p.pk} }})

-- Size of the timestamp table (bloat check)
SELECT COUNT({pk}) FROM {ItemSyncTimestamp}
```

> **Red flag:** "We changed 200 products today, but the sync processes 400,000." → Something is touching every item. See cause #1.

### Step 2: Find the bottleneck (common root causes)

| # | Cause | How to spot it | Fix |
|---|-------|----------------|-----|
| 1 | **Everything is marked changed**: a nightly ImpEx/PIM import re-saves all products (even with the same values), a script updates a flag on all items, or a migration touched `modifiedtime` | Changed count ≈ total count; sync time is constant regardless of real changes | Make imports **send only deltas**. Avoid no-op saves (compare before `modelService.save`). Don't mass-update Staged items without need |
| 2 | **Full sync** flag accidentally enabled on the cron job | Cron job `fullSync=true` | Turn it off; use full sync only for repair |
| 3 | **Heavy relations**: classification features (`ProductFeature` rows per product × languages), price rows, product references, many media per product | DB time dominated by inserts/updates on `productfeatures`, `pricerows`, `medias` | Sync only the needed `syncLanguages`; exclude unneeded attributes (`includedInSync=false`); reduce classification attributes; keep prices outside the catalog if they are not catalog-specific |
| 4 | **Expensive interceptors / listeners** on Product, Media etc. (Prepare/Validate interceptors calling services, `AfterSaveListener`s, events that trigger Solr updates, generic audit) | Thread dumps show workers inside custom interceptor code; CPU high in the app, not the DB | Make interceptors cheap. Skip logic when the target catalog version is Online and the save comes from sync. Move side effects to after the sync (one Solr update index instead of per-item events). Disable audit for synced types if it's not required |
| 5 | **Too many languages** | `syncLanguages` = all 15 site languages | Sync only active languages |
| 6 | **Thread tuning**: too few threads (CPU idle) or too many (DB pool exhausted, lock waits, deadlocks) | Thread dump: workers waiting on `getConnection`; DB lock waits | Tune `maxThreads` (e.g. 4–16) **together with** `db.pool.maxActive`. Measure, don't guess |
| 7 | **DB contention**: running at the same time as Solr full indexing, a big ImpEx, or another sync | Overlapping cron job times; DB lock waits / deadlock errors | Schedule jobs in sequence (import → sync → index); prevent overlapping runs of the same job |
| 8 | **Missing or poor DB indexes / statistics** | Slow-query log shows queries on `itemsynctimestamps`, or lookups by code + catalogVersion | Add indexes (sourceItem, syncJob / code + catalogVersion), update DB statistics |
| 9 | **`ItemSyncTimestamp` bloat**: orphaned rows left by deleted items, multiple jobs per catalog | Table much larger than the number of items × jobs | Clean up orphaned timestamps (cleanup job / script), remove unused sync jobs |
| 10 | **Many pending references**: wrong `rootTypes` order (Product before Category, Media last) | Long pending phase in the logs | Order root types by dependency: Category → MediaContainer/Media → Product → PriceRow/References |
| 11 | **`removeMissingItems` on a huge target** | Long remove phase | Keep it, but make deletions in Staged rare and batch them; or run removal separately |
| 12 | **Cluster/cache effects**: cache invalidation messages on every node for every copied item; sync running on a storefront node | Storefront slowness during sync; high invalidation traffic | Run sync on the **backgroundProcessing** aspect/node (CCv2); keep storefront nodes free |
| 13 | **JVM issues**: GC pauses, low heap with a big copy cache | GC logs, heap usage | Tune heap / `copyCacheSize`, check for memory leaks in listeners |
| 14 | **Media binary handling** (large files, external storage latency) | Time spent in media storage calls | Check that media files aren't physically copied unnecessarily, and check storage latency |

### Step 3: Tools to use

| Tool | What it shows |
|------|---------------|
| Backoffice cron job view + logs | Duration, result, per-run log |
| HAC → Monitoring → Thread dump (take 3–5, 10 s apart) | Where workers are stuck: DB, interceptor, lock |
| HAC → FlexibleSearch | Counts of changed items, timestamp bloat |
| HAC → Monitoring → Database / JDBC logging (briefly!) | Slow or repeated queries |
| DB slow-query log / execution plans | Missing indexes |
| Dynatrace (CCv2) / APM | Hot methods, DB time vs app time |
| GC logs / heap | Memory pressure |
| Kibana (CCv2 logs) | Sync logs across nodes |

### Step 4: Fix and prevent (the improvement plan)

1. **Reduce work:** real deltas from imports, no no-op saves, only the needed root types, attributes and languages
2. **Make each item cheaper:** lightweight interceptors, no per-item external calls or index events, audit off for synced types if allowed
3. **Parallelize safely:** tune `maxThreads` with the DB pool and run on a dedicated background node
4. **Orchestrate:** import → sync → Solr update index as a chain, with no overlaps; frequent small syncs instead of one huge nightly sync
5. **Split** very large catalogs into several sync jobs (e.g. by root type, or a separate job for media/classification)
6. **Housekeeping:** clean orphaned `ItemSyncTimestamp` rows, keep DB statistics fresh
7. **Monitor:** alert when sync duration or item count goes over a threshold
8. **Test before go-live** with production-sized data

### Example story (STAR format; adapt it to your project)

> **Situation:** Product sync on a catalog of ~600k products took over 5 hours every night, so morning price changes went live late.
> **Task:** Get the sync under 1 hour.
> **Action:** The changed-item count showed ~550k "changed" items every night, although the PIM only sent ~5k real updates. The PIM import re-saved every product, which updated `modifiedtime`. I changed the import to compare values and skip unchanged products. Thread dumps also showed workers inside a custom `PrepareInterceptor` that recalculated a search keyword field on every save. I skipped it for Online-target saves and moved it to the Staged side. I reduced `syncLanguages` from 6 to the 3 active ones, put Category before Product in `rootTypes`, tuned `maxThreads` from 2 to 8 together with the DB pool, and made sync run on the background node after the import, followed by a Solr update index.
> **Result:** The sync processed ~5k items and finished in about 12 minutes, and the storefront showed no slowdown during the run.

---

## Rapid-fire follow-up questions

**Q. What is the difference between Staged and Online?**
Staged is the working copy edited by business users. Online is the published copy that the storefront, OCC and Solr read. Sync publishes Staged → Online.

**Q. How does sync know what changed?**
It compares each source item's `modifiedtime` with the `lastSyncSourceModifiedTime` stored in `ItemSyncTimestamp` for that item and job.

**Q. How are references handled during sync?**
References to catalog-aware items are translated to the target counterpart (same unique key in the target version). References to non-catalog items are copied as is. Missing counterparts become pending and are resolved later in the run.

**Q. Are stock levels synchronized?**
No. `StockLevel` is not catalog-aware; it belongs to a warehouse and product code, so it applies immediately. Price rows are synchronized only when they are tied to a catalog version.

**Q. What happens if I edit Online directly?**
The change works immediately, but the next sync of that item overwrites it with the Staged values. Always edit Staged.

**Q. How do you exclude one attribute from sync?**
With a `SyncAttributeDescriptorConfig` on the job, setting `includedInSync=false`.

**Q. What is `removeMissingItems`?**
When true, Online items without a Staged source are deleted during the sync, so deletions are published too.

**Q. Why must `rootTypes` be ordered?**
So that dependencies (categories, media) exist in the target before the items that reference them (products). This avoids pending references and extra passes.

**Q. Do interceptors run during sync?**
Yes. Saving the target item goes through the service layer, so interceptors and listeners run for every copied item. That is a common cause of slow syncs.

**Q. Does sync update Solr?**
Not by itself. Run a Solr update index on the Online version after the sync, or chain it with a trigger.

**Q. Full sync vs normal sync?**
A normal sync is a delta based on timestamps. A full sync ignores the timestamps and re-processes everything. It is slow and meant for recovery.

**Q. Can two syncs run in parallel on the same catalog?**
They should not. Overlapping runs cause lock contention and inconsistent results, so prevent overlaps and chain the jobs.

**Q. How is a content catalog (CMS) sync different?**
The mechanism is the same. The root types are CMS items: pages, slots, components, `ContentSlotForPage`/`ContentSlotForTemplate` relations and media. SmartEdit/Backoffice also offers page-level sync.

---

## One-page cheat sheet

```
SYNC = CatalogVersionSyncJob (definition) + CatalogVersionSyncCronJob (run)
       source Staged → target Online, rootTypes ordered, syncLanguages, attribute configs
DELTA = item.modifiedtime  >  ItemSyncTimestamp.lastSyncSourceModifiedTime
PHASES = scan → copy (maxThreads) → pending refs → remove missing → update timestamps
REFS = catalog item → translated to Online counterpart | non-catalog → same reference
AFTER = Solr update index on Online

SLOW SYNC CHECKLIST
 1 changed count ≈ total?  → mass touches / no-op saves / full sync flag
 2 heavy relations?        → features, prices, media, languages
 3 interceptors/listeners? → thread dump, skip on sync, move side effects
 4 threads vs DB pool?     → tune maxThreads + db.pool.maxActive
 5 contention?             → import → sync → index, no overlaps, background node
 6 DB?                     → indexes, stats, ItemSyncTimestamp bloat
 7 rootTypes order?        → Category → Media → Product → PriceRow
```

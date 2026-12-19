# Cache — Interview Scenarios

## 30-second answer

> "SAP Commerce has a region cache managed by the `CacheController`. The main regions are entity, query and typesystem, defined in `core-cache.xml`, and I tune their size and eviction policy with `regioncache.*` properties, watching hits and evictions in HAC. When a model is saved, the platform invalidates the entity and the related queries on all nodes through the cluster broadcast, so I never clear it myself. For my own data I either create a custom region, with a `CacheKey` with equals/hashCode, an `EHCacheRegion` bean with `handledTypes`, and `cacheController.getWithLoader`, or for remote calls with a TTL I use Spring `@Cacheable` with a JCache/ehcache manager. Custom caches are per node, so I keep them fresh with a TTL or a cluster-aware event. In OCC I use `@Cacheable` with `CommerceCacheKeyGenerator` and `@CacheControl` headers, and a CDN in front for public data."

## 2-minute project story

> "Our PDP called the ERP for delivery dates and loaded loyalty rules from the DB on every request. Under load the ERP timed out and response times went over 3 seconds. For the ERP call I added Spring `@Cacheable` on the `DeliveryTimeService` with a JCache cache, a 10-minute TTL and 10,000 entries. The key was product + warehouse + country, because the first version forgot the country and Germany got UK delivery dates. For loyalty rules, which business users edit in Backoffice, I created a custom region: a `LoyaltyRuleCacheKey` with tenant and code, an `EHCacheRegion` with `handledTypes` for our key's type code, and the service uses `cacheController.getWithLoader`. Invalidation is a `ClusterAwareEvent` + `TransactionAwareEvent` published by an interceptor, so all four nodes drop the entry after the commit. In HAC we saw the entity region at 100% with lots of evictions, so we raised `regioncache.entityregion.size` and checked the heap in Dynatrace. We also set `setDisableCaching(true)` on a stock query that was invalidated every second. PDP time went down to about 400 ms."

---

## Scenario questions

**Q1. What caches exist in SAP Commerce?**
- The platform region cache: entity, query and typesystem regions, via `CacheController`.
- Spring caches (OCC `productCache` and others, plus your own `@Cacheable`).
- Custom regions you define.
- Solr's own caches.
- HTTP/CDN/SSR caching outside the JVM.

**Q2. How do you configure the platform cache?**
Set properties in `local.properties`: `regioncache.entityregion.size`, `regioncache.querycacheregion.size`, `regioncache.typesystemregion.size`, `*.evictionpolicy` (LRU/LFU/FIFO) and `regioncache.stats.enabled`. Tune them using hits, misses and evictions in HAC → Monitoring → Cache, and watch the heap.

**Q3. How is the cache kept consistent in a cluster?**
On save or remove, the platform invalidates the entity (by PK) and queries (by type code) locally and broadcasts the invalidation to the other nodes over JGroups. Custom caches don't get this, so use a TTL or a cluster-aware event.

**Q4. How do you create a custom cache the Hybris way?**
1. A `CacheKey` implementation (type code, tenant, `equals`/`hashCode`).
2. A region bean (`EHCacheRegion` with name, maxEntries, evictionPolicy, `handledTypes` = your type code), registered with the cache controller.
3. In the service, `cacheController.getWithLoader(key, loader)`.
4. Invalidate with `cacheController.invalidate(key)` plus a cluster event for all nodes.

**Q4a. How is the region cache configured in XML?**
In `core-cache.xml`, each region is a Spring bean (usually `EHCacheRegion`) with constructor args for name, maxEntries, evictionPolicy, statsEnabled and exclusiveComputation, plus a `handledTypes` array. All regions are in `cacheRegionsList`, which the `cacheController` uses to route each key by its type code. Entity uses `__NO_QUERY__`, and query uses `__QUERY_CACHE__`. Properties fill in the sizes. You add a region by defining a bean in your core spring file and adding it to the list with a `listMergeDirective` (or a registrar). You change an OOTB region by redefining the bean with the same name.

**Q4b. One type is pushing everything out of the entity cache. What do you do?**
Create a dedicated region whose `handledTypes` is that type's code (for example PriceRow), and add it to `cacheRegionsList`. The most specific match wins, so that type now uses its own region, and the entity region's hit ratio for other types goes up. Check it in HAC → Monitoring → Cache.

**Q5. Region cache vs Spring `@Cacheable`?**
A region cache is integrated with Hybris (HAC stats, tenant-aware, the `CacheController` API), and is good for platform-like data. Spring Cache is simpler with annotations and TTL, and is good for remote call results. Both are per node, and neither is cleared automatically when your data changes.

**Q6. `@Cacheable` doesn't work. Why?**
- The method is called from inside the same class (no proxy).
- The class isn't a Spring bean in the context that has caching enabled.
- The wrong `cacheManager` or cache name.
- The key includes a changing value, so it's always a miss.
- `unless`/`condition` exclude the result.

**Q7. A customer sees another site's (or customer's) data. Why?**
The cache key is missing context: site, language, currency, user or B2B unit. In OCC, use `CommerceCacheKeyGenerator` with user/currency flags. Don't cache user-specific data with shared keys, and don't mark it `PUBLIC` for the CDN.

**Q8. Data was changed in the DB with SQL and the site still shows the old value. Why?**
The platform invalidation is triggered only by platform saves. Direct SQL bypasses it, so every node keeps the cached entity. Clear the cache on all nodes (or restart) and never update the DB directly. Use ImpEx or ModelService.

**Q9. The query cache hit ratio is very low. Why, and what do you do?**
The queried types change often, and every change of a type drops all cached queries on that type. Disable caching for those queries with `FlexibleSearchQuery.setDisableCaching(true)` so they don't push useful entries out. Also check whether the queries use parameters, since queries with inline values create a new key each time.

**Q10. You increased the entity cache, and now there are GC pauses. Why?**
Each entry uses heap. A cache that's too big causes long GC and even OOM. Size it from hit/eviction stats and heap headroom, not "as big as possible". Load test after the change.

**Q11. How do you cache an OCC endpoint?**
Server side, `@Cacheable` with a key built from `CommerceCacheKeyGenerator.generateKey(user?, currency?, params…, fields)` and a TTL in the OCC cache config. Client/CDN side, `@CacheControl(directive=PUBLIC, maxAge=…)` only for data that's the same for everyone. For carts, users and orders, `NO_CACHE`.

**Q12. When should you not cache?**
Carts, checkout, orders, per-customer prices without user keys, permission-dependent data, stock used for validation, and Models or large objects.

**Q13. HAC "Clear cache" didn't fix stale data. Why?**
It clears only the region caches, and only on the node you hit. It doesn't clear Spring caches, the CDN, the browser or Solr. The real cause might be Staged vs Online, the index, or the cluster broadcast. Find the layer first.

**Q14. Why not just use a static `HashMap`?**
It has no size limit (memory leak), no eviction, no TTL, no stats, no tenant awareness, and no invalidation. It also isn't thread-safe unless you use a concurrent map. Use a region cache or a Spring cache.

---

## Rapid-fire follow-ups

| Question | Short answer |
|---|---|
| Entry point of the platform cache? | `CacheController` (`cacheController` bean) |
| Where are the regions defined? | `core-cache.xml` |
| List of regions bean? | `cacheRegionsList` (used by `cacheController`) |
| Entity region `handledTypes`? | `__NO_QUERY__` (all types except queries) |
| Query region `handledTypes`? | `__QUERY_CACHE__` |
| Add a region via XML? | Region bean + `listMergeDirective` on `cacheRegionsList` (or a registrar) |
| Own region for one type? | `handledTypes` = that type code; most specific match wins |
| Change an OOTB region? | Redefine the bean with the same name in your extension |
| Main regions? | `entityCacheRegion`, `queryCacheRegion`, `typesystemCacheRegion` |
| Entity cache size property? | `regioncache.entityregion.size` |
| Eviction policies? | LRU, LFU, FIFO |
| Stats? | `regioncache.stats.enabled=true`, HAC → Monitoring → Cache |
| Entity invalidated by? | PK, on save/remove, cluster-wide |
| Query invalidated by? | Type code (any change on that type) |
| Skip the query cache? | `query.setDisableCaching(true)` |
| Direct SQL update? | Bypasses invalidation, so data is stale |
| Custom key must have? | Type code, tenant id, `equals`/`hashCode` |
| Route a key to a region? | Region `handledTypes` contains the key's type code |
| Get or load? | `cacheController.getWithLoader(key, loader)` |
| Invalidate locally? | `cacheController.invalidate(key)` |
| Invalidate on all nodes? | Cluster-aware (+ transaction-aware) event + listener |
| Simple TTL cache? | Spring `@Cacheable` + JCache/ehcache config |
| `@Cacheable` self-call? | Not cached (proxy bypassed) |
| OCC key helper? | `CommerceCacheKeyGenerator.generateKey(...)` |
| OCC HTTP headers? | `@CacheControl(directive, maxAge)` |
| CDN-safe responses? | Only public, same for all users, no auth |
| HAC clear cache scope? | Region caches, current node only |
| Cache Models? | No; cache DTOs or IDs |

# Cache Configuration and Custom Caches in SAP Commerce (Hybris)

## Why this topic matters

Caching is the first fix for slow pages and the first suspect when *"the change isn't showing"*. Interviewers ask:

- *"What caches does Hybris have, and how do you configure them?"*
- *"How do you create your own cache?"*
- *"How is the cache kept in sync across cluster nodes?"*
- *"How do you cache an OCC response or a slow ERP call?"*

```
 Browser / Spartacus
     │  (1) HTTP cache / CDN  ── Cache-Control headers, @CacheControl in OCC, Akamai/CDN, SSR cache
     ▼
 OCC / Storefront controller
     │  (2) Spring Cache       ── @Cacheable("productCache") in OCC, your own CacheManager
     ▼
 Facade / Service
     │  (3) Custom region cache── cacheController.getWithLoader(key, loader)  ← YOUR CACHE
     ▼
 ModelService / FlexibleSearch
     │  (4) Platform region cache ── entityCacheRegion, queryCacheRegion, typesystemCacheRegion
     ▼                                (auto-invalidated across the cluster on save)
 Database          Solr has its own caches (query/filter/document) for search
```

---

## Files in this topic

| # | File | Focus |
|---|------|-------|
| 01 | [01-cache-deep-dive.md](01-cache-deep-dive.md) | Cache layers, platform region cache config, invalidation and cluster, custom region cache end to end, Spring `@Cacheable` cache, OCC caching, HTTP/CDN, monitoring and tuning, pitfalls |
| 02 | [02-cache-interview-scenarios.md](02-cache-interview-scenarios.md) | 30-sec answer, 2-min story, scenario Q&A, rapid-fire table |

Related: `../event-system/` (cluster-wide cache clear), `../converter-populator/` (performance).

---

## Stepwise agenda (study in this order)

| Step | Topic | Outcome |
|------|-------|---------|
| 1 | Cache layers: HTTP/CDN → Spring Cache → region cache → DB; Solr | Draw the picture |
| 2 | Platform region cache: `CacheController`, regions, `core-cache.xml` | Know what exists OOTB |
| 3 | Configure regions: size, eviction policy, stats (`regioncache.*` properties) | Tune the entity and query cache |
| 3a | XML config: `core-cache.xml`, `cacheRegionsList`, region beans, `handledTypes` (`__NO_QUERY__`, `__QUERY_CACHE__`, type codes), per-type region, overriding an OOTB region | Change the cache structure, not only its size |
| 4 | How invalidation works: save → invalidation → cluster broadcast | Explain why you don't clear it yourself |
| 5 | Query cache details: when it's invalidated, `setDisableCaching` | Avoid stale or useless query caching |
| 6 | Custom region cache: `CacheKey`, `CacheValueLoader`, region bean, `handledTypes` | Build your own cache the Hybris way |
| 7 | Invalidating custom caches: TTL, explicit invalidate, cluster-aware event | Keep all nodes in sync |
| 8 | Spring Cache (`@Cacheable`) with ehcache/JCache: config, TTL, key, pitfalls | The simple alternative |
| 9 | OCC: `@Cacheable` caches, `CommerceCacheKeyGenerator`, `@CacheControl` headers | Cache API responses |
| 10 | HTTP cache, CDN, Spartacus SSR cache | Cache outside the JVM |
| 11 | Monitoring: HAC → Monitoring → Cache (hits, misses, evictions), tuning | Pick the right size |
| 12 | What not to cache: user-specific data, carts, prices per user, security | Avoid data leaks |
| 13 | Troubleshooting: stale data, low hit ratio, OOM, cluster issues | Fix production problems |
| 14 | Interview scenarios (doc 02) | Practice the answers out loud |

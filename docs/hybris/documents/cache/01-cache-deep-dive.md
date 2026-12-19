# Cache Configuration and Custom Caches — Deep Dive

> Class, bean and property names below are from SAP Commerce 6.x–2211. They can differ slightly by version, so check `core-cache.xml` and the `CacheController` interface in your platform before you copy them.

## 1. The cache layers

| Layer | What is cached | Who invalidates it | You configure |
|---|---|---|---|
| HTTP / CDN / SSR | Whole responses (pages, OCC JSON, images) | TTL (`Cache-Control`, `max-age`) | Headers, CDN rules |
| Spring Cache (`@Cacheable`) | Method results (OCC lookups, your service calls) | TTL / explicit evict | Cache manager + ehcache/JCache config |
| **Custom region cache** | Your computed data (rules, ERP results, config) | You (explicit, TTL, cluster event) | Region bean + key + loader |
| **Platform region cache** | Items (entity), FlexibleSearch results (query), type system | **Platform, automatically, cluster-wide** | `regioncache.*` properties |
| Solr | Search results, filters, documents | Solr on commit / reindex | `solrconfig.xml` |

## 2. The platform region cache

The platform region cache lives in the `core` extension, package `de.hybris.platform.regioncache`.

- **`CacheController`** (bean `cacheController`) is the entry point. It sends each key to a **region** based on the key's **type code**.
- A **region** is a named in-memory map with a max size and an eviction policy.
- Defined in `platform/ext/core/resources/core-cache.xml`.

| Region | Holds | Typical property |
|---|---|---|
| `entityCacheRegion` | Item attribute data by PK (what `modelService.get(pk)` and getters use) | `regioncache.entityregion.size` |
| `queryCacheRegion` | FlexibleSearch result PK lists | `regioncache.querycacheregion.size` |
| `typesystemCacheRegion` | Type system metadata | `regioncache.typesystemregion.size` |

Additional regions (media, ACL, and so on) may exist depending on the version and extensions. Look at HAC → Monitoring → Cache to see all regions on your system.

### Configure the size and eviction policy (`local.properties`)

```properties
# Entity cache: the most important one
regioncache.entityregion.size=500000
regioncache.entityregion.evictionpolicy=LRU          # LRU | LFU | FIFO

# Query cache
regioncache.querycacheregion.size=200000
regioncache.querycacheregion.evictionpolicy=LRU

# Type system
regioncache.typesystemregion.size=50000

# Statistics (hits, misses) visible in HAC
regioncache.stats.enabled=true
```

- Size = **number of entries**, not MB. A bigger cache means more heap. Watch GC and heap after increasing it.
- **LRU** (least recently used) is the safe default. **LFU** (least frequently used) suits stable hot sets. **FIFO** is rarely useful.
- Pre-6.x systems used `cache.main=...`. That's legacy, and you'll only see it in old projects.

## 2a. XML configuration of the region cache (`core-cache.xml`)

Properties change **size and policy** only. The **structure** (which regions exist, which class each region uses, and which types go to which region) is Spring XML.

> Always open `platform/ext/core/resources/core-cache.xml` in **your** version first. Bean names, constructor args, the list name and the special `handledTypes` values below are what it typically looks like in 6.x–2211, but they can differ.

### What the OOTB XML looks like (simplified)

```xml
<!-- core-cache.xml (platform) -->

<!-- 1. The controller: routes every CacheKey to a region -->
<bean id="cacheController" class="de.hybris.platform.regioncache.DefaultCacheController">
    <property name="regions" ref="cacheRegionsList"/>
    ...
</bean>

<!-- 2. The list of all regions -->
<util:list id="cacheRegionsList">
    <ref bean="entityCacheRegion"/>
    <ref bean="queryCacheRegion"/>
    <ref bean="typesystemCacheRegion"/>
</util:list>

<!-- 3. Each region = one bean -->
<bean name="entityCacheRegion" class="de.hybris.platform.regioncache.region.impl.EHCacheRegion">
    <constructor-arg name="name"                 value="entityCacheRegion"/>
    <constructor-arg name="maxEntries"           value="${regioncache.entityregion.size}"/>
    <constructor-arg name="evictionPolicy"       value="${regioncache.entityregion.evictionpolicy}"/>
    <constructor-arg name="statsEnabled"         value="${regioncache.stats.enabled}"/>
    <constructor-arg name="exclusiveComputation" value="${regioncache.exclusivemode}"/>
    <property name="handledTypes">
        <array>
            <value>__NO_QUERY__</value>          <!-- all item types, but not query results -->
        </array>
    </property>
</bean>

<bean name="queryCacheRegion" class="de.hybris.platform.regioncache.region.impl.EHCacheRegion">
    <constructor-arg name="name"           value="queryCacheRegion"/>
    <constructor-arg name="maxEntries"     value="${regioncache.querycacheregion.size}"/>
    <constructor-arg name="evictionPolicy" value="${regioncache.querycacheregion.evictionpolicy}"/>
    ...
    <property name="handledTypes">
        <array>
            <value>__QUERY_CACHE__</value>       <!-- only FlexibleSearch results -->
        </array>
    </property>
</bean>

<bean name="typesystemCacheRegion" class="...">     <!-- often a region with no or very large eviction -->
    <property name="handledTypes">
        <array>
            <value>...type codes of ComposedType, AttributeDescriptor, etc...</value>
        </array>
    </property>
</bean>
```

### The building blocks

| Piece | Meaning |
|---|---|
| `cacheController` | Gets every `CacheKey`, looks at `key.getTypeCode()`, and picks the region whose `handledTypes` matches |
| `cacheRegionsList` | All registered regions. A region that isn't in it is never used |
| Region class | `EHCacheRegion` (most common, LRU/LFU/FIFO). Simpler built-ins exist, such as an LRU-only region and an unlimited region, depending on the version |
| `name` | Shown in HAC → Monitoring → Cache |
| `maxEntries` | Max number of entries (usually read from a `regioncache.*` property) |
| `evictionPolicy` | `LRU`, `LFU`, `FIFO` |
| `statsEnabled` | Hits and misses in HAC |
| `exclusiveComputation` | Only one thread loads a missing key; the others wait for it |
| `handledTypes` | Which keys go here: item **type codes** (`1` = Product, and so on), your own string codes, or special values |

**Special `handledTypes` values** (check the exact names in your `core-cache.xml`):

| Value | Goes to this region |
|---|---|
| `__ALL_TYPES__` | Every key type |
| `__NO_QUERY__` | All item (entity) types, but not query results |
| `__QUERY_CACHE__` | FlexibleSearch query results only |
| `1`, `55`, … | Only entities of that type code (from `items.xml` `deployment typecode`, or HAC → type system) |
| `__LOYALTY_RULE__` | Your custom key type code (section 4) |

**Routing rule:** the most specific match wins. A region that lists type code `1` takes Product entities, even though `entityCacheRegion` has `__NO_QUERY__`.

### Use case 1 — give a busy type its own region

**Problem:** a type with lots of items (for example `PriceRow` or `StockLevel`, or millions of `Product` variants) fills `entityCacheRegion` and pushes everything else out. Hit ratio drops for all types.

**Fix:** a dedicated region for that type, so it competes only with itself.

```xml
<!-- mycore/resources/mycore-cache-spring.xml (imported from mycore-spring.xml, or listed in mycore.application-context) -->

<bean name="priceRowCacheRegion" class="de.hybris.platform.regioncache.region.impl.EHCacheRegion">
    <constructor-arg name="name"                 value="priceRowCacheRegion"/>
    <constructor-arg name="maxEntries"           value="${regioncache.pricerowregion.size}"/>
    <constructor-arg name="evictionPolicy"       value="LRU"/>
    <constructor-arg name="statsEnabled"         value="${regioncache.stats.enabled}"/>
    <constructor-arg name="exclusiveComputation" value="false"/>
    <property name="handledTypes">
        <array>
            <value>1055</value>      <!-- PriceRow type code: check it in your system -->
        </array>
    </property>
</bean>

<!-- add it to the platform list (option A: merge directive) -->
<bean depends-on="cacheRegionsList" parent="listMergeDirective">
    <property name="add" ref="priceRowCacheRegion"/>
</bean>

<!-- option B, if your version has a registrar class:
<bean class="de.hybris.platform.regioncache.region.CacheRegionRegistrar" c:region-ref="priceRowCacheRegion"/> -->
```

```properties
regioncache.pricerowregion.size=300000
```

Check in HAC → Monitoring → Cache: a new row `priceRowCacheRegion` with its own hits, misses and evictions. The entity region's hit ratio should go up.

> Find a type code: HAC → FlexibleSearch `SELECT {code}, {itemtypecode} FROM {ComposedType} WHERE {code}='PriceRow'`, or the `deployment typecode` in `items.xml`.

### Use case 2 — change an OOTB region (class or `handledTypes`)

Properties cover size and policy. For anything else, **redefine the bean with the same name** in your extension (it loads later, so the last definition wins; see `../bean-override/`):

```xml
<bean name="queryCacheRegion" class="de.hybris.platform.regioncache.region.impl.EHCacheRegion">
    <constructor-arg name="name"                 value="queryCacheRegion"/>
    <constructor-arg name="maxEntries"           value="${regioncache.querycacheregion.size}"/>
    <constructor-arg name="evictionPolicy"       value="LFU"/>
    <constructor-arg name="statsEnabled"         value="true"/>
    <constructor-arg name="exclusiveComputation" value="true"/>   <!-- changed -->
    <property name="handledTypes">
        <array><value>__QUERY_CACHE__</value></array>
    </property>
</bean>
```

- Your extension needs `requires-extension` on the extension that defines the bean, and core always loads first.
- Copy the **whole** OOTB definition and change only what you need. A missing constructor arg fails at startup.
- Do this rarely. Most projects only need properties and, sometimes, a per-type region.

### Use case 3 — your own data in your own region

Same XML pattern, but `handledTypes` is your own string code, and your `CacheKey.getTypeCode()` returns it. Full example: section 4.

### Where the XML goes and how it's loaded

| Option | How |
|---|---|
| In your extension's spring file | Put the beans in `mycore-spring.xml` (the core context, the same as `cacheController`) |
| Separate file | `mycore-cache-spring.xml`, then `<import resource="mycore-cache-spring.xml"/>` in `mycore-spring.xml` |
| Not in the web context | Region beans must be in the **core** context. The `cacheController` can't see web-context beans |

### Checklist after changing the XML

1. `ant all` → restart (region beans are created at startup; there's no hot reload).
2. HAC → Monitoring → Cache: your region is listed with the right max size and policy.
3. Load the data, and the hits go up in your region (not in `entityCacheRegion`).
4. Watch heap and GC under load.

## 3. How platform invalidation works

```
modelService.save(product)   (node 0)
   │
   ├─ DB update
   ├─ local invalidation: remove entity PK + query results that depend on typecode "Product"
   └─ cluster broadcast (JGroups): "invalidate Product, pk=8796..." ──▶ node 1, 2, 3 do the same
```

- **Entity** entries are invalidated **by PK**.
- **Query** entries are invalidated **by type code**: any query on `{Product}` is dropped when any Product changes. So on types that change very often, the query cache gives little benefit.
- This works **only for changes made through the platform** (ModelService, Jalo, ImpEx). **A direct SQL update in the DB bypasses it**, so nodes keep stale data until you clear the cache or restart. Never write to the DB directly.
- If node B shows old data after a save on node A, the **cluster broadcast is broken** (see `../event-system/`, section 7).

### Turn off the query cache for one query

```java
FlexibleSearchQuery q = new FlexibleSearchQuery("SELECT {pk} FROM {StockLevel} WHERE ...");
q.setDisableCaching(true);       // the result changes all the time, so caching only wastes memory
```

Use it for volatile data (stock, carts, sessions) and for big one-off queries in CronJobs that would push useful entries out of the cache.

## 4. Custom region cache — the Hybris way

Use it for data that is **expensive to compute or fetch**, **read often**, and **the same for many users**: loyalty rules, ERP lookups by product, CMS config, external delivery-time tables.

You get eviction, size limits, statistics in HAC, tenant awareness, and a single `CacheController` API.

### Step 1 — the cache key

```java
public class LoyaltyRuleCacheKey implements CacheKey {

    public static final String TYPE_CODE = "__LOYALTY_RULE__";   // routes the key to our region

    private final String ruleCode;
    private final String tenantId;

    public LoyaltyRuleCacheKey(String ruleCode, String tenantId) {
        this.ruleCode = ruleCode;
        this.tenantId = tenantId;
    }

    @Override public CacheUnitValueType getCacheValueType() { return CacheUnitValueType.SERIALIZABLE; }
    @Override public Object getTypeCode() { return TYPE_CODE; }
    @Override public String getTenantId() { return tenantId; }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof LoyaltyRuleCacheKey)) return false;
        LoyaltyRuleCacheKey that = (LoyaltyRuleCacheKey) o;
        return ruleCode.equals(that.ruleCode) && tenantId.equals(that.tenantId);
    }

    @Override
    public int hashCode() { return Objects.hash(ruleCode, tenantId); }
}
```

**`equals`/`hashCode` are a must.** Without them every lookup is a miss and the cache grows forever.

### Step 2 — the region (`mycore-spring.xml` or `mycore-cache-spring.xml`)

```xml
<bean name="loyaltyRuleCacheRegion" class="de.hybris.platform.regioncache.region.impl.EHCacheRegion">
    <constructor-arg name="name" value="loyaltyRuleCacheRegion"/>
    <constructor-arg name="maxEntries" value="${regioncache.loyaltyrule.size}"/>
    <constructor-arg name="evictionPolicy" value="${regioncache.loyaltyrule.evictionpolicy}"/>
    <constructor-arg name="statsEnabled" value="${regioncache.stats.enabled}"/>
    <constructor-arg name="exclusiveComputation" value="false"/>
    <constructor-arg name="ttlSeconds" value="${regioncache.loyaltyrule.ttl}"/>   <!-- if your version supports TTL -->
    <property name="handledTypes">
        <array>
            <value>__LOYALTY_RULE__</value>
        </array>
    </property>
</bean>

<!-- register the region with the CacheController -->
<bean id="loyaltyRuleCacheRegionRegistrar"
      class="de.hybris.platform.regioncache.region.CacheRegionRegistrar"
      c:region-ref="loyaltyRuleCacheRegion"/>
```

`project.properties`:

```properties
regioncache.loyaltyrule.size=5000
regioncache.loyaltyrule.evictionpolicy=LRU
regioncache.loyaltyrule.ttl=600
```

- `handledTypes` = the type codes whose keys go to this region. Your key's `getTypeCode()` must match.
- Other region classes exist (for example simple LRU/LFU implementations). `EHCacheRegion` is the common choice.
- In some versions you add the region to the `cacheRegionsList` with a `listMergeDirective` instead of a registrar. Check how `core-cache.xml` registers its own regions and do the same.
- `exclusiveComputation=true` means that if 10 threads miss the same key at once, only one runs the loader and the others wait. Use it for very expensive loaders.

### Step 3 — use it in a service

```java
public class DefaultLoyaltyRuleService implements LoyaltyRuleService {

    private CacheController cacheController;
    private TenantService tenantService;
    private LoyaltyRuleDao loyaltyRuleDao;
    private Converter<LoyaltyRuleModel, LoyaltyRuleData> loyaltyRuleConverter;

    @Override
    public LoyaltyRuleData getRule(String code) {
        CacheKey key = new LoyaltyRuleCacheKey(code, tenantService.getCurrentTenantId());
        return cacheController.getWithLoader(key, k -> loadRule(code));     // CacheValueLoader
    }

    private LoyaltyRuleData loadRule(String code) {
        return loyaltyRuleConverter.convert(loyaltyRuleDao.findByCode(code));
    }

    public void invalidate(String code) {
        cacheController.invalidate(new LoyaltyRuleCacheKey(code, tenantService.getCurrentTenantId()));
    }
}
```

Rules for cached values:
- **Cache DTOs, Strings or numbers, not Models.** A Model is tied to a session and becomes stale. A cached Model shared between threads causes strange bugs.
- Cached values must be **immutable**, or treated as read-only. One caller changing a cached object changes it for everyone.
- Don't cache `null` by accident. Decide whether "not found" should be cached (with a short TTL).

### Step 4 — keep it fresh

A custom region is **not** invalidated automatically when `LoyaltyRule` items change: your key's type code is your own. Choose one or more of these:

| Strategy | How | When |
|---|---|---|
| **TTL** | `ttlSeconds` on the region (or a time inside the value) | Data from external systems; a few minutes of staleness is OK |
| **Explicit invalidate** | `cacheController.invalidate(key)` from an interceptor or service | Single node, or together with the next row |
| **Cluster-aware event** | Interceptor publishes `ClearLoyaltyCacheEvent` (`ClusterAwareEvent` + `TransactionAwareEvent`); a listener on **each node** invalidates locally | Multi-node and data edited in Backoffice. **The usual production answer** |
| **Clear on deploy/import** | Publish the event at the end of an import CronJob or hot folder load | Bulk loads |

Full event + listener + interceptor code: `../event-system/01-event-system-deep-dive.md`, section 10.

> `cacheController.invalidate(...)` acts on the **local node only**. Cluster-wide = an event.

## 5. Spring Cache (`@Cacheable`) — the simple alternative

Good for caching a **method result** with a TTL, especially results of remote calls.

### Config (ehcache 3 / JCache style)

```xml
<!-- mycore-spring.xml -->
<cache:annotation-driven cache-manager="myCacheManager" key-generator="myKeyGenerator"/>   <!-- only if not already enabled; see pitfalls -->

<bean id="myJCacheManagerFactory" class="org.springframework.cache.jcache.JCacheManagerFactoryBean">
    <property name="cacheManagerUri" value="classpath:/mycore/cache/ehcache-mycore.xml"/>
</bean>

<bean id="myCacheManager" class="org.springframework.cache.jcache.JCacheCacheManager">
    <property name="cacheManager" ref="myJCacheManagerFactory"/>
</bean>
```

`resources/mycore/cache/ehcache-mycore.xml`:

```xml
<config xmlns="http://www.ehcache.org/v3">
    <cache alias="erpStockCache">
        <expiry><ttl unit="seconds">60</ttl></expiry>
        <heap unit="entries">10000</heap>
    </cache>
    <cache alias="deliveryTimeCache">
        <expiry><ttl unit="minutes">30</ttl></expiry>
        <heap unit="entries">5000</heap>
    </cache>
</config>
```

> Older versions (Spring 4/5 + ehcache 2) use `EhCacheManagerFactoryBean` + `EhCacheCacheManager` and an ehcache 2 `ehcache.xml` (`<cache name="..." maxEntriesLocalHeap="..." timeToLiveSeconds="..."/>`). Match what your platform ships. Look at how `commercewebservices` configures its cache.

### Use it

```java
public class DefaultErpStockService implements ErpStockService {

    @Override
    @Cacheable(cacheManager = "myCacheManager", cacheNames = "erpStockCache",
               key = "#productCode + '_' + #warehouseCode", unless = "#result == null")
    public Long getStock(String productCode, String warehouseCode) {
        return erpClient.fetchStock(productCode, warehouseCode);     // slow remote call
    }

    @CacheEvict(cacheManager = "myCacheManager", cacheNames = "erpStockCache", allEntries = true)
    public void clearStockCache() { }
}
```

### Spring Cache pitfalls

- **Proxies:** `@Cacheable` works only when the method is called **through the Spring bean**. `this.getStock()` from the same class skips the cache.
- **Bean must be a Spring bean** in the context that has caching enabled (core vs web context).
- **Don't add a second `<cache:annotation-driven>`** if one already exists in the same context. Name the `cacheManager` on each annotation instead.
- **The key must include everything that changes the result:** site, language, currency, user group. A missing site in the key means site A's data is served to site B.
- **Per node and not cluster-invalidated:** use a short TTL, or evict through a cluster-aware event.
- **No statistics in HAC** (unlike region caches). Expose them through JMX or ehcache stats if needed.

## 6. OCC caching

**Server-side (`@Cacheable`)**: OCC controllers cache some responses with Spring Cache:

```java
@Cacheable(value = "productCache",
           key = "T(de.hybris.platform.commercewebservicescommons.cache.CommerceCacheKeyGenerator)"
               + ".generateKey(true,true,#productCode,#fields)")
@GetMapping("/{productCode}")
public ProductWsDTO getProduct(@PathVariable String productCode,
                               @RequestParam(defaultValue = "DEFAULT") String fields) { ... }
```

- `CommerceCacheKeyGenerator.generateKey(addUserToKey, addCurrencyToKey, ...)` adds the **site, language, (optionally) user and currency** to the key, so different contexts don't share entries.
- The cache names (`productCache`, `miscsCache`, …) and their sizes and TTLs are configured in the OCC extension's cache config XML. Override that file in your OCC extension to change the TTLs.
- For your custom endpoints, use the same pattern. Include `fields` in the key.

**HTTP headers (`@CacheControl`)**:

```java
@CacheControl(directive = CacheControlDirective.PUBLIC, maxAge = 300)
@GetMapping("/cardtypes")
public CardTypeListWsDTO getCardTypes(...) { ... }
```

- `PUBLIC` = a CDN and the browser can cache it (only for data that is the **same for all users**).
- `PRIVATE` = only the user's browser.
- `NO_CACHE` for carts, users and orders.

## 7. HTTP / CDN / Spartacus

- **CDN (Akamai/Cloudflare, CCv2 options):** cache static assets (`/_ui/`, media) for a long time, using versioned URLs. Cache public OCC GETs (product, CMS pages, catalog) briefly. **Never** cache anything with an `Authorization` header or a cart or user in the URL.
- **Media:** set `Cache-Control` for media responses. Media URLs change when the file changes, so a long TTL is safe.
- **Spartacus SSR:** the SSR server can cache rendered pages for anonymous users. Configure the timeout and avoid caching personalised pages.

## 8. Monitoring and tuning

**HAC → Monitoring → Cache** shows, per region: size, max entries, **hits, misses, evictions**, eviction policy, and **Clear cache** (this node only).

How to read it:

| Signal | Meaning | Action |
|---|---|---|
| High misses + many evictions + region full | Too small | Increase the size (check heap) |
| Low hits, region almost empty | Data not reused or keys not equal | Check the key `equals`/`hashCode`, and whether caching makes sense |
| Query region constantly invalidated | Type changes all the time | `setDisableCaching(true)` for those queries |
| Heap high / long GC after an increase | Too big | Reduce the size, or cache smaller DTOs |

Also use JMX (region stats MBeans), Dynatrace in CCv2, and load tests before and after tuning.

## 9. What not to cache (or only with care)

| Data | Why |
|---|---|
| Cart, checkout, orders | Per user and changes constantly |
| Prices with customer-specific/B2B rules | Key must include user/unit; otherwise one customer sees another's price |
| Anything security- or permission-dependent | Cached result skips the access check for the next user |
| Stock for checkout validation | Must be fresh; cache only for display, with a short TTL |
| Huge objects or big lists | Memory; cache IDs or small DTOs |
| Models | Session-bound, stale, not thread-safe |

## 10. Troubleshooting

| Problem | Check |
|---|---|
| Stale data on one node | Cluster broadcast (HAC cluster ping), wrong `cluster.id`; for a custom cache, a missing cluster event |
| Stale data on all nodes | Change made by direct SQL; custom cache without invalidation or TTL; CDN/HTTP cache TTL; Staged vs Online/Solr (not a cache at all) |
| Cache never hits | Key `equals`/`hashCode`; key includes a timestamp/session id; self-invocation of `@Cacheable` |
| Wrong data for another site/user | Key missing site/language/currency/user |
| OutOfMemory | Region too big, or big values; no max size on a custom map |
| "Clear cache in HAC didn't help" | Clears only one node and only region caches, not Spring caches, CDN or the browser |

## 11. Choosing: which cache for what?

| Need | Choose |
|---|---|
| Item/query caching | Nothing to do: platform region cache. Only tune sizes |
| Your computed data, want HAC stats and the Hybris API | **Custom region cache** + cluster event |
| Remote call result with a TTL, simple | **Spring `@Cacheable`** + JCache/ehcache config |
| OCC GET response | OCC `@Cacheable` with `CommerceCacheKeyGenerator` + `@CacheControl` |
| Public pages/assets at scale | CDN / SSR cache |
| A plain `ConcurrentHashMap` | Only for tiny, fixed data. Otherwise there's no size limit, no TTL and no stats |

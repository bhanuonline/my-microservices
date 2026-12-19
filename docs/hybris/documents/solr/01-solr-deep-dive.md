# Solr Search — Deep Dive

> Item, bean and property names below are from SAP Commerce 6.x–2211 (`solrfacetsearch`, accelerator). Some differ by version. Compare with your `solrfacetsearch` items.xml, the electronics/apparel `solr.impex` and `commerceservices-spring-solrfacetsearch.xml`.

## 1. Solr basics in 2 minutes

| Term | Meaning |
|---|---|
| **Document** | One indexed thing (here: one product, per catalog version) |
| **Field** | A value in the document (`code_string`, `name_text_en`, `priceValue_usd_double`) |
| **Inverted index** | word → list of documents, which is why text search is fast |
| **Analyzer** | Tokenizer + filters (lowercase, stemming, synonyms, stopwords) applied to text fields at index and query time |
| **Core / collection** | One index. Standalone Solr = cores. SolrCloud = collections (sharded/replicated, with ZooKeeper) |
| **q / fq** | `q` = scored query (relevance). `fq` = filter query (yes/no, cached, no scoring) |
| **Facet** | Counts per field value (Brand: Nike (12), Adidas (8)) |
| **Boost** | Raise the score of matching docs |
| **Schema / configset** | Field types, analyzers, dynamic fields (`*_text_en`, `*_string`, `*_double`) |

Commerce uses **dynamic fields**. The field name is built as `<propertyName>_<qualifier>_<type>`, for example `name_text_en`, `priceValue_eur_double`, `brand_string_mv`. You don't edit the schema for each new property.

## 2. Extensions

| Extension | Role |
|---|---|
| `solrfacetsearch` | Core framework: config types, indexer, search API (`FacetSearchService`), value providers/resolvers |
| `solrserver` | Starts and stops a local Solr server with the platform, and ships configsets |
| `commerceservices` (search part) | Commerce product search: `SolrProductSearchService`, search pipeline, `SearchQueryPageableData`, converters |
| `commercefacades` (search part) | `ProductSearchFacade`, `SearchResultValueData` → `ProductData` |
| `adaptivesearch`, `adaptivesearchsolr`, `adaptivesearchbackoffice`, `commerceservices` adaptive search integration | Merchandising: search profiles, boosts, promoted/excluded items |
| `solrfacetsearchbackoffice` | Backoffice editors for Solr config |
| Accelerator `*initialdata` | Sample `solr.impex` (electronics/apparel/powertools): the best reference for config |

## 3. Solr server setup

**Local (`solrserver` extension):**

```properties
solrserver.instances.default.autostart=true
solrserver.instances.default.mode=standalone        # standalone | cloud
solrserver.instances.default.hostname=localhost
solrserver.instances.default.port=8983
solrserver.instances.default.memory=512m
```

- Admin UI: `https://localhost:8983/solr` (newer versions use SSL and basic auth; the credentials are in the solrserver properties).
- Configsets live in `config/solr/instances/default/configsets/default/conf/` (copied from the platform on first start). Edit `schema.xml`/`managed-schema`, `solrconfig.xml`, synonyms and stopwords files there if you really need to.
- Start or stop Solr manually: `ant startSolrServers` / `ant stopSolrServers`.

**Production / CCv2:** Solr runs as a separate managed service (SolrCloud). Commerce reaches it through `SolrServerConfig` (endpoint URLs, mode). Custom Solr config files are shipped from the repository in the Solr customization folder that CCv2 expects. Follow SAP's CCv2 "Solr customization" docs for your version.

## 4. Config data model

```
SolrFacetSearchConfig  (e.g. electronicsIndex)
 ├── solrServerConfig     → SolrServerConfig (mode: standalone/cloud, endpoints, timeouts)
 ├── solrIndexConfig      → SolrIndexConfig  (batchSize, numberOfThreads, indexMode, commitMode, ...)
 ├── solrSearchConfig     → SolrSearchConfig (pageSize, ...)
 ├── catalogVersions      → which catalog versions to index (Online!)
 ├── languages, currencies → generates one field per language/currency
 └── solrIndexedTypes
       └── SolrIndexedType  (e.g. electronicsProductType, type = Product)
             ├── solrIndexerQueries   → full / update / delete FlexibleSearch queries
             ├── solrIndexedProperties → SolrIndexedProperty (code, name, price, brand, ...)
             ├── searchQueryTemplates → SolrSearchQueryTemplate (DEFAULT, ...) + SolrSearchQueryProperty
             ├── sorts                → SolrSort (relevance, name-asc, price-desc, topRated)
             └── defaultSort / identityProvider / modelLoader ...

BaseStore / BaseSite → SolrFacetSearchConfig   (site.solrFacetSearchConfiguration)
```

The site links to its search config: `INSERT_UPDATE BaseSite; uid[unique=true]; solrFacetSearchConfiguration(name)`.

### SolrIndexedProperty — the options

| Attribute | Meaning |
|---|---|
| `name` | Property name (also the base of the Solr field name) |
| `type` | `string`, `text`, `int`, `long`, `double`, `boolean`, `date`, ... |
| `localized` | One field per language (`name_text_en`, `name_text_de`) |
| `currency` | One field per currency (`priceValue_usd_double`) |
| `multiValue` | List of values (categories, colours) |
| `facet` + `facetType` | Show as a facet. Types: `Refine` (single select), `MultiSelectOr`, `MultiSelectAnd` |
| `priority` | Facet order |
| `rangeSets` | Bucket numeric values (price ranges) |
| `fieldValueProvider` | Bean that produces the value (value provider or resolver) |
| `valueProviderParameter` | Parameter for that bean (for example, an attribute name) |
| `facetDisplayNameProvider` | Turns a value into a label (category code → category name) |
| `topValuesProvider` | Show the top N values first ("show more") |
| `sortableType` | Separate field type used for sorting (for example `string` for a `text` property) |
| `useForSpellchecking`, `useForAutocomplete` | Feed the spellcheck / suggester |
| `includeInResponse` | Return the value in search results (needed to show it on the PLP) |
| FTS options (`ftsQuery`, `ftsFuzzyQuery`, `ftsWildcardQuery`, `ftsPhraseQuery` + boosts) | Free-text search behaviour. In newer versions they're set on the **search query template** properties |

### ImpEx example (accelerator style)

```
$solrIndexedType=electronicsProductType

INSERT_UPDATE SolrIndexedProperty; solrIndexedType(identifier)[unique=true]; name[unique=true]; type(code); localized[default=false]; currency[default=false]; multiValue[default=false]; facet[default=false]; facetType(code); priority; fieldValueProvider               ; valueProviderParameter
                                 ; $solrIndexedType                        ; code             ; string    ;      ;      ;      ;      ;         ;       ; modelAttributesValueResolver      ;
                                 ; $solrIndexedType                        ; name             ; text      ; true ;      ;      ;      ;         ;       ; modelAttributesValueResolver      ;
                                 ; $solrIndexedType                        ; brand            ; string    ;      ;      ; true ; true ; MultiSelectOr ; 3000 ; productBrandValueResolver ;
                                 ; $solrIndexedType                        ; priceValue       ; double    ;      ; true ;      ;      ;         ;       ; productPricesValueResolver        ;
```

(The exact resolver bean names vary. Copy them from your accelerator `solr.impex`.)

## 5. Indexer queries: full, update, delete

```
INSERT_UPDATE SolrIndexerQuery; solrIndexedType(identifier)[unique=true]; identifier[unique=true]; type(code); injectCurrentDate[default=true]; injectCurrentTime[default=true]; injectLastIndexTime[default=true]; query; user(uid)
; $solrIndexedType ; $solrIndexedType-fullQuery   ; full   ; ; ; false ; "SELECT {PK} FROM {Product}" ; anonymous
; $solrIndexedType ; $solrIndexedType-updateQuery ; update ; ; ; ;
  "SELECT DISTINCT {p:PK} FROM {Product AS p} WHERE {p:modifiedtime} >= ?lastIndexTime" ; anonymous
; $solrIndexedType ; $solrIndexedType-deleteQuery ; delete ; ; ; ;
  "SELECT {p:PK} FROM {Product AS p} WHERE {p:approvalStatus} <> ({{SELECT {pk} FROM {ArticleApprovalStatus} WHERE {code}='approved'}}) AND {p:modifiedtime} >= ?lastIndexTime" ; anonymous
```

- Queries run **per indexed catalog version** (the catalog version is set in the session), and as the given `user`, so **search restrictions apply**. Accelerator samples often use `anonymous` or a dedicated user.
- `?lastIndexTime` is injected automatically: the time of the last successful index.
- **The famous trap:** the update query looks at `Product.modifiedtime`. A **price change** (`PriceRow`) or a **stock change** (`StockLevel`) doesn't change the product's modifiedtime, so the update index **skips it**. Fix: extend the update query.

```sql
SELECT DISTINCT {p:PK}
FROM {Product AS p
      LEFT JOIN PriceRow AS pr ON {pr:product} = {p:PK}
      LEFT JOIN StockLevel AS sl ON {sl:productCode} = {p:code}}
WHERE {p:modifiedtime}  >= ?lastIndexTime
   OR {pr:modifiedtime} >= ?lastIndexTime
   OR {sl:modifiedtime} >= ?lastIndexTime
```

The same applies to variants: a changed variant may require re-indexing its base product, and the other way round.

## 6. Indexing flow

```
CronJob (SolrIndexerCronJob, indexerOperation = FULL | UPDATE | DELETE | PARTIAL_UPDATE)
  → IndexerService.performFullIndex(config) / updateTypeIndex(...) / deleteTypeIndex(...)
    → IndexerStrategy
        1. run the indexer query → list of PKs
        2. split the PKs into batches (batchSize), run them on worker threads (numberOfThreads)
    → IndexerBatchStrategy (per batch)
        3. load models
        4. for each item and each indexed property → value resolver adds field values
        5. build SolrInputDocuments → send to Solr
    → commit (commitMode), and for a two-phase full index: swap the index
```

### Full index: two-phase (flip/flop)

- `indexMode = TWO_PHASE`: the full index is built into a **new** core/collection (for example `master_electronicsIndex_Product_flip`) while the old one (`..._flop`) keeps serving searches. At the end, an alias/pointer swaps them. **No empty search results during a full index.**
- `indexMode = DIRECT`: writes into the live index. That's faster, but search can show partial results during the run.

### Index operations

| Operation | What it does | When |
|---|---|---|
| **FULL** | Re-index everything | Nightly, after config changes or big imports |
| **UPDATE** | Re-index items returned by the update query | Every few minutes (CronJob) |
| **DELETE** | Remove items returned by the delete query | With the update job |
| **PARTIAL_UPDATE** | Update only some fields of given items (atomic update) | Fast changes such as stock or price, from code |

**From code** (for example after an ERP stock import):

```java
FacetSearchConfig config = facetSearchConfigService.getConfiguration("electronicsIndex");
IndexedType type = config.getIndexConfig().getIndexedTypes().values().iterator().next();
indexerService.updateTypeIndex(config, type, productPks);                    // full docs for these PKs
// or partial: indexerService.updatePartialTypeIndex(config, type, indexedProperties, productPks);
```

### OOTB CronJobs (accelerator)

- `full-electronicsIndex-cronJob`: full index, nightly.
- `update-electronicsIndex-cronJob`: update + delete, every few minutes.
- Trigger them in Backoffice (System → Search and Navigation → Facet Search Configuration → "Index"), or from the HAC → Facet search indexing page (in some versions).

## 7. Value providers vs value resolvers

| | `FieldValueProvider` (old) | `ValueResolver` (new, recommended) |
|---|---|---|
| Called | Once per item **per property** | Per batch, with **batch context** |
| Signature | `Collection<FieldValue> getFieldValues(IndexConfig, IndexedProperty, Object model)` | `resolve(InputDocument, IndexerBatchContext, Collection<IndexedProperty>, Object model)` |
| Languages/currencies | You loop yourself | Framework calls with **qualifiers** (language/currency) for you |
| Performance | Repeats lookups | Can load data once per item or batch (`loadData`) |

### Write a custom ValueResolver

```java
public class LoyaltyPointsValueResolver extends AbstractValueResolver<ProductModel, Object, Object> {

    private LoyaltyService loyaltyService;

    @Override
    protected void addFieldValues(InputDocument document, IndexerBatchContext batchContext,
                                  IndexedProperty indexedProperty, ProductModel product,
                                  ValueResolverContext<Object, Object> resolverContext)
            throws FieldValueProviderException {

        Integer points = loyaltyService.getPointsForProduct(product);
        if (points != null) {
            document.addField(indexedProperty, points, resolverContext.getFieldQualifier());
        }
    }

    public void setLoyaltyService(LoyaltyService s) { this.loyaltyService = s; }
}
```

```xml
<bean id="loyaltyPointsValueResolver" class="com.my.core.search.solrfacetsearch.provider.impl.LoyaltyPointsValueResolver"
      parent="abstractValueResolver">
    <property name="loyaltyService" ref="loyaltyService"/>
</bean>
```

- For **expensive data shared by several properties of the same item**, override `loadData(...)` to fetch once (data), and use it in `addFieldValues` through `resolverContext.getData()`.
- Simple attributes need no Java: use the generic `modelAttributesValueResolver` with `valueProviderParameter=attributeName` (or the name defaults to the property name).
- Don't call remote systems in a resolver. A full index of 500k products × 1 remote call = disaster. Pre-load the data into the DB first.

## 8. Search flow (storefront / OCC)

```
SearchPageController / OCC ProductsController.searchProducts
  → ProductSearchFacade.textSearch(SearchStateData, PageableData)      (or categorySearch)
    → ProductSearchService.searchAgain(...) = SolrProductSearchService
       → converters build SolrSearchRequest from SearchQueryPageableData:
            facet search config (from the current site), indexed type, query template,
            free text, filters from the query string, sort, pagination, user/currency/language
       → (adaptive search adds boosts, promoted/excluded items, facet config)
       → FacetSearchService.search(SearchQuery)   → Solr (edismax query + fq + facets)
       → SolrSearchResponse → ProductSearchPageData<SolrSearchQueryData, SearchResultValueData>
    → converted by commerceSearchResultProductConverter  (SearchResultValueData → ProductData)
  → ProductSearchPageData<SearchStateData, ProductData>  (results, facets, sorts, pagination, breadcrumbs)
```

**Accelerator query string format:** `:sort:facet1:value1:facet2:value2`

```
q=shirt:relevance:brand:nike:price:$50-$199.99
   │      │        └ facet filters (become fq)
   │      └ sort code
   └ free text
```

**PLP data comes from Solr, not the DB.** `SearchResultValueData.values` is a map of the indexed fields (only those with `includeInResponse`). That's why PLPs are fast, and why a new PLP field must be indexed.

### Show a new field on the PLP

```java
public class LoyaltySearchResultPopulator implements Populator<SearchResultValueData, ProductData> {
    @Override
    public void populate(SearchResultValueData source, ProductData target) {
        if (source.getValues() != null) {
            Object v = source.getValues().get("loyaltyPoints");
            if (v instanceof Integer) target.setLoyaltyPoints((Integer) v);
        }
    }
}
```

```xml
<bean parent="modifyPopulatorList">
    <property name="list" ref="commerceSearchResultProductConverter"/>
    <property name="add"  ref="loyaltySearchResultPopulator"/>
</bean>
```

## 9. Query templates and relevance

- A `SolrSearchQueryTemplate` (usually `DEFAULT`) defines **which properties are searched for free text** and **how** (`SolrSearchQueryProperty`):
  - `ftsQuery` + `ftsQueryBoost`: exact term match (for example `code` boost 90, `name` boost 100).
  - `ftsFuzzyQuery` + fuzziness: typo tolerance.
  - `ftsWildcardQuery`: `shi*` prefix matching.
  - `ftsPhraseQuery` + slop: phrase matching ("red running shoes").
- The free-text query builder (`freeTextQueryBuilder`: default or **DisMax/edismax**) turns that into a Solr query.
- A different template can be used for a different context (for example a B2B quick-order search).
- **Analyzer matters:** a `text` field type with language stemming finds "shoes" for "shoe". A `string` field only matches exactly.

## 10. Facets, ranges, sorts

**Facet:** the indexed property has `facet=true` + `facetType`. It needs values in the index, and it's shown in the order of `priority`.

```
INSERT_UPDATE SolrValueRangeSet; name[unique=true]; qualifier; type; solrValueRanges(&rangeValueRefID)
; electronicsPriceRangeUSD ; USD ; double ; r1,r2,r3
INSERT_UPDATE SolrValueRange; &rangeValueRefID; solrValueRangeSet(name)[unique=true]; name[unique=true]; from; to
; r1 ; electronicsPriceRangeUSD ; $0-$49.99    ; 0   ; 49.99
; r2 ; electronicsPriceRangeUSD ; $50-$199.99  ; 50  ; 199.99
; r3 ; electronicsPriceRangeUSD ; $200+        ; 200 ; 100000
```

Link it with `SolrIndexedProperty.rangeSets` on the `price` property.

- **Display names:** a `facetDisplayNameProvider` turns codes into labels (category code → localized name, colour code → "Red").
- **Category navigation:** category pages = search with a category filter (`categorySearch`). The `allCategories`/`category` facets come from category resolvers that include **super categories**.
- **Sorts:** `SolrSort` (code, name) with `SolrSortField`s (field + ascending). For example `price-asc` → `priceValue` asc, `topRated` → `reviewAvgRating` desc. Link them to the indexed type's `sorts`.

## 11. Adaptive Search (merchandising)

Business users tune search in Backoffice (**Adaptive Search** perspective) without code:

- **Search profiles:** simple, category-aware, or a combination, per index type and per catalog version (Staged → sync → Online).
- **Configurations** per site/language/category:
  - **Boost rules:** `brand = Nike` boost ×2, `inStockFlag = true` boost.
  - **Promoted items:** pin products to the top.
  - **Excluded items:** hide products from results.
  - **Facets:** which facets to show, their order, and top values.
  - **Sorts:** which sort options exist.
- **Preview** shows the effect in Backoffice before publishing.
- Older projects used "hero products" and global boost rules in the solrfacetsearch Backoffice. Adaptive Search replaces them.

## 12. Synonyms, stopwords, keyword redirects, spellcheck, autocomplete

| Feature | Config |
|---|---|
| **Synonyms** | `SolrSynonymConfig` per facet search config and language (Backoffice/ImpEx), for example `tv, television`. Pushed to Solr managed resources, so the index or Solr needs a reload |
| **Stopwords** | `SolrStopWord` per language (the, and, ...) |
| **Keyword redirects** | `SolrFacetSearchKeywordRedirect`: search "returns" → redirect to the returns page URL |
| **Spellcheck ("did you mean")** | `useForSpellchecking=true` on properties (name, brand) + spellcheck enabled in the search config |
| **Autocomplete / suggestions** | `useForAutocomplete=true` on properties + the suggester; storefront `/search/autocomplete`, OCC `/products/suggestions` |

## 13. OCC and Spartacus

```
GET /occ/v2/{baseSiteId}/products/search?query=shirt:relevance:brand:nike&currentPage=0&pageSize=20&fields=FULL
GET /occ/v2/{baseSiteId}/products/suggestions?term=shi&max=10
```

- The same `ProductSearchFacade` → `ProductSearchPageData` → mapped to `ProductSearchPageWsDTO` by the DataMapper.
- A new PLP field in OCC: index it with `includeInResponse`, add a `SearchResultValueData` → `ProductData` populator, add it to `ProductWsDTO` and to the `fieldSetLevelMapping` for search results.
- Spartacus PLP, facets and search box all use these two endpoints.

## 14. Hands-on: "loyalty points" on the PLP + as a facet, end to end

1. **Data:** `Product.loyaltyPoints` (items.xml) or a service that computes it.
2. **Resolver:** `LoyaltyPointsValueResolver` (section 7) + Spring bean.
3. **ImpEx:** `SolrIndexedProperty` `loyaltyPoints`, type `int`, `facet=true`, `facetType=MultiSelectOr`, a range set ("0–99", "100–499", "500+"), `fieldValueProvider=loyaltyPointsValueResolver`, `includeInResponse=true`.
4. **Sort (optional):** `SolrSort` `loyalty-desc` with `SolrSortField` `loyaltyPoints` desc.
5. **PLP:** `ProductData.loyaltyPoints` in beans.xml + `LoyaltySearchResultPopulator` on `commerceSearchResultProductConverter`.
6. **OCC:** `ProductWsDTO.loyaltyPoints` + field level mapping.
7. **Update index:** if the points change without changing the product, extend the update query (section 5).
8. **Run a full index**, then check:
   - Solr admin: query `loyaltyPoints_int:[100 TO *]` and confirm the docs have the field.
   - Storefront: the facet appears, and the PLP shows the value.
   - OCC: `/products/search?fields=FULL` contains it.

## 15. Performance

**Indexing (`SolrIndexConfig`):**

| Setting | Effect |
|---|---|
| `batchSize` | Items per batch (for example 100–500). Bigger = fewer round trips, more memory |
| `numberOfThreads` | Parallel batches. Scale with CPU and DB capacity |
| `maxBatchRetries`, `maxRetries` | Resilience |
| `indexMode` | `TWO_PHASE` for safe full indexes |
| `commitMode` | `AFTER_INDEX` (one commit at the end) is fastest for a full index. `AFTER_BATCH` = visible sooner, more load |
| Distributed indexing (newer versions) | Spread batches across nodes in a node group |

**Resolvers:** no remote calls, no N+1 (use `loadData` and batch context), cache lookups per batch, and only index what you need.

**Searching:** use `fq` for filters (cached), keep facets limited, use `includeInResponse` only for fields the PLP needs, keep page size reasonable, and run indexing on the `backgroundProcessing` node.

**Run frequency:** update index every 1–5 minutes, full index nightly. Avoid full indexes in business hours unless two-phase.

## 16. Troubleshooting checklist

| Symptom | Check |
|---|---|
| Product not in search at all | Is it in the **Online** catalog version (synced)? Approved? Does the full query return it (run it in the HAC as the query user)? Was the index run (CronJob result)? Is it in the right `catalogVersions` of the config? Is it filtered by a delete query or by no price/stock? |
| Change not visible on the PLP | Staged vs Online (sync first). The update index hasn't run yet. **The update query doesn't catch the change** (price/stock/variant/category). Adaptive Search or a CDN cache |
| New field empty | Resolver not set or throws (check the logs). Property not `includeInResponse`. PLP populator missing. Wrong field name in `getValues().get(...)` |
| Facet missing | `facet=true`? Values in the index? Hidden by Adaptive Search facet config? Fewer than the minimum count? |
| Search finds "shoe" but not "shoes" | `string` vs `text` type, analyzer/stemming, FTS options in the query template |
| Wrong language results | Language not in the config `languages`, or the localized property is not `localized=true` |
| Index job very slow | Resolver doing DB/remote calls per item, small batch size, single thread, commit after each batch |
| Empty results during the full index | `indexMode=DIRECT`; switch to `TWO_PHASE` |
| Works locally, not in CCv2 | Solr customization not deployed; the endpoint or `SolrServerConfig` differs; the index never run after deploy |

**Handy tools:**
- Solr admin → core → Query: `q=*:*`, `fq=code_string:12345`. See the exact document and its fields.
- Enable debug logging for `de.hybris.platform.solrfacetsearch` to see the generated Solr queries.
- Backoffice → Facet Search Config → "Index" with a selected operation; CronJob logs.

## 17. Best practices

| Do | Don't |
|---|---|
| Use value resolvers, with `loadData` for shared data | Remote calls inside resolvers |
| Extend the update query for related types (price, stock, variants) | Rely only on `Product.modifiedtime` |
| Two-phase full index | Direct full index on a live site |
| Index only the Online catalog version | Index Staged for the storefront |
| `includeInResponse` only for PLP fields | Return the whole document |
| Merchandising in Adaptive Search | Hard-code boosts in Java |
| Keep schema changes in versioned Solr customization | Change the live Solr config by hand |
| Run indexing on background nodes | Index on storefront nodes |

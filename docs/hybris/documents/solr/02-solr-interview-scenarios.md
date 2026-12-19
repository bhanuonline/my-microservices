# Solr Search — Interview Scenarios

## 30-second answer

> "SAP Commerce uses Solr for search, listing pages, facets, sorting and autocomplete. Product data is indexed from the Online catalog version using the `solrfacetsearch` config: a `SolrFacetSearchConfig` with server and index config, an indexed type for Product, indexer queries for full, update and delete, and indexed properties whose values come from value resolvers. Indexing runs as CronJobs, with a two-phase full index at night and an update index every few minutes. At search time the `ProductSearchFacade` calls `SolrProductSearchService`, which builds a Solr query from the query template, facets, sort and Adaptive Search boosts. The results come back as `SearchResultValueData` and are converted to `ProductData`, so listing data comes from Solr, not the DB. To add a field I add an indexed property with a value resolver, a search result populator, and the WsDTO field for OCC."

## 2-minute project story

> "Our business wanted an 'eco-friendly' facet and an 'eco score' on the listing page, and prices from ERP were updated every 10 minutes but didn't show on the PLP until the next night. For the eco score I wrote an `EcoScoreValueResolver` extending `AbstractValueResolver`. The score came from a product sustainability table, so I loaded it once per item in `loadData`. I added a `SolrIndexedProperty` `ecoScore` (int, facet, MultiSelectOr, with a range set and `includeInResponse`), and a populator on `commerceSearchResultProductConverter` to put it on `ProductData`, then exposed it in `ProductWsDTO` for Spartacus. For the price problem, I found that the update index query only checked `Product.modifiedtime`, but the ERP import only changed `PriceRow`s. I extended the update query with a join on `PriceRow.modifiedtime` and `StockLevel.modifiedtime`, and the update CronJob every 5 minutes picked up the changes. During the first full index on production, search was empty for a few minutes, because the index mode was DIRECT. We switched to TWO_PHASE, so the old index keeps serving until the new one is ready. Finally, merchandisers used Adaptive Search to boost eco products in some categories without any code."

---

## Scenario questions

**Q1. Explain search end to end.**
Indexing: a CronJob runs the indexer query → batches → value resolvers build documents → Solr. Searching: controller → `ProductSearchFacade.textSearch` → `SolrProductSearchService` → `SearchQuery` (template, free text, facet filters, sort, Adaptive Search boosts) → Solr → `SolrSearchResponse` → `SearchResultValueData` → `ProductData` via `commerceSearchResultProductConverter` → `ProductSearchPageData` with results, facets and pagination.

**Q2. Full vs update vs partial index?**
Full re-indexes everything (nightly, two-phase). Update re-indexes items from the update query, using `?lastIndexTime` (every few minutes). Delete removes items from the delete query. A partial update changes only some fields of given items, which is good for price or stock from code.

**Q3. Price changed in ERP, but the PLP shows the old price. Why?**
The PLP reads the price from Solr. The update query checks only `Product.modifiedtime`, and the price change touched `PriceRow`, not the product. Extend the update query to join `PriceRow` (and `StockLevel`), or trigger a (partial) update for those PKs after the import.

**Q4. How do you add a new searchable field or facet?**
1. Write a value resolver, or use `modelAttributesValueResolver` for a simple attribute.
2. Add a `SolrIndexedProperty` with the type, `localized`/`currency`, `facet` + `facetType`, range sets and `includeInResponse`.
3. Add it to the query template if it's free-text searchable.
4. Add a PLP populator on `commerceSearchResultProductConverter`, plus the WsDTO and field level for OCC.
5. Run a full index.

**Q5. Value provider vs value resolver?**
A `FieldValueProvider` is the old API, called per item per property, and you handle languages and currencies yourself. A `ValueResolver` is the newer one: batch context, qualifiers handled by the framework, and `loadData` to fetch shared data once, so it's faster. Use resolvers.

**Q6. A product is not found in search. What do you check?**
- Is it synced to Online and approved?
- Is that catalog version in the facet search config?
- Does the full query return it, run as the query user (because of restrictions)?
- Did the index job run successfully?
- Is it removed by the delete query, or excluded by Adaptive Search?
- Check the document in the Solr admin UI.

**Q7. Search is empty during the nightly full index. Why?**
`indexMode=DIRECT` writes into the live index. Use `TWO_PHASE`, which builds a new core/collection (flip/flop) and swaps it when it's done.

**Q8. How do you boost certain products?**
Use Adaptive Search: search profiles with boost rules (for example brand or in stock), promoted or excluded items, per site, category and language, with preview. For general relevance, use query template FTS boosts (name > description).

**Q9. Searching "shoes" doesn't find "shoe". Why?**
The property is `string` (exact match) instead of `text` with a stemming analyzer, or FTS options (fuzzy, wildcard) aren't enabled in the query template. Also check the language analyzer and the synonyms.

**Q10. Why is the PLP fast even with many products?**
It doesn't load models. All the data comes from the Solr documents (`includeInResponse` fields), with filters as cached `fq`. That's also why every PLP field must be indexed.

**Q11. Indexing takes 4 hours. How do you speed it up?**
- Profile the value resolvers: no remote calls, no N+1, use `loadData` or batch caching.
- Increase `batchSize` and `numberOfThreads` (within DB and CPU limits).
- Commit once at the end (`commitMode`).
- Index only the needed properties and catalog versions.
- Run on background nodes, and use distributed indexing if available.

**Q12. How do synonyms and stopwords work?**
`SolrSynonymConfig` and `SolrStopWord` per language, maintained in Backoffice or ImpEx and pushed to Solr's managed resources. They're applied by the analyzer, so you need a reload or re-index. Keyword redirects send specific searches to a URL.

**Q13. How do you trigger indexing after a stock import?**
After the import, call `indexerService.updateTypeIndex(config, indexedType, pks)` (or the partial update for stock fields). Or rely on an update query that joins `StockLevel` and run the update CronJob right after the import, for example by chaining with a composite CronJob.

**Q14. What does OCC use for search?**
`/products/search` with `query=text:sort:facet:value`, `currentPage`, `pageSize` and `fields`, plus `/products/suggestions` for autocomplete. Both go through the same `ProductSearchFacade`, and Spartacus uses them for the PLP and the search box.

---

## Rapid-fire follow-ups

| Question | Short answer |
|---|---|
| Main extension? | `solrfacetsearch` |
| Top config item? | `SolrFacetSearchConfig` |
| What's indexed per type? | `SolrIndexedType` → `SolrIndexedProperty` |
| Which items are indexed? | `SolrIndexerQuery` (full / update / delete) |
| Update query param? | `?lastIndexTime` |
| Index which catalog version? | Online |
| Field name pattern? | `name_text_en`, `priceValue_usd_double` (dynamic fields) |
| Custom value? | `ValueResolver` (`AbstractValueResolver`, `parent="abstractValueResolver"`) |
| Simple attribute? | `modelAttributesValueResolver` |
| Facet types? | Refine, MultiSelectOr, MultiSelectAnd |
| Price buckets? | `SolrValueRangeSet` / `SolrValueRange` |
| Labels for facet values? | `facetDisplayNameProvider` |
| Sort option? | `SolrSort` + `SolrSortField` |
| Free-text config? | `SolrSearchQueryTemplate` + FTS options (query, fuzzy, wildcard, phrase, boosts) |
| Safe full index? | `indexMode=TWO_PHASE` |
| Index jobs? | `full-<index>-cronJob`, `update-<index>-cronJob` |
| Index from code? | `indexerService.updateTypeIndex(...)` / partial update |
| PLP data source? | Solr (`SearchResultValueData`), not the DB |
| PLP converter? | `commerceSearchResultProductConverter` |
| Show the field in results? | `includeInResponse=true` |
| Merchandising? | Adaptive Search (boosts, promoted, excluded, facets, sorts) |
| Synonyms? | `SolrSynonymConfig` |
| Redirect a keyword? | `SolrFacetSearchKeywordRedirect` |
| Autocomplete? | `useForAutocomplete` + `/products/suggestions` |
| Accelerator query format? | `text:sort:facet:value:facet:value` |
| Local Solr port? | 8983 (`solrserver` extension) |
| q vs fq? | q = scored relevance, fq = cached filter |

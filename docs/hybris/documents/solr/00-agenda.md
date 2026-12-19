# Solr Search in SAP Commerce (Hybris)

## Why this topic matters

Every product listing page (PLP), search page, facet, sort, autocomplete and "did you mean" in Commerce comes from **Solr**, not the database. Product data on a PLP is read **from the Solr index**. So when the business says *"I changed the product but the listing still shows the old value"*, it's almost always an indexing question.

Interview favourites:
- *"How does search work end to end?"*
- *"How do you add a new field or facet?"*
- *"Full vs update index?"*
- *"Why didn't my price change show up?"*
- *"How do you boost products?"*

```
 INDEXING (CronJob: full / update)                          SEARCHING (every PLP / search request)
 ─────────────────────────────────                          ──────────────────────────────────────
 SolrFacetSearchConfig                                       Storefront / OCC /products/search
   └ SolrIndexedType (Product)                                 │ q=shirt:relevance:brand:nike
       ├ indexer queries (full / update / delete)              ▼
       └ SolrIndexedProperty (name, price, brand ...)       ProductSearchFacade
              │ ValueResolver / FieldValueProvider             ▼
              ▼                                             SolrProductSearchService
 DB ─▶ ProductModel ─▶ SolrInputDocument ─▶ ┌──────────┐      │ SearchQuery (template, facets, sorts,
                                            │  SOLR    │◀─────┘   boosts from Adaptive Search)
                                            │  index   │─────▶ SolrSearchResponse
                                            └──────────┘        │ SearchResultValueData → ProductData
                                                                ▼   (commerceSearchResultProductConverter)
                                                           ProductSearchPageData (results, facets, pagination)
```

---

## Files in this topic

| # | File | Focus |
|---|------|-------|
| 01 | [01-solr-deep-dive.md](01-solr-deep-dive.md) | Solr basics, extensions, server setup, config data model, indexing flow, full/update/delete, value resolvers, search flow, query templates, facets, sorts, adaptive search, synonyms and stopwords, autocomplete and spellcheck, OCC, custom field end to end, performance, CCv2, troubleshooting |
| 02 | [02-solr-interview-scenarios.md](02-solr-interview-scenarios.md) | 30-sec answer, 2-min story, scenario Q&A, rapid-fire table |

---

## Stepwise agenda (study in this order)

| Step | Topic | Outcome |
|------|-------|---------|
| 1 | Solr basics: document, field, inverted index, analyzer, facet, filter query, core/collection | Speak Solr's language |
| 2 | Extensions: `solrfacetsearch`, `solrserver`, `commerceservices` search, `adaptivesearch*` | Know where the code lives |
| 3 | Solr server: standalone vs cloud, `solrserver.*` properties, configsets, admin UI | Start and check Solr locally |
| 4 | Config data model: `SolrFacetSearchConfig` → server/index/search config → `SolrIndexedType` → `SolrIndexedProperty` | Read the electronics solr.impex |
| 5 | Indexed property options: type, localized, currency, multiValue, facet, sortable, autocomplete, spellcheck | Define a property correctly |
| 6 | Indexer queries: full, update (`?lastIndexTime`), delete | Control what gets indexed |
| 7 | Indexing flow: IndexerService → strategy → batches → value resolvers → Solr | Explain indexing end to end |
| 8 | Value providers vs value resolvers; write a custom `ValueResolver` | Index a computed field |
| 9 | Index modes and CronJobs: full / update / partial update / delete, two-phase (flip/flop) | Pick the right index operation |
| 10 | Search flow: facade → service → `SearchQuery` → Solr → converters → `ProductSearchPageData` | Explain searching end to end |
| 11 | Query templates, free-text query builder, FTS options, field boosts | Tune relevance |
| 12 | Facets: facet types, range sets, display name providers, top values | Add a facet |
| 13 | Sorts: `SolrSort`, sort fields | Add a sort option |
| 14 | Adaptive Search: search profiles, boost rules, promoted/excluded items, per category | Merchandising without code |
| 15 | Synonyms, stopwords, keyword redirects, spellcheck, autocomplete | Language features |
| 16 | PLP data from Solr: `commerceSearchResultProductConverter` + populators | Show a new field on the PLP |
| 17 | OCC search and suggestions; Spartacus | Headless search |
| 18 | Hands-on: "loyalty points" field + facet end to end | Do it from memory |
| 19 | Performance: batch size, threads, commit modes, resolver efficiency, distributed indexing | Make indexing fast |
| 20 | CCv2 Solr and custom Solr config | Deploy Solr changes |
| 21 | Troubleshooting checklist | Fix "product not found" / "field not updated" |
| 22 | Interview scenarios (doc 02) | Practice the answers out loud |

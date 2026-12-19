# B. Storefront: Interview Guide

> Questions covered
> 1. **Explain the storefront architecture and request flow.**
> 2. **How does the storefront retrieve product and category information?**
> 2b. **How does the PDP show price, features/specs, product details, reviews and recently viewed products?**
> 3. Other important storefront questions (site resolution, CMS rendering, URLs/SEO, addons, customisation, performance, Spartacus) are in Part 3.
>
> Related: [OCC REST APIs](../documents/phase4-integration/16-occ-rest-apis.md), [Product Catalog](../documents/phase3-commerce/12-product-catalog.md), [Catalog Sync](01-catalogs-and-synchronization.md)

---

## Part 0: Two Kinds of Storefront (say this first)

| | **Accelerator storefront** (classic) | **Composable Storefront** (Spartacus) |
|---|---|---|
| Tech | Spring MVC + JSP + tag files, server-side rendered inside Hybris | Angular SPA (+ SSR with Node), separate app |
| Extension | `yacceleratorstorefront` template → your `mystorefront` | Angular project + `@spartacus/*` libraries |
| Talks to backend | **In-process** Java calls to facades | **OCC REST APIs** over HTTP |
| Deployment | Hybris `accstorefront` aspect | JS Storefront on CCv2 (or any Node host) |
| Status | Legacy; SAP's direction is Composable Storefront | Recommended for new projects |

**Common ground:** both are **CMS-driven** (pages, templates, slots, components from the content catalog) and both reuse the **same facades**: directly in the Accelerator, through OCC in Spartacus.

> Interview tip: start by asking or stating which one: *"In the Accelerator storefront the flow is…; in Spartacus the same data comes through OCC…"*. That shows you know both.

---

# Question 1: Storefront architecture and request flow

## Short answer (~1 minute)

> "The Accelerator storefront is a Spring MVC web application on top of the Hybris service layer, organised in layers: **Controller → Facade → Service → DAO/Model**, with converters and populators turning models into Data objects.
>
> A request first goes through a **filter chain**. The key filter is the `CMSSiteFilter`, which resolves the site from the URL and sets the current site, store and session catalog versions (the Online product and content catalogs), plus language and currency. Other filters handle the session, cart restoration and URL encoding, and Spring Security handles authentication.
>
> Then the `DispatcherServlet` runs the **before-controller handlers** (security and hard-login checks), and the controller, e.g. `ProductPageController`, calls facades to get Data objects. It resolves the **CMS page** for that product or category, puts everything in the Model, and returns the view name from the page template. **Before-view handlers** add common data, and the JSP renders the template. Each **CMS slot** renders its components, some through their own component controllers. The HTML goes back through the filters to the browser."

## Layered architecture

```
┌──────────────────────────────────────────────────────────────────────┐
│ Browser                                                              │
└──────────────────────────────┬───────────────────────────────────────┘
                               │ HTTP
┌──────────────────────────────▼───────────────────────────────────────┐
│ WEB LAYER  (mystorefront extension: web/src, web/webroot)            │
│  Filters  → Spring Security → DispatcherServlet                      │
│  Interceptors (BeforeController / BeforeView handlers)               │
│  Page controllers (ProductPageController, CategoryPageController…)   │
│  CMS component controllers, JSP views, tag files, addons             │
├──────────────────────────────────────────────────────────────────────┤
│ FACADE LAYER  (myfacades / commercefacades)                          │
│  ProductFacade, ProductSearchFacade, CartFacade, CustomerFacade…     │
│  Converters + Populators: Model → Data (DTO)                         │
├──────────────────────────────────────────────────────────────────────┤
│ SERVICE LAYER  (mycore / commerceservices / platform)                │
│  ProductService, CategoryService, CommerceSearchService (Solr),      │
│  CMSPageService, CommerceCartService, PriceService, StockService…    │
├──────────────────────────────────────────────────────────────────────┤
│ PERSISTENCE                                                          │
│  ModelService, FlexibleSearch, DAOs, type system, region cache       │
│  Database  +  Solr index (search)  +  Media storage                  │
└──────────────────────────────────────────────────────────────────────┘
```

**Why the facade layer?** It is a UI-friendly API that hides models and aggregates several services into one Data object. It is reused by the JSP storefront, OCC and addons.

## Request flow in detail

Example: `GET https://electronics.local:9002/yacceleratorstorefront/electronics/en/Open-Catalogue/Cameras/Digital-Cameras/c/575`

```
 1. Tomcat → storefront web.xml
 │
 2. Platform / tenant filters (tenant activation, Hybris JaloSession bound to the HTTP session)
 │
 3. Storefront filter chain (Spring bean list, e.g. storefrontTenantDefaultFilterChain)
 │   ├─ Log4j/MDC & request logging filters
 │   ├─ StorefrontSessionFilter / session handling
 │   ├─ CMSSiteFilter  ★
 │   │     - cmsSiteService.getSiteForURL(url) → match CMSSite.urlPatterns (regex)
 │   │     - sets current CMSSite / BaseSite / BaseStore
 │   │     - sets SESSION CATALOG VERSIONS = Online product + content catalog
 │   │       (or Staged in preview / SmartEdit mode via a preview ticket)
 │   │     - 404 / redirect if no site matches
 │   ├─ StorefrontFilter → storeSessionFacade.initializeSession (default language, currency),
 │   │     remembers the referer, etc.
 │   ├─ UrlEncoderFilter → reads language/currency from the URL (/en/USD/…) per site config
 │   ├─ CartRestorationFilter → restores the anonymous cart from a cookie
 │   ├─ AnonymousCheckoutFilter / customer location restoration …
 │   └─ springSecurityFilterChain → authentication (login form, remember-me = SOFT login,
 │         secure GUID cookie for HARD login / checkout), CSRF, access rules
 │
 4. DispatcherServlet
 │   ├─ BeforeControllerHandlerInterceptor → list of BeforeControllerHandlers
 │   │     e.g. security user check, RequireHardLogin (for my-account/checkout),
 │   │     set UI experience (desktop/mobile), set language, device detection
 │   │
 │   ├─ HandlerMapping → CategoryPageController  ( @RequestMapping("/**/c/{categoryCode}") )
 │   │     - categoryService.getCategoryForCode(code)        (session catalog version = Online)
 │   │     - cmsPageService.getPageForCategory(category)     → CategoryPage (CMS)
 │   │     - productSearchFacade.categorySearch(code, searchState, pageableData)  → Solr
 │   │     - breadcrumbs, facets, sorts, pagination, meta tags, SEO → Model
 │   │     - return getViewForPage(cmsPage) → e.g. "pages/category/productGridPage"
 │   │
 │   ├─ BeforeViewHandlerInterceptor → list of BeforeViewHandlers
 │   │     e.g. theme resources, SEO robots meta, analytics, CMS live-edit/preview data,
 │   │     debug info
 │   │
 │   └─ ViewResolver → /WEB-INF/views/responsive/pages/category/productGridPage.jsp
 │
 5. JSP rendering
 │   ├─ template tag → header / footer / body
 │   ├─ <cms:pageSlot position="Section1" var="feature"> → slot content from the CMS page
 │   │     each component rendered by:
 │   │       - a JSP for simple components (WEB-INF/views/.../cms/<componenttype>.jsp), or
 │   │       - a CMS component controller (AbstractCMSComponentController subclass)
 │   │         when it needs data (e.g. ProductCarouselComponentController)
 │   └─ product grid tags render ProductData from the Solr result
 │
 6. HTML response → back through the filters → browser
    (static JS/CSS/images served separately: _ui/…, media URLs, often via CDN)
```

### Key concepts in this flow

| Concept | Why it matters |
|---------|----------------|
| **CMSSite** + `urlPatterns` | One storefront web app serves many sites; the URL decides which one |
| **Session catalog versions** | The Online catalog version is put on the session, so FlexibleSearch catalog restrictions return Online data only. That's why Staged products never show up |
| **Before-controller handlers** | Cross-cutting checks without code in each controller |
| **CMS page lookup** | The layout comes from the content catalog; controllers only provide data |
| **Page template → JSP view** | `PageTemplate.frontendTemplateName` (via the template's view mapping) decides which JSP renders the page |
| **Component controllers** | Components that need data run their own small controller during rendering |
| **Soft vs hard login** | Remember-me cookie = soft login (browse, see the name); a password is required again for my-account/checkout (hard login, secure GUID cookie) |

---

# Question 2: How does the storefront retrieve product and category information?

## Short answer (~1 minute)

> "There are two different paths.
>
> **Category and search pages (PLP) come from Solr.** `CategoryPageController` calls `ProductSearchFacade.categorySearch`. That goes through `CommerceSearchService` to the Solr facet search, which queries the index of the **Online** catalog version with the category filter, facets, sort and paging. The results are Solr documents containing indexed properties like code, name, price, image URL and stock status, converted to `ProductData`. It's fast and doesn't hit the database for every product.
>
> **The product detail page (PDP) comes from the database.** `ProductPageController` calls `ProductFacade.getProductForCodeAndOptions(code, options)`, which loads the `ProductModel` from the session's Online catalog version through `ProductService` and FlexibleSearch, with the region cache in front. A converter with **ProductOptions** (BASIC, PRICE, GALLERY, STOCK, PROMOTIONS, CLASSIFICATION, VARIANT…) runs only the populators the page needs. Prices come from the price factory (Europe1 PriceRows), stock from the stock service, and promotions from the promotion engine.
>
> In both cases the CMS page for the product or category gives the layout, and the session catalog versions guarantee that only published Online data is shown."

## Path A: Category page (PLP) → Solr

```
GET /.../c/575?q=:relevance:brand:Canon&sort=price-asc&page=1
        │
CategoryPageController.category(categoryCode, searchQuery, page, showMode, sortCode, model)
        │
        ├─ categoryService.getCategoryForCode("575")             → CategoryModel (Online)
        ├─ redirect if the URL isn't the canonical category URL (SEO)
        ├─ cmsPageService.getPageForCategory(category)            → CategoryPageModel
        ├─ categoryLanding? (category has a landing page / shows sub-categories only)
        │
        └─ performSearchAndGetResultsPage(...)    (AbstractCategoryPageController)
              │
              ▼
        ProductSearchFacade.categorySearch(categoryCode, SearchStateData, PageableData)
              │   (SolrProductSearchFacade)
              ▼
        ProductSearchService / CommerceSearchService.searchCategory(...)
              │   builds SolrSearchQueryData: category filter, free text, facets, sort, page
              ▼
        Solr facet search (solrfacetsearch): SearchQuery → SolrClient → Solr core
              │   index for (site's SolrFacetSearchConfig, Online catalog version, session language)
              ▼
        SolrSearchResult → converters:
              - results      → SearchResultValueData → ProductData   (commerceSearchResultProductConverter)
              - facets       → FacetData (counts, selected values)
              - breadcrumbs  → BreadcrumbData
              - pagination   → PaginationData,  sorts → SortData
              ▼
        ProductCategorySearchPageData<SearchStateData, ProductData, CategoryData>
              ▼
        model.addAttribute("searchPageData", ...) → productGridPage.jsp / productListPage.jsp
```

**What does the PLP show, and where does each value come from?**

| On screen | Source |
|-----------|--------|
| Product name, code, URL | Solr indexed properties |
| Price | Solr indexed price (per currency) → **must be re-indexed** after price changes |
| Image | Solr indexed image URL (e.g. `img-300Wx300H`) |
| Stock status | Solr indexed stock level status (or a live check, depending on config) |
| Facets (brand, price range, color) | Solr facet indexed properties defined in `SolrIndexedProperty` (facet = true) |
| Sorting | `SolrSort` definitions (relevance, name, price, top rated) |
| Category tree / breadcrumbs | Category data + search breadcrumbs |

> **Interview gold:** *"Why does a changed price not appear on the PLP but does on the PDP?"* Because the PLP reads the **Solr index** and the PDP reads the **database**. You need a sync (if the price is catalog-aware) **and** a Solr update index.

### Search page (free text)

`SearchPageController` → `productSearchFacade.textSearch(searchState, pageable)` → the same Solr path with free text, plus spellcheck, keyword redirects (`SolrFacetSearchKeywordRedirect`), and boost / hero rules from Adaptive Search.

## Path B: Product detail page (PDP) → database

```
GET /.../Cameras/Digital-Cameras/EOS-450D/p/1382080
        │
ProductPageController.productDetail(productCode, model, request, response)
        │
        ├─ productService.getProductForCode("1382080")         → ProductModel
        │      (FlexibleSearch, catalog version restriction = session Online version;
        │       not found → UnknownIdentifierException → 404 page)
        ├─ redirect if the requested URL ≠ the canonical product URL (productModelUrlResolver)
        ├─ variant handling: base product → redirect/select a default variant (depends on setup)
        ├─ cmsPageService.getPageForProduct(product)            → ProductPageModel (layout)
        │
        ├─ productFacade.getProductForCodeAndOptions(code, List.of(
        │       BASIC, URL, PRICE, SUMMARY, DESCRIPTION, GALLERY, CATEGORIES, REVIEW,
        │       PROMOTIONS, CLASSIFICATION, VARIANT_FULL, STOCK, VOLUME_PRICES,
        │       PRICE_RANGE, DELIVERY_MODE_AVAILABILITY))
        │      │
        │      ▼
        │   productConverter (basic populators)  +  productConfiguredPopulator (option → populators)
        │      ├─ PRICE        → priceDataFactory + commercePriceService → PriceService → Europe1PriceFactory → PriceRow
        │      ├─ GALLERY      → media containers → image formats → ImageData list
        │      ├─ STOCK        → commerceStockService (warehouses of the BaseStore) → StockData
        │      ├─ PROMOTIONS   → promotion engine (potential promotions for the product)
        │      ├─ CLASSIFICATION → classificationService → feature values → ClassificationData
        │      ├─ VARIANT_FULL → variant matrix / options → VariantOptionData
        │      └─ REVIEW       → customerReviewService → ReviewData
        │      ▼
        │   ProductData
        │
        ├─ breadcrumbs (productBreadcrumbBuilder), meta tags (keywords, description), canonical URL
        └─ return getViewForPage(cmsPage) → "pages/product/productLayout1Page"
                         ▼
                   JSP renders ProductData + CMS slots (e.g. product references carousel,
                   "add to cart" component, tabs component)
```

**Why does the PDP use the DB and not Solr?**
- It needs **complete, real-time** data: exact price for the user group, live stock, variants, classification, promotions. Solr holds only a subset of indexed fields.
- It loads one product, so DB access with the region cache is cheap.

**Why does the PLP use Solr and not the DB?**
- Facets, full-text relevance, sorting and paging over thousands of products would be slow and complex with FlexibleSearch. Solr is built for this.

### Category information itself

| Need | Source |
|------|--------|
| Category name, description, image | `CategoryModel` via `categoryService` → `categoryConverter` → `CategoryData` |
| Sub-categories / navigation menu | CMS **NavigationNode** components (content catalog), or the category tree from `categoryService.getAllSubcategoriesForCategory` |
| Category page layout | `CategoryPageModel` from `cmsPageService.getPageForCategory` (falls back to the default category page) |
| Products in the category | Solr (above). The category facet uses the indexed `allCategories` / category path |

---

## Path C: The same flow in Spartacus (Composable Storefront)

```
Browser (Angular, SSR on the first load)
  │
  ├─ Route /product/1382080/eos-450d  → Spartacus CMS routing
  │     GET /occ/v2/electronics/cms/pages?pageType=ProductPage&code=1382080   → page structure (slots, components)
  │     GET /occ/v2/electronics/products/1382080?fields=...                   → product (DB path, like the PDP)
  │         Spartacus loads product "scopes" (list, details, variants, attributes…) with different fields
  │     GET /occ/v2/electronics/products/1382080/reviews ...
  │
  └─ Route /c/575
        GET /occ/v2/electronics/cms/pages?pageType=CategoryPage&code=575
        GET /occ/v2/electronics/products/search?query=:relevance:allCategories:575&fields=...   → Solr path
```

- Each CMS component type (e.g. `ProductCarouselComponent`) is mapped to an Angular component through the `cmsComponents` config
- Data flows through OCC **adapters → normalizers → NgRx store / facades → components**
- **SSR** renders the first page on the server for SEO and speed. A CDN caches anonymous pages and OCC GET responses

> The backend logic is identical (facades, Solr, DB). Only the transport (OCC/JSON) and the rendering (Angular) are different.

---

# Question 2b: How does the PDP show price, features, details, reviews and recently viewed?

## Short answer (~1 minute)

> "The PDP is a CMS `ProductPage`. Its layout is a template with slots and components, and the data comes from **one** `ProductData` built by `ProductFacade.getProductForCodeAndOptions` with a list of **ProductOptions**. Each option switches on a group of populators:
> - **Price:** the `PRICE` option → `commercePriceService` → `PriceService` → `Europe1PriceFactory`, which picks the best matching **PriceRow** for the product, the user's price group, the session currency, unit, quantity and date. `PriceDataFactory` formats it. Volume prices and price ranges for variants have their own options.
> - **Features/specifications:** the `CLASSIFICATION` option → `classificationService.getFeatures(product)` reads the **classification system**: classification classes, attribute assignments and the product's `ProductFeature` values with units. They are grouped into `ClassificationData` and `FeatureData` and shown in the Specs tab.
> - **Product details:** `BASIC`, `SUMMARY`, `DESCRIPTION`, `GALLERY`, `STOCK`, `VARIANT_*`, `CATEGORIES` give the name, description, images in different media formats, stock status, variant selectors and breadcrumbs.
> - **Reviews:** the `REVIEW` option for the average rating and count, and a reviews tab component that loads approved `CustomerReview`s, often through Ajax.
> - **Recently viewed:** not a core product option. It is usually a small custom feature: the PDP controller records the product code in the session, a cookie or the customer, and a CMS component on the page renders those products, ideally through a lightweight search. In Spartacus it's typically kept in browser storage.
>
> The CMS components (tabs, carousels, add-to-cart) decide **where** each piece appears. The facade decides **what** data is loaded."

## The PDP mapped to data sources

```
┌──────────────────────────────────────────────────────────────────────────────────┐
│ Breadcrumb: Home > Cameras > Digital Cameras > EOS 450D      ← CATEGORIES + productBreadcrumbBuilder │
├───────────────────────────────┬──────────────────────────────────────────────────┤
│  [Image gallery]              │  Canon EOS 450D                 ← BASIC (name)   │
│  zoom / product / thumbnail   │  ★★★★☆ 4.2 (18 reviews)         ← REVIEW         │
│  ← GALLERY (MediaContainer +  │  $599.00   ~~$649.00~~          ← PRICE (+custom was-price) │
│     MediaFormats)             │  Buy 3+ for $579                ← VOLUME_PRICES   │
│                               │  "Save 10% on lenses"           ← PROMOTIONS      │
│                               │  Color: [Black][Silver]         ← VARIANT_FULL    │
│                               │  ● In stock (12)                ← STOCK           │
│                               │  [Add to cart] [Pick up in store] ← CMS AddToCart component │
├───────────────────────────────┴──────────────────────────────────────────────────┤
│ Tabs (CMS TabParagraphContainer):                                                │
│  [Details] ← DESCRIPTION/SUMMARY   [Specs] ← CLASSIFICATION                      │
│  [Reviews] ← CustomerReview list   [Delivery] ← CMS paragraph / DELIVERY_MODE_AVAILABILITY │
├──────────────────────────────────────────────────────────────────────────────────┤
│ "You may also like" ← ProductReferencesComponent (ProductReference: SIMILAR, ACCESSORIES…) │
│ "Recently viewed"   ← custom RecentlyViewedComponent (session/cookie/customer)    │
└──────────────────────────────────────────────────────────────────────────────────┘
```

## 1. Price: how it is calculated and shown

```
ProductPageController
  └─ productFacade.getProductForCodeAndOptions(code, [..., PRICE, VOLUME_PRICES, PRICE_RANGE])
        └─ ProductPricePopulator  (PRICE option)
              └─ commercePriceService.getWebPriceForProduct(product)
                    └─ priceService.getPriceInformationsForProduct(product)
                          └─ Europe1PriceFactory
                               finds matching PriceRows:
                                 product  OR productPriceGroup (PPG)
                                 user     OR userPriceGroup (UPG, e.g. "VIP")  OR all users
                                 currency = session currency (or converted from base currency)
                                 unit, minQuantity (minqtd)
                                 dateRange valid "now"
                                 net / gross = BaseStore.net
                               → most specific match wins (product+user group beats generic)
              └─ priceDataFactory.create(PriceDataType.BUY, value, currency)
                    → PriceData { value: 599.00, currencyIso: USD, formattedValue: "$599.00", priceType: BUY }
```

| What the PDP shows | Where it comes from |
|--------------------|---------------------|
| Main price | `PRICE` → best PriceRow for quantity 1 |
| Volume/tier prices ("3+ for $579") | `VOLUME_PRICES` → PriceRows with `minqtd` > 1 → `volumePrices` list |
| "From $499" on a base product | `PRICE_RANGE` → min/max over the variants' prices |
| Customer-specific price (VIP, B2B) | PriceRow with a `ug` (UserPriceGroup) that the customer belongs to |
| Strike-through "was" price | **Not OOTB.** Usually custom: an extra PriceRow/attribute (list price) or the promotion engine's potential discount |
| Promotion message | `PROMOTIONS` → potential promotions from the promotion engine (doesn't change the PDP price itself; the discount is applied in the cart) |
| Taxes | Net/gross from the BaseStore; TaxRows apply in cart calculation |

> **Common follow-up:** *"The PDP price and the cart price are different. Why?"* The PDP shows the catalog price (PriceRow); the cart runs the **full calculation**: promotions, quantity tiers, user group at login time, taxes, delivery. A stale Solr price only affects the PLP. Also check whether the user logged in after viewing (a different user price group).

See [Pricing](../documents/phase3-commerce/15-pricing.md) for PriceRow details.

## 2. Features / specifications (classification)

```
Classification system (e.g. "ElectronicsClassification", version "1.0")
  └─ ClassificationClass  "Digital Cameras" (it's a category; the product is assigned to it)
        └─ ClassAttributeAssignment  (class + attribute + unit + type + range + order)
              ├─ ClassificationAttribute "Resolution"   unit: MP
              ├─ ClassificationAttribute "Sensor type"  (enum values)
              └─ ClassificationAttribute "Weight"       unit: g
Product CAM-100
  └─ ProductFeature rows  (product, qualifier = assignment, value, unit, language if localized)
        Resolution = 12.2 MP,  Sensor type = CMOS,  Weight = 475 g
```

```
CLASSIFICATION option
  └─ ProductClassificationPopulator
        └─ classificationService.getFeatures(product)  → FeatureList (Feature + FeatureValues)
        └─ classificationConverter / featureConverter
              → List<ClassificationData> (one per class/group)
                   └─ List<FeatureData> { name, code, comparable, featureUnit, featureValues[] }
JSP: productDetailsClassifications.tag (Specs tab) loops over groups and features
```

- Classification attributes let you add **specs without changing `items.xml`**: business users define them in Backoffice and products in a class inherit them
- Values are stored as `ProductFeature` rows (they are synced with the product and can be indexed in Solr as facets)
- Feature `comparable` → product comparison; `range`/enum values → dropdowns in Backoffice

**Classification feature vs a normal attribute:** use an items.xml attribute for data that code depends on (logic, typed, fast). Use classification for many category-specific, display-oriented specs (TV size vs shirt fabric).

## 3. Product details: description, images, stock, variants

| Section | Option / source | Notes |
|---------|-----------------|-------|
| Name, code, URL, manufacturer, EAN | `BASIC`, `URL` | Localized `name` in the session language |
| Summary / description | `SUMMARY`, `DESCRIPTION` | Localized rich text from `Product.description` |
| Image gallery | `GALLERY` (+ `IMAGES`) | `Product.galleryImages` = MediaContainers; each holds medias in **MediaFormats** (e.g. `1200Wx1200H` → zoom, `515Wx515H` → product, `96Wx96H` → thumbnail) mapped through the image format mapping config |
| Stock | `STOCK` | `commerceStockService.getStockLevelStatusForProductAndBaseStore` → inStock / lowStock / outOfStock + level; warehouses of the BaseStore; pickup in store via PointOfService stock |
| Variants (size/color) | `VARIANT_FULL`, `VARIANT_MATRIX`, `VARIANT_FIRST_VARIANT` | Base product → VariantProducts (e.g. ApparelStyle/Size). Selecting a variant navigates to its own PDP URL |
| Categories / breadcrumb | `CATEGORIES` + `productBreadcrumbBuilder` | Uses the primary category path |
| Delivery availability | `DELIVERY_MODE_AVAILABILITY` | Whether it can ship / be picked up |
| Related products | `ProductReferencesComponent` → `productFacade.getProductReferencesForCode(code, referenceTypes, options, limit)` | `ProductReference` items typed SIMILAR, ACCESSORIES, CROSSELLING, UPSELLING… |
| Tab content | CMS `TabParagraphContainer` with `ProductDetailsTabComponent`, `ProductSpecsTabComponent`, `ProductReviewsTabComponent`, `CMSTabParagraphComponent` | Editors add, remove or reorder tabs in the content catalog without code |

## 4. Reviews and ratings

```
Data:  CustomerReview (product, user, rating 1–5, headline, comment, language,
                       approvalStatus: PENDING / APPROVED / REJECTED, blocked)
       Product.averageRating / number of reviews (derived)

Show:  REVIEW option → average rating + count on ProductData
       Reviews tab   → GET /…/p/{code}/reviewhtml/{3|all}  (Ajax, in the Accelerator ProductPageController)
                       → productFacade.getReviews(code, limit) → only APPROVED reviews in the session language

Write: POST /…/p/{code}/review  (logged-in or anonymous, per config)
       → validation (ReviewForm) → productFacade.postReview(code, reviewData)
       → saved as PENDING → moderated in Backoffice (approve/reject) → visible after approval
```

- Moderation is configurable (auto-approve vs manual)
- Ratings are often indexed in Solr for "sort by rating" / rating facets on the PLP → re-index after approval
- Loading reviews through **Ajax** keeps the main PDP response fast
- Spartacus: `GET /products/{code}/reviews`, `POST /products/{code}/reviews`

## 5. Recently viewed products

**There is no standard core `ProductOption` or service for this in most versions; projects usually build it.** (SAP Commerce Cloud Context-Driven Services / Merchandising can provide "recently viewed" strategies if licensed.) A typical design:

```
1. RECORD  ProductPageController.productDetail(...)
             → recentlyViewedService.add(productCode)
                - anonymous: session attribute / cookie (list of last N codes, most recent first, no duplicates)
                - logged in: also persist on the customer (custom item/attribute) to keep it across devices
                  (merge the cookie list into the customer list on login)

2. SHOW    CMS RecentlyViewedProductsComponent (custom, extends SimpleCMSComponent)
             in a PDP / homepage slot
             → RecentlyViewedComponentController.fillModel()
                 codes = recentlyViewedService.get(maxItems), excluding the current product
                 products = productSearchFacade (Solr search by code list)  ← cheap, PLP-style data
                            or productFacade.getProductForCodeAndOptions(code, [BASIC, PRICE]) per code
                 filter out products no longer Online / purchasable
             → carousel JSP (same tag as the product carousel)

3. PERFORMANCE
   - keep N small (e.g. 10), store codes not models
   - render lazily (Ajax after page load) so it doesn't slow down the PDP
   - don't let a PUBLIC CDN cache the PDP fragment that contains user-specific lists
```

- **Spartacus:** usually done fully in the browser. Store the codes in `localStorage` on PDP visits and render a carousel that loads the products through OCC (`/products/search?query=:relevance:code:...` or per-product calls with `fields=BASIC`)
- **Privacy/GDPR:** browsing history is personal data, so respect consent (anonymous consent / cookie consent) and include it in data exports and deletion

### Similar question: "Customers who bought this also bought" / recommendations

Use `ProductReference`s (manual or imported), the Merchandising/Personalization modules, or an external recommendation engine through a CMS component. The data comes from the recommendation source, and the rendering reuses the product carousel.

## Code sketch: the PDP controller options (Accelerator)

```java
// ProductPageController (simplified)
protected void populateProductDetailForDisplay(final String productCode, final Model model, final HttpServletRequest request)
{
    final List<ProductOption> options = new ArrayList<>(Arrays.asList(
            ProductOption.VARIANT_FIRST_VARIANT, ProductOption.BASIC, ProductOption.URL, ProductOption.PRICE,
            ProductOption.SUMMARY, ProductOption.DESCRIPTION, ProductOption.GALLERY, ProductOption.CATEGORIES,
            ProductOption.REVIEW, ProductOption.PROMOTIONS, ProductOption.CLASSIFICATION,
            ProductOption.VARIANT_FULL, ProductOption.STOCK, ProductOption.VOLUME_PRICES,
            ProductOption.PRICE_RANGE, ProductOption.DELIVERY_MODE_AVAILABILITY));

    final ProductData productData = productFacade.getProductForCodeAndOptions(productCode, options);

    model.addAttribute("product", productData);
    model.addAttribute("galleryImages", getGalleryImages(productData));      // grouped by format
    model.addAttribute("pageType", PageType.PRODUCT.name());
    recentlyViewedService.add(productCode);                                 // custom
}
```

## Rapid-fire follow-ups

**Q. How do you add a new section (e.g. "Warranty info") to the PDP?**
Data: attribute → populator on a ProductOption → request the option in the controller. Layout: a new CMS component or tab in the ProductPage template slot (content catalog Staged → sync). No hardcoding in the JSP if editors should control it.

**Q. Why does the PDP show a price but the PLP shows none or an old one?**
The PDP reads PriceRows from the DB live; the PLP shows the price indexed in Solr. Re-index after price changes (and sync, if the price rows are catalog-aware).

**Q. Why are specs missing on the PDP?**
The product isn't assigned to the classification class (category), the classification catalog version isn't on the session or isn't synced, there are no `ProductFeature` values in Online, the `CLASSIFICATION` option isn't requested, or it's a language issue (localized feature values).

**Q. Why does the PDP show "out of stock" although Backoffice has stock?**
The stock is in a warehouse that isn't linked to the current BaseStore, the status is forced (`inStockStatus = forceOutOfStock`), or the reserved quantity ≥ available. The PLP may also show a stale indexed stock status.

**Q. Why does a new review not appear?**
It is PENDING moderation, written in another language, or the average rating isn't refreshed or re-indexed.

**Q. How do you keep the PDP fast?**
Request only the needed ProductOptions, load reviews, recommendations and recently viewed lazily (Ajax), avoid DB calls in JSP/tags, rely on the region cache and CDN-cached media, and keep the number of components reasonable.

---

# Part 3: Other important storefront questions

### Q3. How does the storefront know which site to show?

`CMSSiteFilter` → `cmsSiteService.getSiteForURL(url)` matches the request URL against each `CMSSite.urlPatterns` (regular expressions, e.g. `(?i)^https?://electronics\.[^/]+(|/.*|\?.*)$`, or `?site=electronics` locally). The matched site defines the BaseStore, the catalogs (→ session catalog versions), languages, currencies, the Solr config and the theme. If there is no match, you get a 404 or a "site not found" error.

### Q4. Why do customers never see Staged products?

The site filter sets the **session catalog versions** to the Online versions. **Catalog version search restrictions** are applied to FlexibleSearch for catalog items, so queries return Online items only. Solr also indexes the Online version. Preview/SmartEdit switches the session to Staged using a preview ticket.

### Q5. What is a CMS page, template, slot and component?

- **PageTemplate:** layout definition plus the JSP (`frontendTemplateName`); defines the available slot positions
- **AbstractPage** (ContentPage, ProductPage, CategoryPage): one page using a template
- **ContentSlot:** a container at a position; slots are shared through the template (`ContentSlotForTemplate`, e.g. header/footer) or page-specific (`ContentSlotForPage`)
- **AbstractCMSComponent:** content inside a slot (banner, paragraph, product carousel, navigation)

The page determines which slots and components render. Controllers only add data.

### Q6. How are CMS components rendered? How do you create a custom component?

The `cms:pageSlot` / `cms:component` tags render each component. Simple components use a JSP named after the type (`<componentTypeCode>.jsp` under the CMS views folder). Data-driven components use a **component controller** extending `AbstractCMSComponentController<T>` and annotated `@Controller("MyComponentController")` with `@RequestMapping("/view/MyComponentController")`. Its `fillModel(request, model, component)` method loads the data.

Steps for a custom component:
1. Item type extending `SimpleCMSComponent` in items.xml
2. JSP view (and a controller if data is needed)
3. ImpEx: component instance + slot assignment (`ContentSlot.cmsComponents`) in the content catalog Staged version, then sync
4. Backoffice/SmartEdit config so editors can manage it (and a Spartacus Angular mapping if headless)

### Q7. How are product and category URLs generated (SEO)?

`UrlResolver`s (`productModelUrlResolver`, `categoryModelUrlResolver`) build URLs from a pattern, e.g. `/{category-path}/{product-name}/p/{product-code}` and `/{category-path}/c/{category-code}`. The controllers match only `/**/p/{code}` and `/**/c/{code}`, so the readable part is free text. The controller **redirects (301)** to the canonical URL if the requested path differs. Other SEO pieces: canonical link tags, the robots meta (`SeoRobotsFollowBeforeViewHandler`), meta keywords/description from product data, **sitemap generation** (`SiteMapMediaJob`), hreflang per language, and localized URLs through URL encoding attributes (`/en/USD/`).

### Q8. What are addons, and how do they differ from extensions?

An **addon** is an extension that injects web resources (JSPs, tags, JS/CSS, controllers, Spring config) **into a storefront without modifying it**. Install it with `ant addoninstall -Daddonnames="myaddon" -DaddonStorefront.yacceleratorstorefront="mystorefront"`; files are copied into the storefront's `addons/` folder during the build. Examples: B2B, ASM, promotions UI and SmartEdit addons. They are for reusable storefront features. A plain extension is for backend logic. (In Spartacus, features come as npm libraries instead of addons.)

### Q9. How would you add a new field (e.g. "eco score") to the PDP?

items.xml attribute → `ProductData` property (beans.xml) → populator registered for a `ProductOption` (or on `productConverter`) → make sure the controller requests that option → display it in the PDP JSP/tag. If it should also appear on the PLP: add a `SolrIndexedProperty` + value provider, add a `SearchResultValueData` → `ProductData` mapping (a populator on the search result converter), and **re-index**. In Spartacus: add the OCC WsDTO field and `fields`, and the Angular component.

### Q10. How do you add a new page and controller to the storefront?

Create a controller extending `AbstractPageController` (or `AbstractSearchPageController`) with a `@RequestMapping`. Create a `ContentPage` with a template and label in ImpEx (content catalog Staged → sync). In the controller, `storeCmsPageInModel(model, getContentPageForLabelOrId("myPage"))`, set the meta data and breadcrumbs, and return `getViewForPage(model)`. Secure it in the Spring Security config if needed (e.g. hard login for account pages).

### Q11. What are BeforeControllerHandlers and BeforeViewHandlers?

Pluggable hooks run by MVC interceptors. **Before-controller** handlers can stop or redirect a request before any controller runs: security user check, require hard login, set UI experience. **Before-view** handlers add common model data before JSP rendering: theme, analytics, SEO robots, CMS preview data. Add your own handler by implementing the interface and merging it into the handler list bean with a `listMergeDirective`.

### Q12. How does the cart persist for anonymous users?

The cart lives in the Hybris session. `CartRestorationFilter` and a cart cookie (a GUID) restore it when the session expires. On login, the anonymous cart is **merged** with or **restored** into the user's saved cart (`commerceCartMergingStrategy` / cart restoration strategies).

### Q13. Soft login vs hard login?

**Soft login:** the user is recognised through a remember-me cookie, can browse and see their name, and the cart is restored. **Hard login:** the user has entered a password in this session, and a secure GUID cookie is set. It is required for my-account, checkout and payment (enforced by `RequireHardLoginBeforeControllerHandler` and the `@RequireHardLogIn` annotation).

### Q14. How do you improve PLP/PDP performance?

- PLP: data from **Solr only**. Don't call the DB per product in populators or JSP; add indexed properties instead
- PDP: request only the needed **ProductOptions**; avoid N+1 queries in populators; rely on the region cache; load reviews and recommendations lazily (Ajax)
- CMS: keep the component count per page reasonable; cache restriction-free components
- Static assets on a **CDN**, minified/bundled (wro4j in the Accelerator), images with the right formats
- HTTP caching / a CDN for anonymous pages (be careful with personalised content and carts)
- Solr: tune the index, facets, `rows`; avoid deep pagination
- Profile with Dynatrace / HAC; watch the session size

### Q15. How does preview / SmartEdit work?

A preview ticket (`CMSPreviewTicket`) points to `PreviewData`: Staged catalog versions, a user, a time, a language. The site filter detects the ticket parameter and puts the **Staged** versions on the session, so editors see unpublished content inside the real storefront. SmartEdit loads the storefront in an iframe with editing decorators (Accelerator through the SmartEdit addon; Spartacus through the SmartEdit library).

### Q16. Accelerator vs Spartacus: why migrate?

Spartacus gives a decoupled frontend release cycle, an API-first design (the same APIs serve mobile apps), modern UX/PWA, SSR for SEO, upgradeable npm libraries, and it follows SAP's roadmap (the JSP Accelerator storefront is legacy). The trade-offs: more moving parts (Node SSR, OCC performance, CORS and OAuth), plus an Angular skill set and re-implementing custom JSP features.

### Q17. A product exists in Backoffice but the storefront shows 404. What do you check?

1. Is it in the **Online** catalog version (synced)? It may only exist in Staged.
2. `approvalStatus = approved`?
3. Online date range (`onlineDate` / `offlineDate`)?
4. Is it in the catalog of **this site**?
5. Does it have a valid price/stock if the site hides products without them?
6. Visibility restrictions (user group / category restrictions, B2B unit)?
7. For PLP/search: is it **indexed** (Solr update/full index after the sync), and does the indexer query include it?
8. Is the URL correct (product code)? Check the logs for `UnknownIdentifierException`.

### Q18. How does the storefront handle multiple languages and currencies?

The site defines the supported languages/currencies. `storeSessionFacade` sets the session language/currency, which can come from the URL (`UrlEncoderFilter` with URL encoding attributes), a cookie, or the browser default. Localized attributes (`name[en]`) return values in the session language. Prices come from PriceRows in the session currency, and Solr indexes per language and currency.

---

## One-page cheat sheet

```
ARCHITECTURE  Controller → Facade (Data, converters/populators) → Service → Model/DAO → DB | Solr
REQUEST FLOW  Filters (CMSSiteFilter ★ site + Online catalog versions, session, cart restore, URL encoding)
              → Spring Security (soft/hard login)
              → BeforeControllerHandlers → Controller → Facades → CMS page lookup
              → BeforeViewHandlers → JSP (template → slots → components / component controllers)

PRODUCT/CATEGORY DATA
  PLP/Search  → ProductSearchFacade → CommerceSearchService → SOLR (Online index)  → facets, sorts, paging
  PDP         → ProductFacade.getProductForCodeAndOptions → ProductService → DB (+ region cache)
                ProductOptions decide which populators run (PRICE, STOCK, GALLERY, PROMOTIONS…)
  PDP pieces  → Price: PriceRow via Europe1PriceFactory (product/PPG × user/UPG × currency × qty × date)
                Specs: CLASSIFICATION → ClassificationClass + ProductFeature values
                Reviews: REVIEW (avg/count) + approved CustomerReviews via Ajax
                Recently viewed: custom → session/cookie/customer list + CMS component (lazy)
  Category    → CategoryModel (DB) + CategoryPage (CMS) + products from Solr
  Spartacus   → same backend through OCC: /cms/pages + /products/{code} + /products/search

PRICE CHANGED BUT PLP OLD?  → PLP = Solr → sync + re-index
STAGED NOT SHOWN?           → session catalog versions = Online (+ restrictions)
```

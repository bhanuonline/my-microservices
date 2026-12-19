# 16. OCC REST APIs (Omni Commerce Connect)

## What is OCC?

**OCC (Omni Commerce Connect)** is SAP Commerce's out-of-the-box **RESTful API layer**. It exposes commerce features (products, search, cart, checkout, orders, users, CMS) as JSON/XML over HTTP so that **any** channel can use them: Spartacus (Composable Storefront), mobile apps, kiosks, React/Vue frontends, chatbots, partner systems.

> **Headless commerce** = the frontend is decoupled from the backend. Hybris holds the business logic, and the UI consumes it only through APIs. OCC is the "head-to-body" contract.

```
 JSP Accelerator storefront        Spartacus / Mobile / 3rd party
 (Controller → Facade → JSP)       (HTTP + JSON)
            │                                │
            ▼                                ▼
     ┌─────────────────────────────────────────────┐
     │               FACADE LAYER  (shared!)       │   ← same facades reused
     ├─────────────────────────────────────────────┤
     │               SERVICE LAYER                 │
     ├─────────────────────────────────────────────┤
     │         MODELS / Type System / DB           │
     └─────────────────────────────────────────────┘
```

**Key insight:** OCC controllers call the **same facades** as the JSP storefront. OCC is a thin web layer: request → facade → `Data` → `WsDTO` → JSON.

---

## 1. Extensions Involved

| Extension | Role |
|-----------|------|
| `commercewebservices` | The OCC web extension (v2 APIs). Since 1905/2005 you **use it directly** and extend it through OCC extensions |
| `ycommercewebservices` | Old **template**. You generated a copy (e.g. `mycommercewebservices`) and edited it. Deprecated; still seen in older projects |
| `commercewebservicescommons` | Shared WsDTOs, DataMapper, field set builder, error classes, annotations |
| `webservicescommons` | Base infrastructure: error handling, cache, Swagger support, pagination WsDTOs |
| `oauth2` / `authorizationserver` | Token issuing and OAuth client config (see doc 17) |
| `yocc` (template) | Template for creating your own **OCC extension** that plugs into `commercewebservices` |
| `*occ` addons/extensions | Feature OCC: `b2bocc`, `assistedservicewebservices`, `cmsocc`, `acceleratorocc` and so on |

### Old vs new customization style

```
OLD (≤ 1811, template-based)              NEW (1905+, extension-based)
───────────────────────────────           ──────────────────────────────────
ant extgen -Dinput.template=               ant extgen -Dinput.template=yocc
  ycommercewebservices                       -Dinput.name=myocc
→ copy of entire OCC                       → small extension, only YOUR code
→ you edit OOTB controllers directly       → OOTB commercewebservices untouched
→ painful upgrades                         → easy upgrades
```

### How an OCC extension plugs in

An OCC extension has no web context of its own. Its Spring config is **loaded into the `commercewebservices` web application context**:

```properties
# myocc/project.properties
commercewebservices.additionalWebSpringConfigs.myocc=classpath:/myocc/web/spring/myocc-web-spring.xml
```

```xml
<!-- localextensions.xml -->
<extension name="commercewebservices"/>
<extension name="myocc"/>
```

Your controllers, WsDTO mappings and validators are therefore served under the same `/occ/v2` root.

---

## 2. URL Anatomy

```
https://api.mysite.com/occ/v2/electronics/users/current/carts/00012345/entries?fields=DEFAULT&lang=en&curr=USD
└──────── host ──────┘└web┘└v┘└baseSite─┘└─────── resource path ──────────────┘└──────── query params ─────────┘
                      root ver
```

| Part | Meaning | Config |
|------|---------|--------|
| `/occ` | Web root of `commercewebservices` | `commercewebservices.webroot=/occ` |
| `/v2` | API version (v1 was removed long ago; see "OCC v1 vs v2" below) | Servlet mapping |
| `{baseSiteId}` | `BaseSiteModel.uid`, e.g. `electronics` | Resolved by `BaseSiteMatchingFilter` |
| `users/current` | Logged-in user from the token | `UserMatchingFilter` |
| `users/anonymous` | Guest | Needs a `client_credentials` token |
| `carts/current` | The current user's session cart | `CartMatchingFilter` |
| `carts/{guid}` | Anonymous cart, identified by GUID | |
| `carts/{code}` | Registered user's cart, identified by code | |
| `fields` | Response shape: BASIC / DEFAULT / FULL / custom | DataMapper |
| `lang`, `curr` | Session language and currency | Language/Currency filters |

### OCC v1 vs v2: what changed and why

| Area | **v1** (old, removed) | **v2** (current) |
|------|------------------------|------------------|
| State | **Stateful.** The cart and user were kept in the HTTP session (JSESSIONID), so the server had to remember the client | **Stateless.** Each request carries what it needs: the user is in the URL (`users/current`) and comes from the OAuth token, and the cart is in the URL (`carts/{code\|guid}`) |
| Response objects | Returned the facade **Data objects** (`ProductData`, `CartData`) almost directly | Separate **WsDTO** layer (`ProductWsDTO`), mapped from Data by **DataMapper (Orika)** (sections 5 and 6) |
| Response size | Fixed payloads, or a limited `options` param | **`fields` param** (`BASIC` / `DEFAULT` / `FULL` / custom list) lets the client ask for exactly the fields it needs |
| URL design | Loosely RESTful, action-style URLs | Clean resource URLs: `/occ/v2/{baseSiteId}/users/{userId}/carts/{cartId}/entries` |
| Security | Basic OAuth plus the session | Full **OAuth2**: password, client_credentials and other grants, `@Secured` roles (doc 17) |
| Errors | Inconsistent | Standard `ErrorListWsDTO` (type, reason, subject, message) with the correct HTTP status |
| Docs | Hand-written | **Swagger/OpenAPI** generated automatically |
| Extending | Changes went into `ycommercewebservices` itself | Extended through **OCC extensions** (from 1905/2005 onward) |

**Why v2 was needed**

1. **Headless and SPA frontends.** Spartacus, mobile apps and other headless clients can't depend on a server session. A stateless API scales horizontally behind a load balancer without sticky sessions.
2. **Decoupling.** If you expose facade Data objects directly, any internal change to `ProductData` breaks API clients. WsDTO is a stable public contract.
3. **Performance.** Mobile clients don't want a full product payload. `fields=BASIC` cuts the payload a lot.
4. **Security and standards.** Proper OAuth2, role-based access, and "use `users/current`, don't trust a userId in the path."

These were **breaking changes**: different URLs, different response shapes, and no session. That is why a new version number was needed instead of patching v1.

**When do you need a new version (v3)?**

Only for **breaking changes**:
- Removing or renaming a field, or changing its type
- Changing URL structure or required params
- Changing behaviour clients depend on, such as auth or the meaning of status codes

**No new version** is needed for **additive changes**:
- Adding a new optional field (this is what `fields` helps with)
- Adding a new endpoint, such as `/users/current/loyalty` (section 7)

In practice SAP has stayed on `/v2` for years and grows it additively. If you need a breaking change in a project, you add a new endpoint or resource (or a header-based variant) and mark the old one deprecated in Swagger. You only create `/v3` if the whole contract changes.

> **Interview one-liner:** "v1 was session-based and exposed facade Data objects. v2 is stateless with OAuth2, adds a WsDTO layer through DataMapper, `fields`-based response shaping and clean REST URLs. That was all breaking, hence a new version. Today you only version for breaking changes, and everything else is added to v2."

### Common OOTB endpoint groups

| Group | Examples |
|-------|----------|
| Products | `GET /products/{code}`, `GET /products/search?query=:relevance:category:576`, `/products/{code}/reviews`, `/products/{code}/stock` |
| Catalogs | `GET /catalogs`, `/catalogs/{catalogId}/{version}/categories/{categoryId}` |
| Users | `POST /users` (register), `GET/PATCH /users/current`, `/users/current/addresses`, `/users/current/paymentdetails` |
| Carts | `POST /users/{u}/carts`, `/carts/{c}/entries`, `/carts/{c}/vouchers`, `/carts/{c}/deliverymode`, `/carts/{c}/addresses/delivery` |
| Orders | `POST /users/{u}/orders?cartId=`, `GET /users/{u}/orders`, `/orders/{code}/cancellation`, `/orderReturns` |
| Misc | `/stores`, `/countries`, `/titles`, `/currencies`, `/languages`, `/cms/pages` (cmsocc) |

---

## 3. Request Lifecycle

This is the most important diagram in the doc. Be able to draw it.

```
HTTP request: POST /occ/v2/electronics/users/current/carts/0001/entries
 │
 ▼
┌──────────────────────────────────────────────────────────────────┐
│ 1. Servlet container (Tomcat) → web.xml of commercewebservices   │
├──────────────────────────────────────────────────────────────────┤
│ 2. Platform filters: tenant activation, Hybris session,          │
│    log4j MDC, CORS filter                                         │
├──────────────────────────────────────────────────────────────────┤
│ 3. Spring Security filter chain                                  │
│    - OAuth2 resource server filter: reads "Authorization:        │
│      Bearer xxx", loads token from token store, checks expiry    │
│      and resourceId → Authentication in SecurityContext          │
├──────────────────────────────────────────────────────────────────┤
│ 4. Commerce context filters (commerceWebServicesFilterChain)     │
│    a. BaseSiteMatchingFilter → baseSiteService.setCurrentBaseSite│
│       (also sets catalog versions on the session)                │
│    b. SessionLanguageFilter / SessionCurrencyFilter (lang/curr)  │
│    c. UserMatchingFilter → "current" = token user;               │
│       "anonymous" = anonymous user; "{id}" allowed only for       │
│       trusted clients (ASM) → userService.setCurrentUser          │
│    d. CartMatchingFilter → loads cart by code/GUID/"current",    │
│       checks ownership → cartService.setSessionCart               │
├──────────────────────────────────────────────────────────────────┤
│ 5. DispatcherServlet → HandlerMapping → @Controller method       │
│    - @Secured checked (method security)                          │
│    - @RequestBody JSON → WsDTO (Jackson)                         │
│    - Validation (Spring Validator)                               │
├──────────────────────────────────────────────────────────────────┤
│ 6. Controller → DataMapper (WsDTO → Data) → FACADE call          │
│    → Service → ModelService → DB                                 │
├──────────────────────────────────────────────────────────────────┤
│ 7. Facade returns Data (e.g. CartModificationData)               │
│    → DataMapper.map(data, CartModificationWsDTO.class, fields)   │
├──────────────────────────────────────────────────────────────────┤
│ 8. HttpMessageConverter (Jackson JSON / JAXB XML) → response      │
│    Exceptions → @ExceptionHandler → ErrorListWsDTO               │
└──────────────────────────────────────────────────────────────────┘
```

### Why filters instead of controller code?

Every request is **stateless**: there is no long-lived HTTP session the way the JSP storefront has. Each request must rebuild the Hybris session context (site, catalog versions, user, cart, language, currency) from the URL and the token. The filters do this once, centrally, so facades work exactly as they do in the storefront.

---

## 4. Controllers

### Anatomy of an OCC controller

```java
@Controller
@RequestMapping(value = "/{baseSiteId}/users/{userId}/wishlists")
@Tag(name = "Wishlists")                       // Swagger grouping (springdoc / swagger annotations)
public class WishlistController extends BaseCommerceController
{
    @Resource(name = "wishlistFacade")
    private WishlistFacade wishlistFacade;

    @Secured({ "ROLE_CUSTOMERGROUP", "ROLE_TRUSTED_CLIENT", "ROLE_CUSTOMERMANAGERGROUP" })
    @GetMapping(value = "/{wishlistCode}")
    @ResponseBody
    @Operation(operationId = "getWishlist", summary = "Get a wishlist by code")
    @ApiBaseSiteIdAndUserIdParam
    public WishlistWsDTO getWishlist(
            @Parameter(description = "Wishlist code", required = true) @PathVariable final String wishlistCode,
            @ApiFieldsParam @RequestParam(defaultValue = DEFAULT_FIELD_SET) final String fields)
    {
        final WishlistData data = wishlistFacade.getWishlist(wishlistCode);
        return getDataMapper().map(data, WishlistWsDTO.class, fields);
    }
}
```

### Things to notice

| Element | Purpose |
|---------|---------|
| `BaseController` / `BaseCommerceController` | Gives `getDataMapper()`, `validate(...)`, common `@ExceptionHandler`s, `DEFAULT_FIELD_SET` and similar constants |
| `/{baseSiteId}` in the mapping | Required so that the BaseSite filter matches |
| `@Secured` | Role check. The roles come from the token (see doc 17) |
| `@ResponseBody` returning a **WsDTO** | Never return a Model or Data directly |
| `fields` request param | Lets the client choose the response shape |
| `@ApiBaseSiteIdParam`, `@ApiFieldsParam`, `@ApiBaseSiteIdAndUserIdParam` | OCC Swagger meta-annotations |
| `@ResponseStatus(HttpStatus.CREATED)` | Use for POST that creates a resource |

### Common HTTP verb conventions in OCC

| Verb | Use | Typical status |
|------|-----|----------------|
| GET | Read | 200 |
| POST | Create / action (place order, add entry) | 201 or 200 |
| PUT | Replace / set (delivery mode, address) | 200 |
| PATCH | Partial update (update user, update entry qty) | 200 |
| DELETE | Remove | 200 / 204 |

---

## 5. Data Objects vs WsDTOs: Two DTO Layers

```
ProductModel ──(Converter + Populators)──▶ ProductData ──(DataMapper/Orika)──▶ ProductWsDTO ──▶ JSON
  (persistence)                              (facade API)                      (REST contract)
```

| | `ProductData` | `ProductWsDTO` |
|---|---|---|
| Defined in | `*facades-beans.xml` | `*commercewebservicescommons-beans.xml` or your `myocc-beans.xml` |
| Used by | Storefront + OCC | OCC only |
| Purpose | Internal facade contract | **Public API contract**; must stay stable |
| Created by | Converters / Populators | DataMapper (Orika) |

### Why not expose `ProductData` directly?

1. **API stability:** internal refactoring of the `Data` classes must not break mobile apps already in the store.
2. **Field filtering:** WsDTOs work with field-set levels.
3. **Swagger docs:** WsDTOs carry `@Schema`/`@ApiModel` metadata.
4. **Security:** you decide exactly what is public.

### Defining a WsDTO (`myocc-beans.xml`)

```xml
<bean class="com.my.occ.dto.WishlistWsDTO">
    <hints>
        <hint name="wsRelated"/>
        <hint name="alias">Wishlist</hint>
    </hints>
    <property name="code" type="String">
        <description>Wishlist identifier</description>
        <hints><hint name="required"/></hints>
    </property>
    <property name="name" type="String"/>
    <property name="entries" type="java.util.List&lt;com.my.occ.dto.WishlistEntryWsDTO>"/>
</bean>

<!-- Add a field to an OOTB WsDTO, no OOTB file edits needed -->
<bean class="de.hybris.platform.commercewebservicescommons.dto.product.ProductWsDTO">
    <property name="ecoScore" type="Integer"/>
</bean>
```

Run `ant build`: bean generation merges all `*-beans.xml` definitions of the same class.

---

## 6. DataMapper and the `fields` Parameter

### How it works

`DataMapper` (`DefaultDataMapper`) wraps the **Orika** mapping library. Orika copies properties with the **same name** automatically. The `fields` string tells it **which** properties to copy.

```java
getDataMapper().map(productData, ProductWsDTO.class, "code,name,price(formattedValue),images(url)");
```

### Field set levels

| Level | Meaning |
|-------|---------|
| `BASIC` | Minimal: IDs and names (for lists) |
| `DEFAULT` | Typical detail-page data |
| `FULL` | Everything |
| Custom | `fields=code,name,price(FULL),stock(stockLevel)` |
| Mixed | `fields=DEFAULT,ecoScore` |

Levels are configured per WsDTO with a `fieldSetLevelMapping` bean:

```xml
<bean parent="fieldSetLevelMapping" id="wishlistWsDTOFieldSetLevelMapping">
    <property name="dtoClass" value="com.my.occ.dto.WishlistWsDTO"/>
    <property name="levelMapping">
        <map>
            <entry key="BASIC"   value="code,name"/>
            <entry key="DEFAULT" value="code,name,entries(BASIC)"/>
            <entry key="FULL"    value="code,name,entries(FULL)"/>
        </map>
    </property>
</bean>
```

To make a new OOTB field appear at `DEFAULT`, override the OOTB mapping bean (same id, or a `fieldSetLevelMapping` for the same DTO with merged values, depending on version):

```xml
<bean parent="fieldSetLevelMapping" id="productWsDTOFieldSetLevelMapping">
    <property name="dtoClass" value="de.hybris.platform.commercewebservicescommons.dto.product.ProductWsDTO"/>
    <property name="levelMapping">
        <map>
            <entry key="DEFAULT" value="... existing ...,ecoScore"/>
        </map>
    </property>
</bean>
```

### When names don't match: field mappers and converters

```xml
<!-- Data.ecoRating → WsDTO.ecoScore -->
<bean parent="fieldMapper">
    <property name="sourceClass" value="de.hybris.platform.commercefacades.product.data.ProductData"/>
    <property name="destClass"   value="de.hybris.platform.commercewebservicescommons.dto.product.ProductWsDTO"/>
    <property name="fieldMapping">
        <map><entry key="ecoRating" value="ecoScore"/></map>
    </property>
</bean>
```

For type conversions (e.g. `Date` → ISO string, enum → code), register an **Orika custom converter** as a Spring bean. The OCC DataMapper picks up registered converters automatically.

### Why `fields` matters (performance)

The DataMapper only filters what is *copied*. Your **facade still populates everything** unless you also use converter options (e.g. `ProductOption.BASIC`, `PRICE`, `STOCK`) in the facade call. Good OCC endpoints map `fields` → `ProductOption`s, so expensive populators (stock, promotions, classifications) are skipped for list views.

---

## 7. Step by Step: Build a Custom Endpoint End to End

**Requirement:** `GET /occ/v2/{site}/users/current/loyalty`, which returns the customer's loyalty points and tier.

### Step 1: Generate the OCC extension

```bash
cd hybris/bin/platform
. ./setantenv.sh
ant extgen -Dinput.template=yocc -Dinput.name=myloyaltyocc -Dinput.package=com.my.loyalty.occ
```

Add it to `localextensions.xml`. Make sure `project.properties` has the `commercewebservices.additionalWebSpringConfigs.myloyaltyocc=...` line (the template generates it).

### Step 2: Model (if needed): `myloyaltycore-items.xml`

```xml
<itemtype code="Customer" autocreate="false" generate="false">
    <attributes>
        <attribute qualifier="loyaltyPoints" type="java.lang.Integer">
            <persistence type="property"/>
            <defaultvalue>Integer.valueOf(0)</defaultvalue>
        </attribute>
        <attribute qualifier="loyaltyTier" type="LoyaltyTier">
            <persistence type="property"/>
        </attribute>
    </attributes>
</itemtype>
```

### Step 3: Data bean and facade (facades extension)

```xml
<bean class="com.my.loyalty.facades.data.LoyaltyData">
    <property name="points" type="Integer"/>
    <property name="tier" type="String"/>
    <property name="pointsToNextTier" type="Integer"/>
</bean>
```

```java
public class DefaultLoyaltyFacade implements LoyaltyFacade
{
    private UserService userService;
    private LoyaltyService loyaltyService;

    @Override
    public LoyaltyData getCurrentCustomerLoyalty()
    {
        final CustomerModel customer = (CustomerModel) userService.getCurrentUser();
        final LoyaltyData data = new LoyaltyData();
        data.setPoints(customer.getLoyaltyPoints());
        data.setTier(customer.getLoyaltyTier() == null ? null : customer.getLoyaltyTier().getCode());
        data.setPointsToNextTier(loyaltyService.pointsToNextTier(customer));
        return data;
    }
}
```

> `userService.getCurrentUser()` works because the `UserMatchingFilter` already set the user from `users/current` + the token.

### Step 4: WsDTO (`myloyaltyocc-beans.xml`)

```xml
<bean class="com.my.loyalty.occ.dto.LoyaltyWsDTO">
    <hints><hint name="wsRelated"/><hint name="alias">Loyalty</hint></hints>
    <property name="points" type="Integer"/>
    <property name="tier" type="String"/>
    <property name="pointsToNextTier" type="Integer"/>
</bean>
```

### Step 5: Field level mapping (`myloyaltyocc-web-spring.xml`)

```xml
<bean parent="fieldSetLevelMapping" id="loyaltyWsDTOFieldSetLevelMapping">
    <property name="dtoClass" value="com.my.loyalty.occ.dto.LoyaltyWsDTO"/>
    <property name="levelMapping">
        <map>
            <entry key="BASIC" value="points,tier"/>
            <entry key="DEFAULT" value="points,tier,pointsToNextTier"/>
            <entry key="FULL" value="points,tier,pointsToNextTier"/>
        </map>
    </property>
</bean>
```

### Step 6: Controller

```java
@Controller
@RequestMapping(value = "/{baseSiteId}/users/{userId}/loyalty")
@Tag(name = "Loyalty")
public class LoyaltyController extends BaseCommerceController
{
    @Resource(name = "loyaltyFacade")
    private LoyaltyFacade loyaltyFacade;

    @Secured({ "ROLE_CUSTOMERGROUP", "ROLE_TRUSTED_CLIENT", "ROLE_CUSTOMERMANAGERGROUP" })
    @GetMapping
    @ResponseBody
    @Operation(operationId = "getLoyalty", summary = "Get loyalty info of the customer")
    @ApiBaseSiteIdAndUserIdParam
    public LoyaltyWsDTO getLoyalty(@ApiFieldsParam @RequestParam(defaultValue = DEFAULT_FIELD_SET) final String fields)
    {
        return getDataMapper().map(loyaltyFacade.getCurrentCustomerLoyalty(), LoyaltyWsDTO.class, fields);
    }
}
```

Make sure the controller package is component-scanned in `myloyaltyocc-web-spring.xml`:

```xml
<context:component-scan base-package="com.my.loyalty.occ.controllers"/>
```

### Step 7: Build, start, test

```bash
ant clean all && ./hybrisserver.sh

# 1. token (see doc 17)
TOKEN=$(curl -sk -X POST https://localhost:9002/authorizationserver/oauth/token \
  -d grant_type=password -d client_id=mobile_android -d client_secret=secret \
  -d username=keenreviewer1@hybris.com -d password=1234 | jq -r .access_token)

# 2. call
curl -sk -H "Authorization: Bearer $TOKEN" \
  "https://localhost:9002/occ/v2/electronics/users/current/loyalty?fields=FULL"
```

```json
{ "points": 1250, "tier": "GOLD", "pointsToNextTier": 750 }
```

### Step 8: Swagger

Open the OCC Swagger UI (`/occ/v2/swagger-ui.html` or `/occ/v2/swagger-ui/index.html`, depending on version). The `Loyalty` tag appears automatically.

### Step 9: Tests (see section 13)

---

## 8. Extending OOTB Endpoints

| Need | Best approach |
|------|---------------|
| Add a field to an OOTB response | Add the property to the WsDTO in `beans.xml` + populate `Data` (add a populator to the OOTB converter with `modifyPopulatorList`) + add it to a field level mapping |
| Change logic behind an OOTB endpoint | Override the **facade/service** bean (alias), **not** the controller |
| Add a new operation to an existing resource | New controller in your OCC extension with the same base path (e.g. `/{baseSiteId}/products/{productCode}/compare`) |
| Change OOTB controller behavior completely | Last resort: new controller mapped to the same URL + disable the OOTB one; upgrade risk |
| Accept a new field in a request body | Add it to the request WsDTO + a validator + map it to `Data` |

### Add a populator to an OOTB converter

```xml
<bean id="productEcoScorePopulator" class="com.my.facades.populators.ProductEcoScorePopulator"/>

<bean parent="modifyPopulatorList">
    <property name="list" ref="productConverter"/>
    <property name="add" ref="productEcoScorePopulator"/>
</bean>
```

Now `ProductData.ecoScore` gets populated → Orika copies it to `ProductWsDTO.ecoScore` (same name) → it shows when requested by `fields`.

---

## 9. Validation and Error Handling

### Validation

```xml
<bean id="loyaltyRedeemValidator" class="com.my.loyalty.occ.validators.LoyaltyRedeemValidator"/>
```

```java
public class LoyaltyRedeemValidator implements Validator
{
    @Override public boolean supports(final Class<?> clazz) { return LoyaltyRedeemWsDTO.class.isAssignableFrom(clazz); }

    @Override
    public void validate(final Object target, final Errors errors)
    {
        final LoyaltyRedeemWsDTO dto = (LoyaltyRedeemWsDTO) target;
        if (dto.getPoints() == null || dto.getPoints() <= 0)
        {
            errors.rejectValue("points", "field.invalid", "Points must be positive");
        }
    }
}
```

```java
@PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
@ResponseStatus(HttpStatus.CREATED)
public LoyaltyWsDTO redeem(@RequestBody final LoyaltyRedeemWsDTO body, @RequestParam(defaultValue = DEFAULT_FIELD_SET) String fields)
{
    validate(body, "loyaltyRedeem", loyaltyRedeemValidator);   // throws WebserviceValidationException
    ...
}
```

### Error response format

All OCC errors share one shape:

```json
{
  "errors": [
    {
      "type": "ValidationError",
      "subjectType": "parameter",
      "subject": "points",
      "reason": "invalid",
      "message": "Points must be positive"
    }
  ]
}
```

| Exception | HTTP | `type` |
|-----------|------|--------|
| `WebserviceValidationException` | 400 | `ValidationError` |
| `UnknownIdentifierException` | 400 / 404 | `UnknownIdentifierError` |
| `ModelNotFoundException`, `NotFoundException` | 404 | `NotFoundError` |
| `CartException` | 400 | `CartError` |
| `AccessDeniedException` | 403 | `ForbiddenError` |
| Invalid / expired token | 401 | `InvalidTokenError` |
| Unexpected exception | 500 | generic error (no stack trace!) |

Exceptions are converted by `@ExceptionHandler` methods in `BaseController` plus a **web service error factory** (`webserviceErrorFactory`) that converts exceptions/`Errors` into `ErrorWsDTO`s. To add a custom exception type, add your own `@ExceptionHandler`, or register an error converter for the factory.

**Best practice:** never leak stack traces, model PKs or SQL in messages. Log details server-side with a correlation id.

---

## 10. Pagination, Sorting, Search

OCC lists use `currentPage` (0-based), `pageSize`, `sort`:

```
GET /occ/v2/electronics/users/current/orders?currentPage=0&pageSize=20&sort=byDate
```

```json
{
  "orders": [ ... ],
  "pagination": { "currentPage": 0, "pageSize": 20, "totalPages": 5, "totalResults": 93, "sort": "byDate" },
  "sorts": [ { "code": "byDate", "selected": true } ]
}
```

Build it with `PageableData` → facade returns `SearchPageData<T>` → map to a list WsDTO containing `PaginationWsDTO`.

### Product search (Solr behind it)

```
GET /products/search?query=camera:relevance:brand:Canon:price:$100-$200&currentPage=0&pageSize=20&fields=FULL
```

Query format: `freeText:sortCode:facetKey:facetValue:facetKey:facetValue`. The response contains `products`, `facets`, `breadcrumbs`, `pagination`, `sorts`, `freeTextSearch`, and `spellingSuggestion`.

---

## 11. Caching, CORS and Other Production Concerns

### Response caching

```java
@Cacheable(value = "productCache", key = "T(de.hybris.platform.commercewebservicescommons.cache.CommerceCacheKeyGenerator).generateKey(false,true,'getProduct',#productCode,#fields)")
@CacheControl(directive = CacheControlDirective.PUBLIC, maxAge = 120)
@GetMapping("/{productCode}")
public ProductWsDTO getProduct(...)
```

| Layer | Tool |
|-------|------|
| HTTP cache headers (CDN/browser) | `@CacheControl` (OCC annotation) |
| Server-side response cache | Spring `@Cacheable` with an EhCache region and a key generator that includes site, language, currency and user where needed |
| Business data cache | Hybris region cache (models / FlexibleSearch) |

> **Danger:** never cache user-specific responses (cart, orders) as `PUBLIC`. Always include the user in the cache key, or use `PRIVATE` / `NO_CACHE`.

### CORS (Spartacus runs on a different origin)

```properties
corsfilter.commercewebservices.allowedOrigins=https://www.mysite.com http://localhost:4200
corsfilter.commercewebservices.allowedMethods=GET HEAD OPTIONS PATCH PUT POST DELETE
corsfilter.commercewebservices.allowedHeaders=origin content-type accept authorization cache-control if-none-match x-anonymous-consents
corsfilter.commercewebservices.exposedHeaders=x-anonymous-consents occ-personalization-id occ-personalization-time
corsfilter.commercewebservices.allowCredentials=true
```

### Other checklist items

- **CCv2:** OCC runs on the `api` aspect, behind its own endpoint (`api.<env>...`)
- Enable **gzip** compression and use `fields` to limit payload size
- **Rate limiting / WAF** in front (CCv2 has IP filtering; heavier rate limiting is often done at the CDN)
- **Timeouts:** don't block OCC threads on slow external calls; use async processes
- **Logging:** request id (MDC), never log tokens or passwords

---

## 12. The OCC Checkout Flow

This is a classic interview question. Here is the full guest and registered flow:

```
# 0. Token
POST /authorizationserver/oauth/token            (client_credentials for guest, password/code for login)

# 1. Create cart
POST /occ/v2/{site}/users/anonymous/carts         → { "guid": "a1b2..." }        (guest)
POST /occ/v2/{site}/users/current/carts           → { "code": "00001001" }       (registered)

# 2. Add entries
POST /users/current/carts/{cartId}/entries
     { "product": { "code": "1934793" }, "quantity": 2 }

# 3. (guest only) attach an email
PUT  /users/anonymous/carts/{guid}/email?email=guest@mail.com

# 4. Delivery address
POST /users/current/carts/{cartId}/addresses/delivery
     { "firstName":"..","lastName":"..","line1":"..","town":"..","postalCode":"..","country":{"isocode":"US"} }

# 5. Delivery modes
GET  /users/current/carts/{cartId}/deliverymodes
PUT  /users/current/carts/{cartId}/deliverymode?deliveryModeId=standard-gross

# 6. Payment
POST /users/current/carts/{cartId}/paymentdetails       (or a PSP-specific flow / payment sop endpoints)

# 7. Vouchers / promotions (optional)
POST /users/current/carts/{cartId}/vouchers?voucherId=SUMMER10

# 8. Place order
POST /users/current/orders?cartId={cartId}&termsChecked=true
     → OrderWsDTO { code, status, entries, totalPrice ... }
     → CommerceCheckoutService.placeOrder → order-process business process starts
```

### Login during checkout: cart merge

```
POST /users/current/carts?oldCartId={anonymousGuid}&toMergeCartGuid={userCartGuid}
```

The anonymous cart's entries are merged into the user's cart (see doc 17, section 8).

---

## 13. Testing OCC

### Integration test (Hybris style)

```java
@NeedsEmbeddedServer(webExtensions = { "commercewebservices", "oauth2" })
@IntegrationTest
public class LoyaltyControllerIntegrationTest extends AbstractRestTest   // or ServicelayerTest + WsRequestBuilder
{
    private WsSecuredRequestBuilder wsSecuredRequestBuilder;

    @Before
    public void setUp() throws Exception
    {
        importCsv("/myloyaltyocc/test/testdata.impex", "utf-8");
        wsSecuredRequestBuilder = new WsSecuredRequestBuilder()
                .extensionName("commercewebservices")
                .path("v2/electronics/users/current/loyalty")
                .client("mobile_android", "secret")
                .resourceOwner("test@mail.com", "1234")
                .grantResourceOwnerPassword();
    }

    @Test
    public void shouldReturnLoyalty()
    {
        final Response response = wsSecuredRequestBuilder.build().accept(MediaType.APPLICATION_JSON).get();
        assertEquals(200, response.getStatus());
        final LoyaltyWsDTO dto = response.readEntity(LoyaltyWsDTO.class);
        assertEquals(Integer.valueOf(100), dto.getPoints());
    }
}
```

### Unit test the controller (Mockito)

```java
@UnitTest
@RunWith(MockitoJUnitRunner.class)
public class LoyaltyControllerTest
{
    @InjectMocks private LoyaltyController controller;
    @Mock private LoyaltyFacade loyaltyFacade;
    @Mock private DataMapper dataMapper;

    @Test
    public void mapsFacadeResultWithFields()
    {
        final LoyaltyData data = new LoyaltyData();
        when(loyaltyFacade.getCurrentCustomerLoyalty()).thenReturn(data);
        controller.setDataMapper(dataMapper);

        controller.getLoyalty("BASIC");

        verify(dataMapper).map(data, LoyaltyWsDTO.class, "BASIC");
    }
}
```

### Manual testing

- Postman collection with environment variables `{{host}}`, `{{site}}`, `{{token}}`
- Swagger UI "Authorize" button (OAuth2 password / client credentials)
- Spartacus network tab: copy any OCC call as cURL

---

## 14. Common Pitfalls

| Pitfall | Fix |
|---------|-----|
| `Cannot find BaseSite` (400) | Wrong `baseSiteId`, or the site has no channel/stores configured |
| 401 with a valid user | Token expired, wrong `resourceIds`, or the token is from another environment |
| 403 on a custom endpoint | `@Secured` roles don't match the token's authorities |
| New WsDTO field always null | Missing populator on the `Data` side, a name mismatch (needs a fieldMapper), or not in the field level |
| Slow list endpoints | Facade populates FULL data; map `fields` to converter options |
| User A reads user B's cart | Never bypass `CartMatchingFilter` / ownership checks in custom code |
| Endpoint not found (404) | Controller package not component-scanned, or the extension spring config not registered via `additionalWebSpringConfigs` |
| Changed OOTB controller, upgrade broke | Extend through facades and populators instead |

---

## 15. Interview Q&A

**Q1. What is OCC and why is it needed?**
OCC is SAP Commerce's REST API layer exposing commerce functionality as JSON/XML. It enables headless and omnichannel commerce: Spartacus, mobile and third-party clients reuse the same facades and business logic.

**Q2. Explain the OCC request flow.**
Tomcat → platform filters → Spring Security OAuth2 filter (token → Authentication) → commerce filters (BaseSite, Language/Currency, User, Cart) → DispatcherServlet → controller (`@Secured`, validation) → DataMapper WsDTO→Data → facade → service → DB → Data → DataMapper → WsDTO filtered by `fields` → JSON. Exceptions → ErrorListWsDTO.

**Q3. Difference between Data and WsDTO?**
Data is the internal facade DTO shared with the storefront. WsDTO is the public, versioned REST contract with field-level filtering and Swagger metadata. This decouples the API from internal refactors.

**Q4. What is the `fields` parameter?**
It controls the response shape: BASIC/DEFAULT/FULL levels configured with `fieldSetLevelMapping`, or explicit lists like `code,name,price(value)`. It reduces payload size and lets one endpoint serve both lists and detail pages.

**Q5. How do you add a new attribute to the product API?**
Item type attribute → `ProductData` property in beans.xml → populator added to `productConverter` via `modifyPopulatorList` → `ProductWsDTO` property in beans.xml → add it to a field level mapping → `ant all`. No OOTB file is edited.

**Q6. How do you create a new endpoint without modifying OOTB code?**
`extgen` with the `yocc` template → an extension loaded into the commercewebservices context through `additionalWebSpringConfigs` → controller extends `BaseCommerceController` → WsDTO + field mapping → facade.

**Q7. `ycommercewebservices` vs `commercewebservices`?**
`ycommercewebservices` is the older template that is copied and modified, which makes upgrades hard. `commercewebservices` (1905+) is used as is and extended with OCC extensions.

**Q8. How does OCC know the current user and cart if it's stateless?**
From the token (authenticated principal) and the URL: `UserMatchingFilter` resolves `current`/`anonymous`/`{id}` and `CartMatchingFilter` resolves `current`/code/GUID, then they set them on the Hybris session for that request.

**Q9. How do you handle errors in OCC?**
Throw meaningful exceptions (validation, not found, cart) → `@ExceptionHandler` in BaseController + the error factory convert them to `ErrorListWsDTO` with type/subject/reason/message and the right HTTP status. No stack traces in responses.

**Q10. How do you secure an OCC endpoint?**
OAuth2 bearer token + `@Secured` with roles (ROLE_CUSTOMERGROUP, ROLE_TRUSTED_CLIENT, ROLE_CLIENT…). Use `users/current` instead of trusting a userId from the path, plus ownership checks (cart filter). See doc 17.

**Q11. How do you improve OCC performance?**
Narrow `fields` + converter options, `@Cacheable` for public data, `@CacheControl` headers for the CDN, avoid N+1 in populators, paginate, keep external calls asynchronous, and scale the `api` aspect separately in CCv2.

**Q12. How do you version OCC APIs?**
OOTB uses `/v2` and evolves additively: new optional fields never break clients. For breaking changes, add a new endpoint/resource or a header-based variant and deprecate the old one through Swagger. For what changed from v1 to v2 and why, see section 2, "OCC v1 vs v2".

---

## 16. Summary

| Concept | Key class / config |
|---------|-------------------|
| OCC web app | `commercewebservices` (web root `/occ`, `/v2`) |
| Customization | `yocc` extension + `commercewebservices.additionalWebSpringConfigs.<ext>` |
| Context resolution | BaseSite / User / Cart / Language / Currency matching filters |
| Controller base | `BaseController`, `BaseCommerceController` |
| Response DTO | `*WsDTO` defined in `*-beans.xml` |
| Mapping | `DataMapper` (Orika) + `fieldSetLevelMapping` + `fieldMapper` |
| Security | OAuth2 bearer + `@Secured` |
| Errors | `ErrorListWsDTO`, `WebserviceValidationException`, error factory |
| Caching | `@Cacheable` + `@CacheControl` |
| API docs | Swagger/OpenAPI annotations (`@Operation`, `@Parameter`, `@ApiFieldsParam`) |
| Testing | `WsSecuredRequestBuilder`, `@NeedsEmbeddedServer`, Mockito |

# 16a. OCC Customisation: Every Touch Point

> Prerequisite: [16-occ-rest-apis.md](16-occ-rest-apis.md) (request lifecycle, WsDTO, DataMapper, the basic custom endpoint).
> This doc answers the real project question: **"The business wants X changed in the API. Where exactly do I change it, without touching OOTB code?"**

---

## 0. Customisation Decision Map

```
Request ─▶ [Filters] ─▶ [Security] ─▶ [Controller] ─▶ [Validator] ─▶ [DataMapper in] ─▶ [Facade] ─▶ [Service/Strategy]
                                                                                            │
Response ◀─ [Error handling] ◀─ [Cache/Headers] ◀─ [DataMapper out + fields] ◀─ [Converter/Populators] ◀┘
```

| # | Business need | Touch point | Section |
|---|---------------|-------------|---------|
| 1 | Show a new attribute in an OOTB response | Populator + WsDTO property + field level | §1 |
| 2 | Accept a new attribute in an OOTB request | Request WsDTO + override endpoint or a new endpoint | §2 |
| 3 | Change the **logic** behind an OOTB endpoint | Override facade/service/strategy bean (alias) | §3 |
| 4 | Change the **web behaviour** of an OOTB endpoint | `@RequestMappingOverride` | §4 |
| 5 | Field name or type differs between Data and WsDTO | `fieldMapper` / Orika converter | §5 |
| 6 | Add or change validation rules | Validator beans / override OOTB validator | §6 |
| 7 | Custom error type or format | Custom exception + handler / error converter | §7 |
| 8 | Logic for every request (header, tenant, country, audit) | Custom filter in the OCC filter chain / HandlerInterceptor | §8 |
| 9 | New role / public endpoint | `@Secured`, security config | §9 |
| 10 | Cache a custom endpoint | Cache region + key + `@CacheControl` | §10 |
| 11 | Swagger documentation changes | OpenAPI annotations, hide/group endpoints | §11 |
| 12 | Remove or disable an OOTB endpoint | Override with 404 / security deny / gateway | §12 |
| 13 | Frontend consumes the new API | Spartacus endpoint config + adapter/normalizer | §13 |
| 14 | Test the customisation | Mockito unit + Spock / integration tests | §14 |

**Golden rule (order of preference):**
1. Configuration (field mappings, properties)
2. Add beans (populators, validators, filters)
3. Override beans via **alias** (facades, services, strategies)
4. Add new controllers/endpoints in your **OCC extension**
5. Override an OOTB endpoint mapping (`@RequestMappingOverride`), as a last resort
6. ❌ Never edit `commercewebservices` source or a copy of it

---

## 1. Add a New Attribute to an OOTB Response

**Requirement:** `GET /products/{code}` must return `ecoScore` and `sustainabilityLabel`.

### Step 1: Item type (`mycore-items.xml`)

```xml
<itemtype code="Product" autocreate="false" generate="false">
    <attributes>
        <attribute qualifier="ecoScore" type="java.lang.Integer"><persistence type="property"/></attribute>
        <attribute qualifier="sustainabilityLabel" type="localized:java.lang.String"><persistence type="property"/></attribute>
    </attributes>
</itemtype>
```

### Step 2: Data property (`myfacades-beans.xml`)

```xml
<bean class="de.hybris.platform.commercefacades.product.data.ProductData">
    <property name="ecoScore" type="Integer"/>
    <property name="sustainabilityLabel" type="String"/>
</bean>
```

### Step 3: Populator, attached only when needed

```java
public class ProductSustainabilityPopulator implements Populator<ProductModel, ProductData>
{
    @Override
    public void populate(final ProductModel source, final ProductData target)
    {
        target.setEcoScore(source.getEcoScore());
        target.setSustainabilityLabel(source.getSustainabilityLabel());   // session language already set by OCC filter
    }
}
```

Option A: always run it (attach it to `productConverter`):

```xml
<bean id="productSustainabilityPopulator" class="com.my.facades.populators.ProductSustainabilityPopulator"/>
<bean parent="modifyPopulatorList">
    <property name="list" ref="productConverter"/>
    <property name="add" ref="productSustainabilityPopulator"/>
</bean>
```

Option B (better for performance): run it only for a **ProductOption**. Add it to the configurable populator map used by `productConfiguredPopulator`:

```xml
<bean parent="configurablePopulatorModification">
    <property name="target" ref="productConfiguredPopulator"/>
    <property name="keyType" value="de.hybris.platform.commercefacades.product.ProductOption"/>
    <property name="key" value="SUMMARY"/>          <!-- or a new enum value you add via beans.xml -->
    <property name="add" ref="productSustainabilityPopulator"/>
</bean>
```

### Step 4: WsDTO property (`myocc-beans.xml`)

```xml
<bean class="de.hybris.platform.commercewebservicescommons.dto.product.ProductWsDTO">
    <property name="ecoScore" type="Integer"><description>Eco score 0-100</description></property>
    <property name="sustainabilityLabel" type="String"/>
</bean>
```

### Step 5: Field levels

Names match, so Orika copies the values automatically. Make them visible at `DEFAULT`/`FULL` by extending the OOTB mapping. Look up the exact bean id in `commercewebservices-web-spring.xml` (or `*-dto-level-mappings-*.xml`) and redefine it with the extra fields:

```xml
<bean parent="fieldSetLevelMapping" id="productWsDTOFieldSetLevelMapping">
    <property name="dtoClass" value="de.hybris.platform.commercewebservicescommons.dto.product.ProductWsDTO"/>
    <property name="levelMapping">
        <map>
            <entry key="BASIC"   value="purchasable,stock,name,baseProduct,availableForPickup,code,url,price"/>
            <entry key="DEFAULT" value="<copy OOTB DEFAULT value>,ecoScore,sustainabilityLabel"/>
            <entry key="FULL"    value="<copy OOTB FULL value>,ecoScore,sustainabilityLabel"/>
        </map>
    </property>
</bean>
```

> Clients can always request it explicitly: `?fields=DEFAULT,ecoScore`. A level mapping is only needed when it should appear by default.

### Step 6: Verify

```
GET /occ/v2/electronics/products/1934793?fields=code,name,ecoScore,sustainabilityLabel&lang=de
```

**Checklist when the field is null:** populator registered? Is the facade call using the option you attached to? Do the property names match exactly? Is it in `fields`? Did you run `ant all` (beans regenerated)?

---

## 2. Accept a New Attribute in an OOTB Request

**Requirement:** a customer can add a **gift message** per cart entry.

The OOTB add-to-cart endpoint takes `OrderEntryWsDTO`, but internally it only calls `cartFacade.addToCart(code, qty)`. **A new field in the request WsDTO is silently ignored.** You need a request DTO field **plus** code that uses it.

### Option A (recommended): a new sub-resource endpoint

```
PATCH /users/{userId}/carts/{cartId}/entries/{entryNumber}/giftmessage   { "message": "Happy birthday!" }
```

```java
@Controller
@RequestMapping(value = "/{baseSiteId}/users/{userId}/carts/{cartId}/entries/{entryNumber}/giftmessage")
public class GiftMessageController extends BaseCommerceController
{
    @Resource private GiftMessageFacade giftMessageFacade;
    @Resource private Validator giftMessageValidator;

    @Secured({ "ROLE_CUSTOMERGROUP", "ROLE_CLIENT", "ROLE_TRUSTED_CLIENT", "ROLE_CUSTOMERMANAGERGROUP" })
    @PatchMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public OrderEntryWsDTO setGiftMessage(@PathVariable final long entryNumber,
                                          @RequestBody final GiftMessageWsDTO body,
                                          @RequestParam(defaultValue = DEFAULT_FIELD_SET) final String fields)
    {
        validate(body, "giftMessage", giftMessageValidator);
        // CartMatchingFilter already put the right cart in the session (ownership checked)
        final OrderEntryData entry = giftMessageFacade.setGiftMessage((int) entryNumber, body.getMessage());
        return getDataMapper().map(entry, OrderEntryWsDTO.class, fields);
    }
}
```

The cart **must** come from the session (`cartService.getSessionCart()`) inside the facade, never be loaded by the `cartId` from the path. That keeps the ownership check from the filter.

### Option B: override the OOTB add-entry endpoint (§4)

Use it only if the frontend must send everything in a single call.

---

## 3. Change the Logic Behind an OOTB Endpoint (Bean Override)

**Requirement:** `POST /orders` must block orders above 10,000 for unverified customers.

The controller is fine. Change the **service/strategy**, which also affects the JSP storefront, so the rule is consistent everywhere.

```java
public class MyCommercePlaceOrderStrategy extends DefaultCommercePlaceOrderStrategy
{
    @Override
    public CommerceOrderResult placeOrder(final CommerceCheckoutParameter parameter) throws InvalidCartException
    {
        final CartModel cart = parameter.getCart();
        final CustomerModel customer = (CustomerModel) cart.getUser();
        if (cart.getTotalPrice() > 10000d && !Boolean.TRUE.equals(customer.getVerified()))
        {
            throw new InvalidCartException("Order limit exceeded for unverified customer");
        }
        return super.placeOrder(parameter);
    }
}
```

```xml
<alias name="myCommercePlaceOrderStrategy" alias="commercePlaceOrderStrategy"/>
<bean id="myCommercePlaceOrderStrategy" class="com.my.core.order.MyCommercePlaceOrderStrategy"
      parent="defaultCommercePlaceOrderStrategy"/>
```

`InvalidCartException` is already mapped to a 400 `CartError` by OCC, so the error format is consistent automatically.

### Alias override cheat sheet

| Want to change | Override bean (alias) |
|----------------|----------------------|
| Add-to-cart rules | `commerceAddToCartStrategy`, `commerceCartModificationStrategy` |
| Cart calculation | `commerceCartCalculationStrategy` |
| Cart merge on login | `commerceCartMergingStrategy` |
| Place order | `commercePlaceOrderStrategy` |
| Delivery modes shown | `deliveryService` / `commerceDeliveryModeValidationStrategy` |
| Product data | `productFacade` / converters & populators |
| Registration | `customerFacade` / `customerAccountService` |
| Stock shown | `commerceStockService`, stock level status strategy |

> Always use `parent="default..."` so you inherit the OOTB property injections.

---

## 4. Override an OOTB Endpoint Mapping (`@RequestMappingOverride`)

When you **must** replace an OOTB controller method at the **same URL + HTTP method**, OCC supports a priority-based override. Two Spring handler methods mapped to the same path would normally fail at startup with "Ambiguous mapping".

```java
@Controller
@RequestMapping(value = "/{baseSiteId}/users/{userId}/carts/{cartId}/entries")
public class MyCartEntriesController extends BaseCommerceController
{
    @Secured({ "ROLE_CUSTOMERGROUP", "ROLE_CLIENT", "ROLE_CUSTOMERMANAGERGROUP", "ROLE_TRUSTED_CLIENT" })
    @PostMapping(consumes = { MediaType.APPLICATION_JSON_VALUE, MediaType.APPLICATION_XML_VALUE })
    @RequestMappingOverride(priorityProperty = "myocc.MyCartEntriesController.addCartEntry.priority")
    @ResponseBody
    public CartModificationWsDTO addCartEntry(@PathVariable final String baseSiteId,
                                              @RequestBody final OrderEntryWsDTO entry,
                                              @RequestParam(defaultValue = DEFAULT_FIELD_SET) final String fields)
            throws CommerceCartModificationException
    {
        validate(entry, "entry", addToCartEntryValidator);
        final CartModificationData result = myCartFacade.addToCart(entry.getProduct().getCode(),
                entry.getQuantity(), entry.getGiftMessage());         // custom field now used
        return getDataMapper().map(result, CartModificationWsDTO.class, fields);
    }
}
```

```properties
# project.properties of myocc: higher number wins over OOTB mapping
myocc.MyCartEntriesController.addCartEntry.priority=100
```

> The annotation lives in the web services commons module (`@RequestMappingOverride`); verify the package and attribute names in your version's `webservicescommons` before using it.

**Risks:** after an upgrade, the OOTB method may get new features or security fixes that your override hides. Document every override and re-check it on each upgrade.

---

## 5. Name or Type Mismatch: Field Mappers and Orika Converters

### 5.1 Rename (Data `ecoRating` → WsDTO `ecoScore`)

```xml
<bean parent="fieldMapper">
    <property name="sourceClass" value="de.hybris.platform.commercefacades.product.data.ProductData"/>
    <property name="destClass"   value="de.hybris.platform.commercewebservicescommons.dto.product.ProductWsDTO"/>
    <property name="fieldMapping"><map><entry key="ecoRating" value="ecoScore"/></map></property>
</bean>
```

### 5.2 Type conversion (e.g. internal enum → public string code)

```java
public class LoyaltyTierConverter extends BidirectionalConverter<LoyaltyTier, String>   // ma.glasnost.orika.converter
{
    @Override
    public String convertTo(final LoyaltyTier source, final Type<String> destType, final MappingContext ctx)
    {
        return source == null ? null : source.getCode().toLowerCase();
    }

    @Override
    public LoyaltyTier convertFrom(final String source, final Type<LoyaltyTier> destType, final MappingContext ctx)
    {
        return source == null ? null : LoyaltyTier.valueOf(source.toUpperCase());
    }
}
```

```xml
<!-- the OCC DataMapper collects Orika converter/mapper beans from the web context -->
<bean class="com.my.occ.mapping.LoyaltyTierConverter"/>
```

### 5.3 Complex mapping: a custom mapper

For logic like "WsDTO `fullName` = Data `firstName` + ' ' + `lastName`", register an Orika `CustomMapper<Data, WsDTO>` bean (`mapAtoB` / `mapBtoA`). Use this rarely. Prefer to prepare the value in a **populator**, so the logic stays in the facade layer where it can be tested and reused.

---

## 6. Validation Customisation

### 6.1 New validator for your DTO

See doc 16 §9: implement `org.springframework.validation.Validator` and call `validate(dto, "name", validator)`.

### 6.2 Change OOTB validation (e.g. address rules)

OOTB validators are Spring beans, often **composites** (lists of field validators). Example: postal code mandatory + format for India.

```java
public class IndiaPostalCodeValidator implements Validator
{
    private static final Pattern PIN = Pattern.compile("^[1-9][0-9]{5}$");

    @Override public boolean supports(final Class<?> c) { return AddressWsDTO.class.isAssignableFrom(c); }

    @Override
    public void validate(final Object target, final Errors errors)
    {
        final AddressWsDTO a = (AddressWsDTO) target;
        if (a.getCountry() != null && "IN".equals(a.getCountry().getIsocode())
                && (a.getPostalCode() == null || !PIN.matcher(a.getPostalCode()).matches()))
        {
            errors.rejectValue("postalCode", "address.postcode.invalid", "Invalid PIN code");
        }
    }
}
```

```xml
<bean id="indiaPostalCodeValidator" class="com.my.occ.validators.IndiaPostalCodeValidator"/>

<!-- append to the OOTB composite validator's list (check the exact bean id: e.g. addressValidator / addressDTOValidator) -->
<bean depends-on="addressValidator" parent="listMergeDirective">
    <property name="add" ref="indiaPostalCodeValidator"/>
    <property name="fieldName" value="validators"/>
</bean>
```

### 6.3 Country-specific validation

OCC has country-aware validators: a map of country iso code → validator (e.g. `countryAwareAddressValidator`-style beans). Add your country to the map with a `mapMergeDirective`.

### 6.4 Validation message localisation

Use error codes (`address.postcode.invalid`) with entries in `myocc/resources/localization/myocc-locales_xx.properties`; the error converter resolves the message in the session language.

---

## 7. Error Handling Customisation

### 7.1 Custom business exception → proper HTTP status

```java
public class LoyaltyInsufficientPointsException extends RuntimeException
{
    private final int available;
    public LoyaltyInsufficientPointsException(final int available) { super("Insufficient loyalty points"); this.available = available; }
    public int getAvailable() { return available; }
}
```

**Option A:** a handler in your own base controller (it applies to your controllers only):

```java
public abstract class MyBaseController extends BaseCommerceController
{
    @ResponseStatus(HttpStatus.CONFLICT)
    @ResponseBody
    @ExceptionHandler(LoyaltyInsufficientPointsException.class)
    public ErrorListWsDTO handleInsufficientPoints(final LoyaltyInsufficientPointsException ex)
    {
        final ErrorWsDTO error = new ErrorWsDTO();
        error.setType("LoyaltyError");
        error.setReason("insufficientPoints");
        error.setSubject("points");
        error.setMessage(ex.getMessage() + " (available: " + ex.getAvailable() + ")");
        final ErrorListWsDTO list = new ErrorListWsDTO();
        list.setErrors(List.of(error));
        return list;
    }
}
```

**Option B:** global `@ControllerAdvice` (applies to OOTB controllers too) for exceptions thrown from your overridden services/strategies:

```java
@ControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class MyOccExceptionAdvice { /* same @ExceptionHandler methods */ }
```

**Option C:** register an **error converter** for the exception with the web service error factory (OCC's `webserviceErrorFactory` holds a list of converters). This keeps OCC's standard error building and localisation. Add it with a `listMergeDirective` on the factory's converter list.

### 7.2 Rules

- Keep the OOTB **shape** (`errors[].type/reason/subject/message`). Spartacus parses it.
- 4xx for client and business errors, 5xx only for real failures
- Never return the stack trace, SQL or PKs; log them with the request id

---

## 8. Cross-Cutting Logic: Filters and Interceptors

**Requirements like:** read the `X-Channel` header (app/web/kiosk) into the session; block a country; add a correlation id; audit-log calls.

### 8.1 Custom filter in the OCC commerce filter chain

Runs **before** controllers, after security, alongside the BaseSite/User/Cart filters.

```java
public class ChannelHeaderFilter extends OncePerRequestFilter
{
    private SessionService sessionService;

    @Override
    protected void doFilterInternal(final HttpServletRequest req, final HttpServletResponse res, final FilterChain chain)
            throws ServletException, IOException
    {
        final String channel = Optional.ofNullable(req.getHeader("X-Channel")).orElse("web");
        sessionService.setAttribute("salesChannel", channel);          // later read in services
        chain.doFilter(req, res);
    }
    public void setSessionService(final SessionService s) { this.sessionService = s; }
}
```

```xml
<bean id="channelHeaderFilter" class="com.my.occ.filters.ChannelHeaderFilter">
    <property name="sessionService" ref="sessionService"/>
</bean>

<!-- insert after the base site filter; check the exact list bean name in commercewebservices-web-spring.xml -->
<bean depends-on="commerceWebServicesFilterChainListV2" parent="listMergeDirective">
    <property name="add" ref="channelHeaderFilter"/>
    <property name="afterBeanNames"><list value-type="java.lang.String"><value>baseSiteMatchingFilter</value></list></property>
</bean>
```

**Order matters:** a filter that needs the current site must run **after** `baseSiteMatchingFilter`; one that needs the user must run after `userMatchingFilter`.

Remember **CORS**: browser clients can only send custom headers listed in `corsfilter.commercewebservices.allowedHeaders`.

### 8.2 Spring MVC HandlerInterceptor

Use it when you need the **handler** (controller method) information, e.g. a custom annotation:

```java
public class AuditInterceptor implements HandlerInterceptor
{
    @Override
    public boolean preHandle(final HttpServletRequest req, final HttpServletResponse res, final Object handler)
    {
        if (handler instanceof HandlerMethod hm && hm.hasMethodAnnotation(Audited.class))
        {
            auditService.log(req.getRequestURI(), req.getUserPrincipal());
        }
        return true;
    }
}
```

```xml
<mvc:interceptors>
    <bean class="com.my.occ.interceptors.AuditInterceptor"/>
</mvc:interceptors>
```

| Filter | HandlerInterceptor |
|--------|-------------------|
| Servlet level, any request | Spring MVC only, knows the controller method |
| Can wrap the request/response | Pre/post handle, after completion |
| Session context setup | Annotation-driven logic, auditing, metrics |

---

## 9. Security Customisation

| Need | How |
|------|-----|
| New role for an endpoint | Create user group `xyzgroup` → `@Secured("ROLE_XYZGROUP")` |
| Machine client only | OAuth client with `authorities=ROLE_XYZ`, client_credentials (doc 17 §10) |
| Public endpoint (no token) | No `@Secured` + make sure the security config permits anonymous for that path |
| Customer may only touch their own data | Use `users/current` + session cart/user; never load by the path id yourself |
| Emulation allowed (ASM) | Include `ROLE_CUSTOMERMANAGERGROUP` / `ROLE_TRUSTED_CLIENT` in `@Secured` |
| Feature flag per site | Check `baseSiteService.getCurrentBaseSite()` config and return 404/403 |

Data-level security: if a customer can pass an id (address id, payment id, order code), the **facade must verify ownership** (`customerAccountService.getAddressForCode(customer, id)`), as the OOTB facades do.

---

## 10. Caching a Custom Endpoint

```java
@GetMapping("/{storeId}/offers")
@CacheControl(directive = CacheControlDirective.PUBLIC, maxAge = 300)
@Cacheable(value = "myOffersCache",
           key = "T(de.hybris.platform.commercewebservicescommons.cache.CommerceCacheKeyGenerator).generateKey(false,false,'getOffers',#storeId,#fields)")
@ResponseBody
public OfferListWsDTO getOffers(@PathVariable final String storeId, @RequestParam(defaultValue = DEFAULT_FIELD_SET) final String fields)
```

The key generator's flags control whether the user (first flag) and the site/language/currency context (second flag) go into the key. **User-specific endpoints → include the user, or don't cache at all.** Define the cache region (`myOffersCache`) in the OCC web cache config (EhCache XML / cache manager bean of commercewebservices) with a TTL and size.

---

## 11. Swagger / OpenAPI Customisation

```java
@Tag(name = "Loyalty", description = "Loyalty program operations")
@Operation(operationId = "redeemPoints", summary = "Redeem loyalty points",
           description = "Redeems points for the current customer. Returns 409 if insufficient.")
@ApiResponses({ @ApiResponse(responseCode = "201", description = "Redeemed"),
                @ApiResponse(responseCode = "409", description = "Insufficient points") })
```

| Need | How |
|------|-----|
| Hide an internal endpoint | `@Hidden` (or `@ApiOperation(hidden = true)` with old Swagger 2 annotations) |
| Document fields | `<description>` + `<hints>` in `beans.xml` (generates `@Schema`) |
| API title/version/servers | `commercewebservices.documentation.*` / `*.api.*` properties of your version |
| Disable Swagger in production | Security restriction or property; don't expose the full API surface publicly |

---

## 12. Remove or Disable an OOTB Endpoint

There is no "delete" switch. The options:

1. **Override** the mapping (§4) and return 404 / throw `UnsupportedOperationException` → mapped to an error
2. **Security:** a URL pattern rule in a security config that denies access
3. **API gateway / CDN / WAF** rule (common in CCv2 + API management)
4. Remove the extension providing it if the whole feature is unused (e.g. don't add `b2bocc` to a B2C project)

---

## 13. Frontend Side: Spartacus Consuming Your Custom API

```ts
// app.module.ts: register the endpoint
provideConfig(<OccConfig>{
  backend: {
    occ: {
      endpoints: {
        loyalty: 'users/${userId}/loyalty?fields=DEFAULT',
        product: { details: 'products/${productCode}?fields=DEFAULT,ecoScore,sustainabilityLabel' }  // extra OOTB field
      }
    }
  }
});
```

```ts
// adapter: calls OCC, then normalizes WsDTO → frontend model
@Injectable()
export class OccLoyaltyAdapter implements LoyaltyAdapter {
  constructor(private http: HttpClient, private occEndpoints: OccEndpointsService) {}

  load(userId: string): Observable<Loyalty> {
    const url = this.occEndpoints.buildUrl('loyalty', { urlParams: { userId } });
    return this.http.get<Occ.Loyalty>(url).pipe(this.converter.pipeable(LOYALTY_NORMALIZER));
  }
}
```

**Interview tip:** "Adding a field to the product API" in a Spartacus project = backend (populator + WsDTO + fields) **and** frontend (endpoint `fields` config + model augmentation). Mention both.

---

## 14. Testing Customisations

### 14.1 Populator unit test (JUnit + Mockito)

```java
@UnitTest
public class ProductSustainabilityPopulatorTest
{
    private final ProductSustainabilityPopulator populator = new ProductSustainabilityPopulator();

    @Test
    public void populatesEcoFields()
    {
        final ProductModel model = mock(ProductModel.class);
        when(model.getEcoScore()).thenReturn(87);
        when(model.getSustainabilityLabel()).thenReturn("Recycled");

        final ProductData data = new ProductData();
        populator.populate(model, data);

        assertEquals(Integer.valueOf(87), data.getEcoScore());
        assertEquals("Recycled", data.getSustainabilityLabel());
    }
}
```

### 14.2 Spock test for an OCC endpoint (OCC's own tests use this style)

```groovy
@IntegrationTest
class LoyaltyResourceTest extends AbstractSpockFlowTest {

    def "customer gets own loyalty info"() {
        given: "a logged in customer"
        def customer = registerAndAuthorizeCustomer(restClient, JSON)

        when: "loyalty is requested"
        def response = restClient.get(
                path: getBasePathWithSite() + "/users/${customer.id}/loyalty",
                query: ['fields': 'FULL'],
                contentType: JSON,
                requestContentType: JSON)

        then: "points are returned"
        with(response) {
            status == SC_OK
            data.points != null
            data.tier
        }
    }

    def "anonymous client cannot read loyalty"() {
        given:
        authorizeClient(restClient)

        when:
        def response = restClient.get(path: getBasePathWithSite() + "/users/anonymous/loyalty", contentType: JSON)

        then:
        response.status == SC_FORBIDDEN || response.status == SC_UNAUTHORIZED
    }
}
```

Spock structure: `given` (setup) → `when` (action) → `then` (assertions, every line is an assertion) → optional `where:` data table:

```groovy
def "validator rejects invalid PIN #pin"() {
    expect:
    validate(pin).hasErrors() == invalid

    where:
    pin      || invalid
    "110001" || false
    "012345" || true
    "abc"    || true
}
```

### 14.3 What to test for every customisation

| Customisation | Test |
|---------------|------|
| Populator | Unit (Mockito) |
| Strategy / service override | Unit + integration (`ServicelayerTransactionalTest`) |
| Validator | Unit with a Spock `where:` table |
| Controller / endpoint | Spock / `WsSecuredRequestBuilder`: 200, 400, 401, 403, 404 |
| Field levels | Integration: BASIC excludes, FULL includes |
| Filter | Unit with `MockHttpServletRequest` + integration |

---

## 15. Do's and Don'ts

| ✅ Do | ❌ Don't |
|-------|---------|
| Put all OCC code in your own `yocc`-based extension | Edit `commercewebservices` or keep a template copy |
| Add data through populators and options | Fetch models in controllers |
| Override facades/strategies via alias with `parent=` | Copy-paste OOTB classes |
| Keep the OOTB error format | Invent a new error JSON shape |
| Use `current` + session cart/user | Trust ids from the path for ownership |
| Keep request/response WsDTOs additive (new optional fields) | Rename or remove existing WsDTO fields (breaks apps) |
| Document every `@RequestMappingOverride` | Override OOTB mappings without reason |
| Cache only public data, or key by user | Cache cart/order responses as PUBLIC |
| Write Spock/integration tests for 2xx + 4xx | Test only the happy path |

---

## 16. Interview Q&A: Customisation

**Q1. How would you add a new field to the OCC product response?**
Attribute in `items.xml` → `ProductData` property in `beans.xml` → populator added to `productConverter`/`productConfiguredPopulator` → `ProductWsDTO` property in beans.xml → add it to `fieldSetLevelMapping` (or the client asks via `fields`) → `ant all`. No OOTB files are changed. On Spartacus, also update the `fields` in the endpoint config.

**Q2. The new field I added to the request body is ignored. Why?**
The OOTB controller only passes specific values to the facade (e.g. code and qty). You need a new endpoint or a `@RequestMappingOverride` that reads the field and calls a custom facade method.

**Q3. How do you change the business logic of an OOTB endpoint?**
Don't touch the controller. Override the facade/service/strategy bean with an `<alias>` and `parent="default..."`. The change then applies consistently to OCC and the storefront.

**Q4. How can you override an OOTB OCC controller method at the same URL?**
With `@RequestMappingOverride(priorityProperty=...)` on your method and a higher priority property value. Use it as a last resort, because it hides OOTB changes on upgrade.

**Q5. How do you add logic that must run for every OCC request?**
A custom filter added to the OCC commerce filter chain with a `listMergeDirective`, positioned after `baseSiteMatchingFilter`/`userMatchingFilter` as needed. Use a HandlerInterceptor if you need controller method metadata.

**Q6. How do you return a custom error for a business rule?**
Throw a specific exception and map it with an `@ExceptionHandler` (base controller or `@ControllerAdvice`), or with an error converter registered to the web service error factory. Return `ErrorListWsDTO` with an appropriate 4xx status.

**Q7. Data has `ecoRating`, but the API must expose `ecoScore`. How?**
A `fieldMapper` bean mapping `ecoRating` → `ecoScore`, or an Orika custom converter for type changes.

**Q8. How do you add a validation rule to OOTB address creation?**
A new Spring `Validator`, appended to the OOTB composite validator's list with a `listMergeDirective`, or added per country to the country-aware validator map.

**Q9. How do you make sure customisations survive upgrades?**
Use extension points only (beans.xml merging, populators, aliases, merge directives, `yocc` extensions), keep overrides minimal and documented, and keep Spock/integration tests that run on every upgrade.

**Q10. How do you test a custom OCC endpoint?**
Unit tests for populators/validators/facades (Mockito), plus endpoint tests with Spock (`AbstractSpockFlowTest`) or `WsSecuredRequestBuilder` covering 200/400/401/403/404 and field levels.

---

## 17. Summary

| Customisation | Mechanism |
|---------------|-----------|
| New response field | items.xml → Data → populator (`modifyPopulatorList` / configurable populator) → WsDTO → field level |
| New request field | Request WsDTO + new endpoint (or override) + facade |
| Logic change | `<alias>` override of facade/service/strategy |
| Same-URL override | `@RequestMappingOverride` + priority property |
| Name/type mapping | `fieldMapper`, Orika `BidirectionalConverter` / `CustomMapper` |
| Validation | `Validator` + `listMergeDirective` / `mapMergeDirective` |
| Errors | Exception + `@ExceptionHandler` / `@ControllerAdvice` / error converter |
| Per-request logic | Filter in the OCC filter chain / `HandlerInterceptor` |
| Security | User group → `ROLE_*` + `@Secured`; ownership in the facade |
| Caching | `@Cacheable` region + key generator + `@CacheControl` |
| Docs | `@Tag`, `@Operation`, `@Hidden`, beans.xml descriptions |
| Frontend | Spartacus `OccConfig` endpoints + adapter/normalizer |
| Tests | Mockito + Spock / WsSecuredRequestBuilder |

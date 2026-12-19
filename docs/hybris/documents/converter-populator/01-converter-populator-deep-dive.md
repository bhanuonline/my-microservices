# Converters and Populators — Deep Dive

## 1. Why DTOs at all?

| Layer | Object | Why |
|---|---|---|
| Service | `ProductModel` | Connected to the DB, lazy loading, has all attributes, and can be saved by mistake |
| Facade | `ProductData` (POJO) | Only what the UI needs, safe, serialisable, no DB session needed |
| OCC | `ProductWsDTO` | Public API contract, versioned, shaped by the `fields` parameter |

The facade is the boundary: **Models in, Data out.** Converters and populators do that mapping.

## 2. DTOs come from `*-beans.xml`

```xml
<!-- commercefacades-beans.xml (OOTB) -->
<bean class="de.hybris.platform.commercefacades.product.data.ProductData">
    <property name="code" type="String"/>
    <property name="name" type="String"/>
    <property name="price" type="de.hybris.platform.commercefacades.product.data.PriceData"/>
</bean>

<!-- myfacades-beans.xml (yours) — merged into the same class at build time -->
<bean class="de.hybris.platform.commercefacades.product.data.ProductData">
    <property name="loyaltyPoints" type="java.lang.Integer"/>
</bean>
```

After `ant build`, `ProductData` has a `getLoyaltyPoints()` / `setLoyaltyPoints()`.

## 3. The interfaces

```java
public interface Populator<SOURCE, TARGET> {
    void populate(SOURCE source, TARGET target) throws ConversionException;
}

public interface Converter<SOURCE, TARGET> extends ... {
    TARGET convert(SOURCE source) throws ConversionException;              // creates a new target
    TARGET convert(SOURCE source, TARGET prototype) throws ConversionException; // fills an existing one
}
```

`AbstractPopulatingConverter` is the usual implementation:

```java
// simplified
public class AbstractPopulatingConverter<S, T> implements Converter<S, T> {
    private Class<T> targetClass;
    private List<Populator<S, T>> populators;

    public T convert(S source) {
        T target = createFromClass();          // new ProductData()
        return convert(source, target);
    }

    public T convert(S source, T target) {
        for (Populator<S, T> p : populators) {
            p.populate(source, target);        // each populator fills its part
        }
        return target;
    }
}
```

So **a converter = "new target" + "loop over populators."** It holds no business logic of its own.

## 4. Spring wiring

```xml
<alias name="defaultProductConverter" alias="productConverter"/>
<bean id="defaultProductConverter" parent="abstractPopulatingConverter">
    <property name="targetClass" value="de.hybris.platform.commercefacades.product.data.ProductData"/>
    <property name="populators">
        <list>
            <ref bean="productBasicPopulator"/>
            <ref bean="productPrimaryImagePopulator"/>
            <ref bean="productUrlPopulator"/>
            <ref bean="productPricePopulator"/>
        </list>
    </property>
</bean>
```

- `parent="abstractPopulatingConverter"` sets the class.
- Older code uses `class="...AbstractPopulatingConverter"` plus a `lookup-method` for `createTarget`. Both work; `targetClass` is the modern way.

## 5. Write a populator

```java
public class LoyaltyProductPopulator implements Populator<ProductModel, ProductData> {

    private LoyaltyService loyaltyService;

    @Override
    public void populate(ProductModel source, ProductData target) throws ConversionException {
        Assert.notNull(source, "Parameter source cannot be null.");
        Assert.notNull(target, "Parameter target cannot be null.");

        target.setLoyaltyPoints(loyaltyService.getPointsForProduct(source));
    }

    public void setLoyaltyService(LoyaltyService loyaltyService) {
        this.loyaltyService = loyaltyService;
    }
}
```

Rules:
- **Copy only.** No saving models and no heavy business logic in a populator.
- One populator = one **group of related fields** (stock, price, images, …).
- Stateless singleton, so no fields that change per call.
- Null-check optional source values (`source.getUnit() != null`).

## 6. Add it to the OOTB converter — don't override the converter

```xml
<bean id="loyaltyProductPopulator" class="com.my.facades.populators.LoyaltyProductPopulator">
    <property name="loyaltyService" ref="loyaltyService"/>
</bean>

<bean parent="modifyPopulatorList">
    <property name="list" ref="productConverter"/>
    <property name="add"  ref="loyaltyProductPopulator"/>
</bean>
```

- `modifyPopulatorList` also supports `remove` (to drop an OOTB populator).
- Redefining `productConverter` with a full copy of its list is the wrong way: you miss OOTB changes on upgrade, and other extensions that add populators get lost.

## 7. Using converters

```java
public class DefaultLoyaltyFacade implements LoyaltyFacade {

    private Converter<ProductModel, ProductData> productConverter;

    public ProductData getProduct(String code) {
        ProductModel model = productService.getProductForCode(code);
        return productConverter.convert(model);
    }

    public List<ProductData> getProducts(List<ProductModel> models) {
        return Converters.convertAll(models, productConverter);
        // or: productConverter.convertAll(models)
    }
}
```

`convert(source, existingTarget)` is useful to run a second converter on the same DTO.

## 8. Configurable populators (ProductOption)

Product conversion is expensive, so the product facade lets you **choose which parts to fill**:

```java
productFacade.getProductForCodeAndOptions(code,
    Arrays.asList(ProductOption.BASIC, ProductOption.PRICE, ProductOption.GALLERY, ProductOption.STOCK));
```

```
getProductForCodeAndOptions
  → productConverter.convert(model)                       // always: basic populators
  → productConfiguredPopulator.populate(model, data, options)
        map: BASIC   → productBasicPopulatorList
             PRICE   → productPricePopulatorList
             GALLERY → productGalleryPopulatorList
             STOCK   → productStockPopulatorList
             ...       (only the requested keys run)
```

Add your populator under an option:

```xml
<bean parent="configurablePopulatorModification">
    <property name="target"  ref="productConfiguredPopulator"/>
    <property name="keyType" value="de.hybris.platform.commercefacades.product.ProductOption"/>
    <property name="key"     value="PROMOTIONS"/>
    <property name="add"     ref="loyaltyProductPopulator"/>
</bean>
```

To add a new option, extend the `ProductOption` enum in `*-beans.xml` (`<enum class="...ProductOption"><value>LOYALTY</value></enum>`), register your populator under `LOYALTY`, and pass it from the controller only where it's needed.

**When to choose which:**
- Field needed everywhere (PLP, PDP, cart) → `modifyPopulatorList` on `productConverter`.
- Field that is expensive and needed only on some pages → configurable populator + `ProductOption`.

### 8a. Modifiable populator list vs configurable populator

**Modifiable populator list (`modifyPopulatorList`):** a converter holds a **fixed list** of populators. `modifyPopulatorList` lets you `add` or `remove` a populator in that list from your own extension, without overriding the converter. Your populator runs **every time** the converter runs.

**Configurable populator (`productConfiguredPopulator`):** a **map of option → populators**. The caller passes `ProductOption`s at runtime, and only the populators for those options run. Register yours with `configurablePopulatorModification`.

```
productFacade.getProductForCodeAndOptions(code, [BASIC, PRICE, STOCK])
    │
    ├─▶ productConverter.convert(model)            ← fixed list (changed with modifyPopulatorList)
    │       always runs all its populators
    │
    └─▶ productConfiguredPopulator.populate(model, data, options)
            BASIC   → ✔ runs
            PRICE   → ✔ runs
            STOCK   → ✔ runs
            GALLERY → ✘ skipped (not requested)    ← map (changed with configurablePopulatorModification)
```

| | Modifiable list | Configurable populator |
|---|---|---|
| What it changes | A converter's populator **list** | An **option → populators map** |
| Who decides what runs | Spring config (fixed) | The **caller** at runtime (options) |
| When your populator runs | Always | Only when its option is requested |
| Spring bean | `modifyPopulatorList` (`list`, `add`/`remove`) | `configurablePopulatorModification` (`target`, `keyType`, `key`, `add`/`remove`) |
| Use for | Cheap fields needed everywhere | Expensive or page-specific fields (stock, gallery, reviews, delivery date) |
| Typical target | `productConverter`, `customerConverter`, `orderConverter`, `addressConverter` | `productConfiguredPopulator` |
| Performance | Runs on listings too, so it can slow them down | Pay only where it's needed |

> **Interview one-liner:** "A modifiable list adds or removes a populator in a converter's fixed list, so it always runs. A configurable populator groups populators by `ProductOption`, and the facade caller chooses which groups run. That's how the PDP loads price, stock and gallery while other pages load only the basics."

## 9. Reverse populators (Data → Model)

Used when a form or API sends data to save:

```java
public class AddressReversePopulator implements Populator<AddressData, AddressModel> {
    public void populate(AddressData source, AddressModel target) {
        target.setFirstname(source.getFirstName());
        target.setLine1(source.getLine1());
        target.setCountry(commonI18NService.getCountry(source.getCountry().getIsocode()));
        ...
    }
}
```

```java
AddressModel address = modelService.create(AddressModel.class);
addressReversePopulator.populate(addressData, address);
modelService.save(address);   // saving happens in the facade/service, never in the populator
```

## 10. OCC: Data → WsDTO through DataMapper

OCC **does not** use converters for the WsDTO step. It uses **DataMapper (Orika)**:

```java
@GetMapping("/{productCode}")
public ProductWsDTO getProduct(@PathVariable String productCode,
                               @RequestParam(defaultValue = "DEFAULT") String fields) {
    ProductData data = productFacade.getProductForCodeAndOptions(productCode, OPTIONS);
    return getDataMapper().map(data, ProductWsDTO.class, fields);
}
```

- Fields with the same name are copied automatically.
- To expose a new field: add it to `ProductWsDTO` in `*-beans.xml`, then add it to the field level.

```xml
<bean parent="fieldSetLevelMapping">
    <property name="dtoClass" value="de.hybris.platform.commercewebservicescommons.dto.product.ProductWsDTO"/>
    <property name="levelMapping">
        <map>
            <entry key="DEFAULT" value="code,name,price,loyaltyPoints"/>
            <entry key="FULL"    value="code,name,price,loyaltyPoints,description"/>
        </map>
    </property>
</bean>
```

- Use custom Orika mappers or converters only when the names or shape differ.

## 11. Hands-on: "show loyalty points on the PDP and in OCC"

1. **beans.xml:** `ProductData.loyaltyPoints` and `ProductWsDTO.loyaltyPoints`.
2. **Populator:** `LoyaltyProductPopulator` (section 5).
3. **Spring:** a populator bean, plus `modifyPopulatorList` on `productConverter`, or `configurablePopulatorModification` under an option.
4. **Storefront:** JSP `${product.loyaltyPoints}`, or Spartacus reads `product.loyaltyPoints`.
5. **OCC:** add `loyaltyPoints` to the `fieldSetLevelMapping` for DEFAULT/FULL.
6. `ant all`, restart, and test: HAC Groovy `productFacade.getProductForCodeAndOptions("123", [ProductOption.BASIC])`, then `/occ/v2/{site}/products/123?fields=FULL`.

## 12. Override vs extend

| Need | Technique |
|---|---|
| Add a field | New populator + `modifyPopulatorList` |
| Change how an OOTB field is filled | Extend the OOTB populator, override `populate` (call `super`), redefine its **alias** |
| Remove an OOTB populator | `modifyPopulatorList` with `remove` |
| Totally different DTO for a new page | New converter bean with `parent="abstractPopulatingConverter"` |
| Same populator in many converters | Add it to each through `modifyPopulatorList` (populators are reusable) |

Example: change the product URL logic.

```xml
<alias name="customProductUrlPopulator" alias="productUrlPopulator"/>
<bean id="customProductUrlPopulator" class="com.my.facades.populators.CustomProductUrlPopulator"
      parent="defaultProductUrlPopulator"/>
```

This works only if the converter's list uses the **alias** (`productUrlPopulator`). Some OOTB lists reference the `default...` id directly; in that case, `remove` the old one and `add` yours.

## 13. Performance

- A converter on a **list of 48 products** runs every populator 48 times. One slow DB or remote call in a populator becomes 48 calls.
- Each `source.getX()` on a model can be a **lazy DB load**, causing N+1 queries. Watch collection attributes (variants, media, categories).
- PLPs and search results use `SearchResult*` converters from Solr documents, **not** `productConverter` on models, for speed. Don't call the full product converter in PLP code.
- Use `ProductOption` to load stock, gallery, reviews and so on only where they are shown.
- Cache expensive lookups (region cache or your own cache) and avoid remote calls in populators.

## 14. Unit test a populator

```java
@UnitTest
@RunWith(MockitoJUnitRunner.class)
public class LoyaltyProductPopulatorTest {

    @InjectMocks private LoyaltyProductPopulator populator;
    @Mock private LoyaltyService loyaltyService;
    @Mock private ProductModel product;

    @Test
    public void shouldPopulateLoyaltyPoints() {
        when(loyaltyService.getPointsForProduct(product)).thenReturn(50);
        ProductData data = new ProductData();

        populator.populate(product, data);

        assertEquals(Integer.valueOf(50), data.getLoyaltyPoints());
    }

    @Test(expected = IllegalArgumentException.class)
    public void shouldFailOnNullSource() {
        populator.populate(null, new ProductData());
    }
}
```

No Spring context or DB is needed. Populators are easy to test, which is another reason to keep them small.

## 15. Common mistakes

| Mistake | Symptom or problem |
|---|---|
| New field in `beans.xml` but populator not registered | Field is always `null` |
| Populator added to `productConverter`, but the page uses options | Field is null on the PDP; register it under the right `ProductOption` |
| Field missing in OCC | Not added to `ProductWsDTO` or to the `fieldSetLevelMapping` |
| Redefining the whole converter list | OOTB/other extension populators lost after upgrade |
| `modelService.save()` inside a populator | Side effects on read, slow pages, unexpected data changes |
| Remote or DB-heavy call in a populator | Slow PLP/cart because of N+1 |
| Returning a Model from a facade | Lazy loading in the JSP, layers tightly coupled |
| Stateful field in a populator | Data leaks between requests (singleton) |

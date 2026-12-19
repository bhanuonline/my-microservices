# Bean Override — Deep Dive

## 1. Spring rules Hybris builds on

- A bean has an **id** and can have one or more **aliases**.
- If two definitions use the same id or alias, **the last one loaded wins**. Spring does not complain (Hybris allows bean definition overriding).
- `parent="otherBean"` copies the class and all properties of the other bean. You then change only what you need.
- `ref="x"` injects whatever bean the name `x` points to **at the end of loading**.

## 2. The Hybris alias pattern

Almost every OOTB bean is defined like this:

```xml
<alias name="defaultProductFacade" alias="productFacade"/>
<bean id="defaultProductFacade"
      class="de.hybris.platform.commercefacades.product.impl.DefaultProductFacade">
    <property name="productService" ref="productService"/>
    <property name="productConverter" ref="productConverter"/>
</bean>
```

- `defaultProductFacade` is the **real implementation** (the id).
- `productFacade` is the **public name** (the alias). Other beans always inject the alias.
- Because everyone uses the alias, you can point it at a different bean without touching the other beans.

> Rule: **override the alias, never the `default...` id.** If you redefine the id `defaultProductFacade`, any other bean that uses `parent="defaultProductFacade"` also changes, which is risky.

## 3. Application contexts — where does the bean live?

| Context | Defined in | Examples |
|---|---|---|
| Core (global) | `<ext>-spring.xml` via `<ext>.global-context` | Rarely used; shared by all tenants |
| Core (tenant) | `<ext>-spring.xml` via `<ext>.application-context` | Services, DAOs, facades, converters, populators, interceptors |
| Web | `web/webroot/WEB-INF/config/*-spring.xml`, `*-web-spring.xml` | Controllers, web interceptors, filters, CMS component renderers, OCC mappers |

- The web context is a **child** of the core context. Web beans can see core beans, but core beans cannot see web beans.
- So you **cannot override a web bean from core spring.xml.** It has to be in the web context of that web app.

## 4. Extension load order

Spring files load in **extension dependency order**. Your extension must load **after** the extension that defines the original bean.

`myfacades/extensioninfo.xml`:

```xml
<extensioninfo>
    <extension name="myfacades" ...>
        <requires-extension name="commercefacades"/>
        <requires-extension name="mycore"/>
    </extension>
</extensioninfo>
```

If you forget `requires-extension`, the order is random-ish (alphabetical among unrelated extensions). Your override may work on your laptop and fail on the server.

## 5. Register your spring file

`myfacades/project.properties`:

```properties
myfacades.application-context=myfacades-spring.xml
```

`myfacades-spring.xml` sits in `resources/`. Extensions generated with `ant extgen` already have this line.

## 6. Full override (most common)

**Step 1 — Java:** extend the default class.

```java
public class CustomProductFacade extends DefaultProductFacade {

    private LoyaltyService loyaltyService;

    @Override
    public ProductData getProductForCodeAndOptions(String code, Collection<ProductOption> options) {
        ProductData data = super.getProductForCodeAndOptions(code, options);
        data.setLoyaltyPoints(loyaltyService.getPointsForProduct(code));
        return data;
    }

    public void setLoyaltyService(LoyaltyService loyaltyService) {
        this.loyaltyService = loyaltyService;
    }
}
```

**Step 2 — Spring:** point the alias at your bean.

```xml
<alias name="customProductFacade" alias="productFacade"/>
<bean id="customProductFacade"
      class="com.my.facades.product.impl.CustomProductFacade"
      parent="defaultProductFacade">
    <property name="loyaltyService" ref="loyaltyService"/>
</bean>
```

- `parent="defaultProductFacade"` gives you all existing properties, so you don't have to copy them.
- Any controller that injects `productFacade` now gets `CustomProductFacade`.

## 7. Partial override — change one property only

No new Java class is needed:

```xml
<alias name="customCartFacade" alias="cartFacade"/>
<bean id="customCartFacade" parent="defaultCartFacade">
    <property name="cartService" ref="customCartService"/>
</bean>
```

## 8. Lists and maps — add, don't replace

Replacing a whole converter just to add one populator is bad: you would copy the full list, and future upgrades would not reach you. Use merge directives instead.

**Add a populator to a converter:**

```xml
<bean id="loyaltyProductPopulator" class="com.my.facades.populators.LoyaltyProductPopulator"/>

<bean parent="modifyPopulatorList">
    <property name="list" ref="productConverter"/>
    <property name="add" ref="loyaltyProductPopulator"/>
</bean>
```

`modifyPopulatorList` also supports `remove`.

**Generic list merge (any bean with a list property):**

```xml
<bean id="myStrategyMerge" depends-on="commerceAddToCartStrategy" parent="listMergeDirective">
    <property name="add" ref="myAddToCartMethodHook"/>
    <property name="listPropertyDescriptor" value="commerceAddToCartMethodHooks"/>
    <property name="beforeBeanNames">
        <list><value>someOtherHook</value></list>
    </property>
</bean>
```

**Map merge:**

```xml
<bean depends-on="someMapBean" parent="mapMergeDirective">
    <property name="key" value="MY_KEY"/>
    <property name="value" ref="myHandler"/>
    <property name="fieldName" value="handlers"/>
</bean>
```

- `depends-on` names the target bean.
- `listPropertyDescriptor` / `fieldName` is the property on that bean.
- `beforeBeanNames` / `afterBeanNames` control the position.

## 9. Web context beans (storefront and addons)

Options, from simplest to cleanest:

1. **Your own storefront** (generated from a template): edit `mystorefront/web/webroot/WEB-INF/config/spring-mvc-config.xml` or add a new file and import it.
2. **An addon:** put beans in `myaddon/resources/myaddon/web/spring/myaddon-web-spring.xml`. They are loaded into the storefront web context when the addon is installed.
3. **Property-based:** add extra web spring files to a web app.

```properties
mystorefront.additionalWebSpringConfigs.myext=classpath:/myext/web/spring/myext-web-spring.xml
```

Overriding a controller:

```xml
<alias name="customProductPageController" alias="productPageController"/>
<bean id="customProductPageController" class="com.my.storefront.controllers.CustomProductPageController"
      parent="defaultProductPageController"/>
```

> Annotated controllers (`@Controller` + component scan) with the same `@RequestMapping` cause "ambiguous mapping" errors. Exclude the original from the component scan, or use a different URL.

## 10. OCC (commercewebservices)

- OCC web beans live in the `commercewebservices` web context. Override them through your OCC extension's `*-web-spring.xml`, which `commercewebservices` loads.
- To override an OCC endpoint without copying the controller, use `@RequestMappingOverride` in your own controller.
- To add WsDTO fields, use the `fieldSetLevelMapping` beans and `beans.xml` (see phase4 doc 16a).

## 11. DTO beans (`*-beans.xml`) — not Spring beans

Data and WsDTO classes are **generated** from `*-beans.xml`. To add a field, redeclare the same class in your extension:

```xml
<!-- myfacades-beans.xml -->
<bean class="de.hybris.platform.commercefacades.product.data.ProductData">
    <property name="loyaltyPoints" type="java.lang.Integer"/>
</bean>
```

At `ant build` all declarations are merged into one `ProductData` class. You don't override it; you **extend** it.

Similarly, item types are extended in `items.xml` with `autocreate="false" generate="false"` on an existing type.

## 12. Debugging — is my override active?

- **HAC → Console → Scripting (Groovy):**

  ```groovy
  spring.getBean("productFacade").getClass().name
  ```

  It should print your class. With a proxy, check `AopUtils.getTargetClass(...)`.
- **HAC → Platform → Configuration:** check that `myfacades.application-context` is set.
- **Startup log:** search for `Overriding bean definition for bean 'productFacade'`.
- **localextensions.xml:** check that your extension is actually listed.

## 13. Best practices

| Do | Don't |
|---|---|
| Override the **alias** | Redefine the `default...` id |
| Use `parent="defaultX"` | Copy every property by hand |
| Extend `DefaultX` and call `super` | Copy-paste the whole OOTB class |
| Use `modifyPopulatorList` / merge directives for lists | Redefine the whole list |
| Add `requires-extension` | Depend on alphabetical luck |
| Put web beans in the web context | Put controllers in core spring.xml |
| Keep the override in the lowest suitable layer (core/facades) | Override in many places for one change |
| Check the override in the HAC Groovy console | Assume it worked |

## 14. Common mistakes, and what you see

| Mistake | Symptom |
|---|---|
| No `requires-extension` | Override works locally, OOTB bean is used on the server |
| Spring file not registered in `project.properties` | Your bean doesn't exist at all |
| Overrode the id instead of the alias | Other beans that use `parent=` change unexpectedly |
| Forgot `parent=` | NullPointerException: OOTB properties were not injected |
| Web bean defined in core | No effect; the web context still has the old bean |
| Two extensions override the same alias | Only the last one loaded wins; the other's logic is lost. Chain them with `parent=` |
| Same `@RequestMapping` in two controllers | `Ambiguous mapping` error at startup |

# Bean Override — Interview Scenarios

## 30-second answer

> "In SAP Commerce, OOTB beans are defined as an alias that points to a default implementation, like `productFacade` → `defaultProductFacade`. To override, I create a custom extension that declares `requires-extension` on the original, so it loads later. In my `-spring.xml` I redefine the same alias to point to my bean, usually with `parent="defaultProductFacade"` so I keep all existing properties. My class extends the default one and overrides only the methods I need. To add a populator or strategy to a list, I don't override the bean; I use `modifyPopulatorList` or `listMergeDirective`. Web beans like controllers are overridden in the storefront's web context, and DTOs are extended by redeclaring them in `beans.xml`."

## 2-minute project story

> "In my project the business wanted loyalty points on the product detail page and in the OCC product API. First I added a `loyaltyPoints` attribute to `ProductData` by redeclaring the class in `myfacades-beans.xml`. Then, instead of overriding the whole `productConverter`, I wrote a `LoyaltyProductPopulator` and added it with `modifyPopulatorList`, so the OOTB populators stayed untouched and upgrade-safe. Later we also needed to block some products for B2B customers, which meant changing the facade logic. I extended `DefaultProductFacade` as `CustomProductFacade`, called `super` and added the check, then redefined the `productFacade` alias with `parent="defaultProductFacade"`. On the test server the change did not work, although it worked locally. The cause was that `myfacades` had no `requires-extension` on `commercefacades`, so it loaded first and the OOTB alias won. After I added the dependency, I confirmed the override in the HAC Groovy console with `spring.getBean('productFacade').getClass()`."

---

## Scenario questions

**Q1. You need to change how the cart total is calculated. How?**
Find the bean, `calculationService` (`DefaultCalculationService`). Extend it, override the method (for example `calculateTotals`), and in your core extension's spring.xml do `<alias name="customCalculationService" alias="calculationService"/>` with `parent="defaultCalculationService"`. Make the core extension depend on the platform extension that defines it, and check it in the HAC.

**Q2. Your override works locally but not on the server. Why?**
Most likely load order: the custom extension doesn't have `requires-extension` on the extension that defines the original, so the OOTB definition loads last and wins. Other causes: the spring file isn't registered in `project.properties`, the extension isn't in `localextensions.xml` on the server, or a different extension overrides the same alias later.

**Q3. You only want to add one field to the product response. Do you override `productConverter`?**
No. Add the field to `ProductData` in `beans.xml`, write a populator, and add it with `modifyPopulatorList`. Overriding the converter means copying its full populator list, which breaks on upgrades.

**Q4. Two of your extensions both need to customise `productFacade`. What happens?**
Only the last-loaded alias wins, so one extension's logic is lost. Fix: make extension B depend on A, and define B's bean with `parent="customProductFacadeA"` (and B's class extends A's class). That makes a chain. Better: merge the logic into one override.

**Q5. You want to override a storefront controller. Can you put it in core spring.xml?**
No. Controllers live in the web application context, which is a child of the core context. Put the bean in the storefront's `WEB-INF/config` spring file, an addon's `*-web-spring.xml`, or through `<storefront>.additionalWebSpringConfigs`. With annotated controllers, watch out for ambiguous `@RequestMapping`.

**Q6. Why does Hybris use aliases instead of just ids?**
So that consumers depend on a stable public name (`productFacade`) while the implementation (`defaultProductFacade`) can be swapped. You can override the alias and still use the default bean as a `parent` to inherit from it.

**Q7. What is the danger of redefining `defaultProductFacade` (the id) directly?**
Any other bean declared with `parent="defaultProductFacade"` (yours or OOTB) also picks up your change, and you lose the clean original to inherit from. It's harder to debug and to upgrade.

**Q8. How do you add a new add-to-cart hook without overriding the strategy?**
Use `listMergeDirective` on `commerceAddToCartStrategy` with `listPropertyDescriptor="commerceAddToCartMethodHooks"`, and add your hook bean. Use `beforeBeanNames` / `afterBeanNames` if order matters.

**Q9. How do you prove which implementation is running?**
In the HAC Groovy console: `spring.getBean("productFacade").getClass()`. Also look in the startup log for "Overriding bean definition", or use HAC → Platform → Configuration to check the `application-context` property.

**Q10. You overrode a bean but get a NullPointerException in OOTB code. Why?**
You probably forgot `parent="defaultX"`, so the OOTB properties (services, converters) were never injected into your bean.

**Q11. How do you add a field to an existing item type? Is that a bean override?**
No, that's a type system change. In `items.xml`, declare `<itemtype code="Product" autocreate="false" generate="false">` with your attribute, then run update system. For DTOs, redeclare the class in `beans.xml`.

**Q12. Can you override a bean through `local.properties`?**
Not the bean itself. You can only change values that the bean reads, through `${property}` placeholders or `ConfigurationService`. Use this for environment-specific values.

---

## Rapid-fire follow-ups

| Question | Short answer |
|---|---|
| What do you override, the id or the alias? | The alias |
| How do you keep OOTB properties? | `parent="defaultX"` |
| Which definition wins? | The last one loaded |
| What controls load order? | `requires-extension` in `extensioninfo.xml` |
| Where is the spring file registered? | `<ext>.application-context` in `project.properties` |
| Add a populator? | `modifyPopulatorList` (`list` + `add`) |
| Add to any list property? | `listMergeDirective` + `listPropertyDescriptor` |
| Add to a map? | `mapMergeDirective` |
| Control list position? | `beforeBeanNames` / `afterBeanNames` |
| Where do controllers live? | Web application context |
| Can core beans see web beans? | No; the web context is a child of core |
| Override a web bean from an addon? | `resources/<addon>/web/spring/<addon>-web-spring.xml` |
| Extra web spring file through a property? | `<webapp>.additionalWebSpringConfigs.<key>=classpath:/...` |
| Override an OCC endpoint? | Custom controller with `@RequestMappingOverride` |
| Add a field to `ProductData`? | Redeclare it in your `*-beans.xml`; it's merged at build time |
| Add an attribute to `Product`? | `items.xml`, `autocreate="false" generate="false"` |
| Check the active bean? | HAC Groovy: `spring.getBean("x").getClass()` |
| Override works locally but not on the server? | Check `requires-extension`, `localextensions.xml` and the registered spring file |
| NPE after the override? | Missing `parent=` |
| Two overrides of the same alias? | The last one wins; chain them with `parent=` |

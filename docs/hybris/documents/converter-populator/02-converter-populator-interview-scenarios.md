# Converters and Populators — Interview Scenarios

## 30-second answer

> "Facades never expose Models. They return DTOs like ProductData, which are generated from `beans.xml`. A converter creates the DTO and runs a list of populators. A populator copies one group of fields from the source to the target. Converters are usually `AbstractPopulatingConverter` beans with a `targetClass` and a `populators` list. To add a field, I add it to the DTO in my `beans.xml`, write a populator, and add it to the OOTB converter with `modifyPopulatorList`, so I don't override the converter. For products, which are expensive, there are configurable populators keyed by `ProductOption`, so each page loads only what it needs. In OCC, the Data object is mapped to WsDTO by the DataMapper, and I expose new fields through `fieldSetLevelMapping`."

## 2-minute project story

> "The business wanted 'estimated delivery date' on the PDP, the cart and the OCC product API for our Spartacus app. I added `estimatedDeliveryDate` to `ProductData` and `ProductWsDTO` in our `beans.xml`. I wrote an `EstimatedDeliveryPopulator` that calls our delivery service using the product's warehouse and the current base store. The calculation called the warehouse system, so I didn't add it to the main `productConverter`, which also runs on listing pages. Instead I created a new `ProductOption.DELIVERY` and registered the populator with `configurablePopulatorModification`, then passed that option only from the PDP controller and the OCC product endpoint. For OCC I added the field to the DEFAULT and FULL levels in `fieldSetLevelMapping`. During testing the cart page was slow, because someone had also added the populator to the order-entry converter, which runs for each cart entry. We moved the call into a cached service and fetched estimates for all entries in one call. I covered the populator with a Mockito unit test."

---

## Scenario questions

**Q1. How do you add a new attribute to the product detail page?**
Add the attribute to `ProductModel` in `items.xml` if it's new data (`autocreate="false" generate="false"` on Product). Then add the field to `ProductData` in `beans.xml`, write a populator, and register it with `modifyPopulatorList` on `productConverter`, or under a `ProductOption`. Finally, show it in the JSP/Spartacus and, for OCC, add it to `ProductWsDTO` and the field mapping.

**Q2. Difference between a converter and a populator?**
A converter creates the target object and calls its populators, so it controls the conversion. A populator fills specific fields of an existing target, so it does the actual copying. Populators are reusable in many converters and easy to unit test.

**Q3. Why not put all mapping logic in one converter class?**
One big class is hard to extend: every change would need an override of the whole thing, and other extensions couldn't add to it. Small populators can be added, removed or replaced one at a time through Spring, which is upgrade-safe.

**Q4. You added a populator but the field is still null on the PDP. Why?**
- The PDP controller calls `getProductForCodeAndOptions` with options, and your populator is registered in a different place (the converter vs the configured populator).
- Or the populator isn't registered at all: the spring file isn't loaded, or `modifyPopulatorList` points at the wrong list.
- Or a later extension overrides the converter.

Check it in HAC Groovy by calling the facade.

**Q5. The field shows on the storefront but not in OCC. Why?**
It's missing from `ProductWsDTO` in `beans.xml`, or from the `fieldSetLevelMapping` for the requested level. Or the `fields` parameter in the request doesn't include it.

**Q6. How do you change the logic of an OOTB populator?**
Extend it, override `populate` (call `super`, then change the field), and redefine its alias with `parent="defaultXPopulator"`. If the converter list references the `default` id directly, use `modifyPopulatorList` to `remove` the OOTB one and `add` yours.

**Q7. The PLP became slow after your change. What do you check?**
Whether your populator runs for every product in the list: the converter used for search results, or the order-entry converter. Look for DB or remote calls and lazy-loaded collections (N+1). Fix it by moving the field to a `ProductOption` that only the PDP uses, by caching, or by batch-loading. Remember that PLPs convert Solr results, so the data should come from the index if possible.

**Q8. What's a reverse populator?**
A populator that copies Data → Model, for example `AddressReversePopulator` or a customer registration form. It only sets fields. The facade or service creates the model and calls `modelService.save()`.

**Q9. Can a populator save a model?**
It shouldn't. Conversion happens on reads, often many times per request, so saving there causes side effects, performance problems and hard-to-find bugs. Saving belongs in services.

**Q10. How does OCC convert ProductData to ProductWsDTO?**
With the DataMapper (Orika). Same-named fields are copied automatically, filtered by the `fields` parameter (BASIC/DEFAULT/FULL or an explicit list) through `fieldSetLevelMapping`. Custom Orika mappers or converters are used only when the names or structure differ.

**Q11. How do you create a converter for a brand-new DTO?**
Define the DTO in `beans.xml`, write populators, and declare `<bean id="defaultLoyaltyAccountConverter" parent="abstractPopulatingConverter">` with `targetClass` and a `populators` list, plus an alias `loyaltyAccountConverter`. Inject it into the facade as `Converter<LoyaltyAccountModel, LoyaltyAccountData>`.

**Q12. How do you test a populator?**
Write a plain JUnit + Mockito test: mock the source model and services, create a new DTO, call `populate`, and assert the fields. No Spring context or DB is needed.

---

## Rapid-fire follow-ups

| Question | Short answer |
|---|---|
| Converter method? | `convert(source)` / `convert(source, target)` |
| Populator method? | `populate(source, target)` |
| Base converter class? | `AbstractPopulatingConverter` (`parent="abstractPopulatingConverter"`) |
| Converter's key properties? | `targetClass`, `populators` |
| Convert a list? | `Converters.convertAll(list, converter)` |
| Add a populator to an OOTB converter? | `modifyPopulatorList` (`list` + `add`) |
| Remove an OOTB populator? | `modifyPopulatorList` with `remove` |
| Add a populator to a product option? | `configurablePopulatorModification` on `productConfiguredPopulator` |
| Pick parts of a product to load? | `getProductForCodeAndOptions(code, options)` |
| Modifiable vs configurable populator? | Modifiable = add/remove in a converter's fixed list, always runs. Configurable = option → populators map, runs only for the requested `ProductOption`s |
| Where are DTOs defined? | `*-beans.xml` (generated at build, merged across extensions) |
| Exception type? | `ConversionException` |
| Data → Model? | Reverse populator |
| Data → WsDTO? | DataMapper (Orika) + `fieldSetLevelMapping` |
| Should facades return Models? | No, always DTOs |
| Save in a populator? | Never |
| Populator scope? | Singleton, so stateless |
| Change an OOTB populator? | Extend it + redefine the alias, or remove/add |
| Slow listing page? | Heavy populator per item: N+1, remote calls; use options or caching |
| Test a populator? | JUnit + Mockito, no Spring |

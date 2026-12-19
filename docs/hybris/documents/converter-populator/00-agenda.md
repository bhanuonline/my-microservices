# Converters and Populators in SAP Commerce (Hybris)

## Why this topic matters

Facades never return Models to the frontend. They return **DTOs** (`ProductData`, `CartData`, `OrderData`), and **converters + populators** do the Model → DTO copy. Almost every story ticket like *"show X on the PDP"* or *"add Y to the cart API"* touches them, so interviewers always ask: *"How do you add a new field to the product page?"*

```
   DB ──▶ ProductModel ──▶ productConverter ──────────────────────▶ ProductData ──▶ JSP / Spartacus
          (ServiceLayer)    │ targetClass = ProductData            (Facade layer)
                            │ populators:
                            │   productBasicPopulator     → code, name
                            │   productPricePopulator     → price
                            │   productUrlPopulator       → url
                            │   loyaltyProductPopulator   → loyaltyPoints   ◀── your custom one
                            ▼
   OCC only: ProductData ──(DataMapper / Orika, fields=BASIC|DEFAULT|FULL)──▶ ProductWsDTO ──▶ JSON
```

> **Converter** = creates the target object and runs a list of populators.
> **Populator** = copies one group of fields from source to target.

---

## Files in this topic

| # | File | Focus |
|---|------|-------|
| 01 | [01-converter-populator-deep-dive.md](01-converter-populator-deep-dive.md) | Interfaces, Spring wiring, adding a field end to end, configurable populators, reverse populators, OCC DataMapper, performance, testing |
| 02 | [02-converter-populator-interview-scenarios.md](02-converter-populator-interview-scenarios.md) | 30-sec answer, 2-min story, scenario Q&A, rapid-fire table |

---

## Stepwise agenda (study in this order)

| Step | Topic | Outcome |
|------|-------|---------|
| 1 | Layers: Model (service) → Data (facade) → WsDTO (OCC) | Explain why DTOs exist |
| 2 | DTOs in `*-beans.xml` and how they are generated | Add a field to `ProductData` |
| 3 | `Populator<S,T>` interface | Write a populator |
| 4 | `Converter<S,T>` and `AbstractPopulatingConverter` | Explain what a converter does internally |
| 5 | Spring wiring: `parent="abstractPopulatingConverter"`, `targetClass`, `populators` list, alias | Define a converter in XML |
| 6 | Adding a populator to an OOTB converter: `modifyPopulatorList` | Extend without overriding |
| 7 | Using converters: `convert`, `Converters.convertAll`, `convert(source, target)` | Call them from a facade |
| 8 | Configurable populators: `ProductOption`, `productConfiguredPopulator`, `configurablePopulatorModification` | Explain options like BASIC, PRICE, GALLERY |
| 9 | Reverse populators: Data → Model (address, customer registration) | Save form data to models |
| 10 | OCC: Data → WsDTO through DataMapper (Orika) and field levels | Know why OCC doesn't use converters for WsDTO |
| 11 | Hands-on: "show loyalty points on the PDP and in OCC" end to end | Do it from memory |
| 12 | Override vs extend: replace a populator, change a converter | Use the right technique (links to `../bean-override/`) |
| 13 | Performance: lazy loading, N+1, heavy populators in listing pages | Answer "PLP is slow" questions |
| 14 | Unit testing populators with Mockito | Write a quick test |
| 15 | Interview scenarios (doc 02) | Practice the answers out loud |

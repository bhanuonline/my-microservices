# Bean Override in SAP Commerce (Hybris)

## Why this topic matters

You almost never edit platform code in SAP Commerce. To change OOTB behaviour you **replace or extend a Spring bean** from your own extension. Interviewers ask about it all the time: *"How do you change the behaviour of `DefaultCartService` without touching the platform code?"* If you can explain alias, load order, `parent` and merge directives, you can answer most customisation questions.

```
 commercefacades-spring.xml (OOTB)          myfacades-spring.xml (custom, loads later)
 ┌─────────────────────────────────┐        ┌──────────────────────────────────────┐
 │ alias productFacade             │        │ alias productFacade                  │
 │   ─▶ defaultProductFacade       │  ───▶  │   ─▶ customProductFacade  (WINS)     │
 └─────────────────────────────────┘        │ bean customProductFacade             │
                                            │   parent="defaultProductFacade"      │
                                            └──────────────────────────────────────┘
 Every class that injects "productFacade" now gets customProductFacade.
```

---

## Files in this topic

| # | File | Focus |
|---|------|-------|
| 01 | [01-bean-override-deep-dive.md](01-bean-override-deep-dive.md) | Alias pattern, load order, `parent`, merge directives, web context, DTO `beans.xml`, debugging |
| 02 | [02-bean-override-interview-scenarios.md](02-bean-override-interview-scenarios.md) | 30-sec answer, 2-min story, scenario Q&A, rapid-fire table |

---

## Stepwise agenda (study in this order)

| Step | Topic | Outcome |
|------|-------|---------|
| 1 | Spring basics: bean id, alias, `ref`, `parent`, last definition wins | Know the Spring rules Hybris builds on |
| 2 | Hybris alias pattern: `<alias name="defaultX" alias="x"/>` | Explain why OOTB beans are defined this way |
| 3 | Application contexts: core (global + tenant) vs web context | Know where a bean lives before overriding it |
| 4 | Extension load order: `requires-extension` in `extensioninfo.xml` | Explain why an override sometimes "does nothing" |
| 5 | Registering spring files: `<ext>.application-context` in `project.properties` | Make sure your file is loaded at all |
| 6 | Full override: extend `DefaultX`, redefine the alias | Hands-on: override `productFacade` |
| 7 | Partial override: `parent="defaultX"` and change one property | Swap one dependency only |
| 8 | Lists and maps: `modifyPopulatorList`, `listMergeDirective`, `mapMergeDirective` | Add a populator or strategy without overriding the bean |
| 9 | Web context beans: storefront `WEB-INF/config`, addons, `additionalWebSpringConfigs` | Override a controller or interceptor |
| 10 | OCC beans: `commercewebservices` web spring, `@RequestMappingOverride` | Override an OCC controller or mapper |
| 11 | DTO beans (`*-beans.xml`): add attributes by redeclaring the class | Extend `ProductData` |
| 12 | Debugging: HAC → Spring beans, Groovy `spring.getBean("x").getClass()` | Prove your override is active |
| 13 | Best practices and common mistakes | Answer "what can go wrong?" questions |
| 14 | Interview scenarios (doc 02) | Practice the answers out loud |

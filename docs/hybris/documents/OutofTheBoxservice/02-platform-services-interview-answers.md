# Platform Services — Interview Answers

## 30-second answer

> "Platform services are the out-of-the-box Spring beans in SAP Commerce's ServiceLayer, like ModelService, FlexibleSearchService, UserService, SessionService and ConfigurationService. They hide the persistence and session details. I inject them by bean id into my own services and DAOs: ModelService to create and save models, FlexibleSearchService inside DAOs for queries, and SessionService's executeInLocalView when I need admin rights or no search restrictions. To customise one, I extend the default class and redefine the Spring alias, so the platform code stays untouched."

## 2-minute project story

> "In my project we built a loyalty-points feature. I created a `LoyaltyPoints` item type in `items.xml`, then a `DefaultLoyaltyDao` that uses `FlexibleSearchService` to find a customer's points, and a `DefaultLoyaltyService` that uses `ModelService.create()` and `save()` to add points. The current customer came from `UserService.getCurrentUser()`, and the maximum points value came from `ConfigurationService`, so the business team could change it per environment without a code change. A nightly CronJob had to read every customer's data, but search restrictions were hiding some records, so I wrapped the query in `sessionService.executeInLocalView(...)` as the admin user with restrictions turned off. After points were added I published a `LoyaltyPointsAddedEvent` through `EventService`, and a listener sent the email, which kept the service loosely coupled. We also needed to change how `UserService` looked up customers by uid, so I extended `DefaultUserService` and redefined the `userService` alias in our core `spring.xml` instead of editing the platform code."

## Rapid-fire follow-ups

| Question | Short answer |
|---|---|
| What layer are platform services in? | The ServiceLayer, below the commerce services and facades |
| Create a new item? | `modelService.create(XModel.class)`, then `modelService.save(model)` |
| Save many items efficiently? | `modelService.saveAll(collection)` |
| Reload stale data? | `modelService.refresh(model)` |
| `search` vs `searchUnique`? | `searchUnique` expects exactly one result; it throws `ModelNotFoundException` for none and `AmbiguousIdentifierException` for more than one |
| Where should FlexibleSearch queries live? | In DAO classes, not in services or facades |
| Skip search restrictions for one lookup? | `sessionService.executeInLocalView(...)` + `searchRestrictionService.disableSearchRestrictions()` inside the block; return only the safe result |
| Does the logged-in user become admin? | No. Only the code inside the block sees more data, and only for that moment |
| Do CronJobs need `executeInLocalView`? | Usually not: they run as their `sessionUser`, which is normally admin |
| Real example where you need it? | Gift card balance check: the card is owned by another customer, so a restriction hides it from the person checking |
| Read a property? | `configurationService.getConfiguration().getString("key")` |
| Override an OOTB service? | Extend `DefaultXService`, redefine the `<alias>` in your extension's spring.xml |
| When do interceptors run? | Inside `modelService.save()` and `modelService.remove()` |
| Jalo vs ServiceLayer? | Jalo is the old, deprecated layer; use Models + services |
| Quickly test a service? | HAC Groovy console; beans are available by their bean id |
| Get current currency or language? | `commonI18NService.getCurrentCurrency()` / `getCurrentLanguage()` |
| Decouple side effects? | `eventService.publishEvent(...)` + an `AbstractEventListener` |

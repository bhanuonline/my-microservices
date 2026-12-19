# Platform Services in SAP Commerce (Hybris) — Deep Dive

## 1. What they are

Platform services are the ready-made Spring beans that come with the **platform** (mostly the `core` extension). They are the bottom layer of the **ServiceLayer**. Your own code uses them to:

- read and write data
- find out who the current user is
- manage the session
- read configuration

They don't contain business logic. Things like cart, order and promotion services are built on top of them.

```
Controller / OCC
      ↓
Facade            (DefaultCartFacade, ...)       → turns Models into DTOs
      ↓
Commerce Service  (CommerceCartService, ...)     → business rules
      ↓
Platform Services (ModelService, FlexibleSearchService, UserService, ...)  ← this layer
      ↓
Persistence (type system → DB)
```

**Why they exist:** you never write JDBC or SQL against Hybris tables. The platform handles caching, interceptors, transactions, search restrictions and multi-tenancy for you. You only call these services.

## 2. The main ones

| Service | Bean id | What you use it for |
|---|---|---|
| **ModelService** | `modelService` | Create, save, remove, refresh and clone items |
| **FlexibleSearchService** | `flexibleSearchService` | Run FlexibleSearch queries |
| **UserService** | `userService` | Get the current user, look a user up by uid, check admin/anonymous |
| **SessionService** | `sessionService` | Get or set session attributes, run code in a local session view |
| **CommonI18NService** | `commonI18NService` | Current currency and language, rounding |
| **ConfigurationService** | `configurationService` | Read values from `local.properties` / `project.properties` |
| **EventService** | `eventService` | Publish and listen to events (can work across the cluster) |
| **TypeService** | `typeService` | Read type-system metadata (ComposedType, attributes) |
| **SearchRestrictionService** | `searchRestrictionService` | Turn search restrictions off and on |
| **MediaService** | `mediaService` | Read and write media files |
| **EnumerationService** | `enumerationService` | Work with dynamic enums |
| **CronJobService** | `cronJobService` | Start and check CronJobs |
| **ImportService** | `importService` | Run ImpEx from code |
| **TimeService** | `timeService` | Current time (you can mock it in tests) |

## 3. How to use them

### 3.1 Inject them with Spring

```java
public class DefaultLoyaltyService implements LoyaltyService {

    @Resource private ModelService modelService;
    @Resource private FlexibleSearchService flexibleSearchService;
    @Resource private UserService userService;
    @Resource private ConfigurationService configurationService;
    ...
}
```

You can also use constructor or setter injection in `*-spring.xml`:

```xml
<bean id="loyaltyService" class="com.my.core.service.impl.DefaultLoyaltyService">
    <property name="modelService" ref="modelService"/>
    <property name="flexibleSearchService" ref="flexibleSearchService"/>
</bean>
```

### 3.2 Typical calls

**ModelService: create and save**
```java
LoyaltyPointsModel lp = modelService.create(LoyaltyPointsModel.class);
lp.setCustomer(customer);
lp.setPoints(100);
modelService.save(lp);          // prepare/validate interceptors run here
modelService.remove(lp);
modelService.refresh(lp);       // reload the item from the DB
```

**FlexibleSearchService: query**
```java
String q = "SELECT {pk} FROM {Product} WHERE {code} = ?code";
FlexibleSearchQuery query = new FlexibleSearchQuery(q);
query.addQueryParameter("code", "12345");
SearchResult<ProductModel> result = flexibleSearchService.search(query);
List<ProductModel> products = result.getResult();

// exactly one result is expected; throws if there are none or more than one
ProductModel p = flexibleSearchService.searchUnique(query);
```
Best practice: put queries in a **DAO** class (for example `DefaultLoyaltyDao`), not in the service.

**UserService**
```java
UserModel current = userService.getCurrentUser();
boolean anon = userService.isAnonymousUser(current);
CustomerModel c = userService.getUserForUID("john@x.com", CustomerModel.class);
```

**SessionService: run one block of code with temporary session changes**
```java
sessionService.executeInLocalView(new SessionExecutionBody() {
    @Override
    public Object execute() {
        searchRestrictionService.disableSearchRestrictions();
        return flexibleSearchService.search(query).getResult();
    }
});
```
`executeInLocalView` changes the user, catalog version or restrictions only inside this block. The real session stays the same. The logged-in user does **not** become admin. See **Section 5** for when you need it and the gift card example.

**ConfigurationService**
```java
int max = configurationService.getConfiguration().getInt("loyalty.max.points", 500);
```

**EventService**
```java
eventService.publishEvent(new LoyaltyPointsAddedEvent(customer, 100));
// a listener extends AbstractEventListener<LoyaltyPointsAddedEvent> and is registered as a Spring bean
```

### 3.3 Try them in HAC (quick testing)

Go to **HAC → Console → Scripting Languages → Groovy**. Spring beans are available there by their bean id:
```groovy
def p = flexibleSearchService.searchUnique(
    new de.hybris.platform.servicelayer.search.FlexibleSearchQuery(
        "SELECT {pk} FROM {Product} WHERE {code}='12345'"))
println p.name
```

### 3.4 Customise or override one

You don't change an out-of-the-box class. Instead:

1. Extend its default class:
   ```java
   public class MyUserService extends DefaultUserService { ... }
   ```
2. Point the same alias at your bean in your extension's `*-spring.xml`:
   ```xml
   <alias name="myUserService" alias="userService"/>
   <bean id="myUserService" class="com.my.core.MyUserService" parent="defaultUserService"/>
   ```

Every class that injects `userService` now gets your version.

## 4. Trade-offs and pitfalls

- **`modelService.save()` inside loops:** use `modelService.saveAll(list)` instead.
- **Getting no results back:** search restrictions or the session catalog version are usually the cause. Use `executeInLocalView` or set the catalog version with `catalogVersionService.setSessionCatalogVersions(...)`.
- **`searchUnique`** throws `ModelNotFoundException` when nothing matches and `AmbiguousIdentifierException` when more than one item does.
- **Don't use the Jalo layer** (`Product`, `JaloSession`). It's deprecated, so use Models and services.
- **Interceptors** (Prepare, Validate, Remove) run inside `modelService.save()` and `modelService.remove()`. That's where cross-cutting rules for an item belong.

## 5. Search restrictions and `executeInLocalView`, explained simply

### 5.1 What is a search restriction?

A search restriction is a **hidden filter** that Hybris adds to FlexibleSearch queries automatically, based on **who is running the query** (the session user or their user group). The developer doesn't write it in the query.

**Example:** a restriction says "a customer can see only their own orders." Your code runs:

```sql
SELECT {pk} FROM {Order}
```

- When **John** (a customer) runs it, Hybris quietly turns it into:
  ```sql
  SELECT {pk} FROM {Order} WHERE {user} = 'John'
  ```
  So John gets **only his 3 orders**.
- When **admin** runs it, Hybris adds no filter, so admin gets **all orders**.

This is good for security: customers can never see other people's data, even if a developer forgets a `WHERE` clause.

### 5.2 What does `executeInLocalView` do?

It runs **one block of code** with temporary session changes, such as:

- a different user (for example admin)
- search restrictions turned off
- a different catalog version (for example Staged)

When the block ends, the session goes back to exactly how it was.

```java
sessionService.executeInLocalView(new SessionExecutionBody() {
    @Override
    public Object execute() {
        searchRestrictionService.disableSearchRestrictions();   // turn off the hidden filter
        return ...;                                             // do the lookup
    }
});                                  // optional 2nd argument: a user to run as, e.g. userService.getAdminUser()
```

**Common confusion:** the logged-in customer does **not** become admin.

- Only the **server code inside the block** sees more data, and only for that moment.
- The customer can't open admin pages or do anything extra.
- The customer gets **only what your code chooses to return**.

**Real-life comparison:** a bank clerk normally opens only their own branch's files. The manager lends them a master key for **5 minutes** to fetch one report, then takes it back. The clerk doesn't become the manager, and the customer at the counter never gets the key.

### 5.3 Do CronJobs need it?

**Usually not.** Every CronJob has a **`sessionUser`** field, and the job runs as that user. A job created through ImpEx or HAC while logged in as admin usually has `sessionUser` set to **admin**, and admin normally has no search restrictions. So most jobs already see all data.

You need it in a job **only** if someone gave the job a limited `sessionUser` on purpose (the "least privilege" approach) and one step needs hidden data.

### 5.4 When do you actually need it?

You need it when **the code runs as a limited user, but needs data that user isn't allowed to see**. This happens mostly in the **storefront or OCC APIs**, where the session user is a **customer or anonymous**.

### 5.5 Full example: gift card balance check

**Setup in the project:**

- An item type `GiftCard` with fields `code`, `balance` and `owner`.
- A search restriction: *a customer can see only gift cards they own*, so nobody can list other people's cards.

```impex
INSERT_UPDATE SearchRestriction; code[unique=true]       ; name[lang=en]           ; query                                    ; principal(UID); restrictedType(code); active; generate
                               ; customerOwnGiftCards    ; Own gift cards only     ; {owner} = ?session.user                  ; customergroup ; GiftCard            ; true  ; true
```

**Story:**

1. **Ravi** buys a gift card. Its `owner` is Ravi.
2. Ravi gives the code `GC-1234` to **John** as a present.
3. John logs in and types `GC-1234` on the "check balance" page.

**The problem (without `executeInLocalView`):** the code runs as John:

```sql
SELECT {pk} FROM {GiftCard} WHERE {code} = 'GC-1234'
```

Hybris quietly adds `AND {owner} = 'John'`. The owner is Ravi, so the query returns **nothing** and the page says "Invalid gift card." That's wrong: the card is real.

**The DAO** (a normal query; it doesn't know about restrictions):

```java
public class DefaultGiftCardDao implements GiftCardDao {

    @Resource private FlexibleSearchService flexibleSearchService;

    @Override
    public GiftCardModel findByCode(String code) {
        FlexibleSearchQuery q = new FlexibleSearchQuery(
            "SELECT {pk} FROM {GiftCard} WHERE {code} = ?code");
        q.addQueryParameter("code", code);
        List<GiftCardModel> result = flexibleSearchService.<GiftCardModel>search(q).getResult();
        return result.isEmpty() ? null : result.get(0);
    }
}
```

**The fix in the service:** look the card up with restrictions off, and return **only the balance**:

```java
public class DefaultGiftCardService implements GiftCardService {

    @Resource private SessionService sessionService;
    @Resource private SearchRestrictionService searchRestrictionService;
    @Resource private GiftCardDao giftCardDao;

    @Override
    public BigDecimal getBalance(String code) {
        return sessionService.executeInLocalView(new SessionExecutionBody() {
            @Override
            public Object execute() {
                searchRestrictionService.disableSearchRestrictions();   // only inside this block
                GiftCardModel card = giftCardDao.findByCode(code);      // now finds Ravi's card
                if (card == null) {
                    throw new UnknownIdentifierException("Invalid gift card");
                }
                return card.getBalance();                               // return ONLY the balance
            }
        });
        // after the block: restrictions are on again, session is unchanged
    }
}
```

**What happens:**

| Step | Who is the session user | Restrictions | Result |
|---|---|---|---|
| Before the block | John | ON | — |
| Inside the block | John | **OFF** | Ravi's card is found |
| Returned to John | — | — | just `₹500` (the balance) |
| After the block | John | ON again | John still sees only his own cards elsewhere |

- John is **not** admin.
- John gets **one number**, not the whole card, and not Ravi's details.

### 5.6 Wrong usage: a data leak

```java
// WRONG: "My Gift Cards" page with restrictions turned off
public List<GiftCardModel> getMyGiftCards() {
    return sessionService.executeInLocalView(new SessionExecutionBody() {
        @Override
        public Object execute() {
            searchRestrictionService.disableSearchRestrictions();
            return flexibleSearchService.search("SELECT {pk} FROM {GiftCard}").getResult();
        }
    });
}
```

John would now see **every customer's gift cards**. Here the restriction was **helping** you, so leave it on. Hybris didn't make this mistake; the code did.

### 5.7 Other real cases where you need it

| Situation | Who is logged in | What's hidden |
|---|---|---|
| Gift card balance check (above) | customer | cards owned by other customers |
| Guest checkout: "is this email already registered?" | anonymous | other customers' accounts |
| Checking whether a voucher code was already used by someone else | customer | other customers' orders and redemptions |
| Storefront needs a product that's only in the **Staged** catalog | customer (session has only the Online catalog) | Staged items, so you set the catalog version inside the block |
| An OCC integration API user with limited rights needs one system config item | integration user | that config item |
| A CronJob that runs with a **limited** `sessionUser` on purpose | limited job user | data outside that user's rights |

### 5.8 Is it mandatory?

**No.** Use it only when **both** of these are true:

1. The current session user is limited (customer, anonymous, an integration user, or a job running as a limited user), **and**
2. Your code **really needs** data the restrictions hide, for a backend check.

**Don't use it** when:

- The code already runs as admin (most CronJobs, the HAC console).
- The user is supposed to see only their own data ("My Orders", "My Gift Cards"). There the restriction is protecting you.

### 5.9 Rules to remember

1. Keep the block **as small as possible**: only the lookup that needs it.
2. **Return only what the user is allowed to know** (a balance, `true`/`false`), never whole hidden models or lists.
3. Prefer `disableSearchRestrictions()` inside the block over switching to the admin user, unless you really need admin rights.
4. Don't call `disableSearchRestrictions()` **outside** `executeInLocalView`. It would stay off for the rest of the user's session.

### 5.10 One-line summary

> Search restrictions are hidden per-user filters on queries. `executeInLocalView` lets one small block of server code temporarily skip them (or run as another user or catalog version), and then everything goes back to normal. The logged-in user never becomes admin. Most CronJobs don't need it because they already run as admin. You need it mainly in storefront or API code that must look at hidden data for a backend check, like a gift card balance, and then return only the safe result.

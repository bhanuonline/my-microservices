# User in SAP Commerce (Hybris): Deep Dive

> Simple English, interview focused. Class and bean names are from the standard platform, `commerceservices`, `commercefacades`, `acceleratorstorefrontcommons` and `commercewebservices`. Small details (property names, default encoders) can change between versions; check your version's code when it matters.

---

## 1. The user data model (type system)

### 1.1 The type tree

Everything that can "log in" or "own something" in Hybris is a **Principal**.

```
                        Principal  (abstract)   uid, name, displayName, groups
                       /          \
                    User          PrincipalGroup
                  /     \               |
           Customer    Employee      UserGroup
              |                        |       \
        B2BCustomer              Company     (customergroup, admingroup, ...)
        (b2bcommerce)               |
                               OrgUnit
                                   |
                                B2BUnit   (b2bcommerce)
```

| Type | Used for | Example |
|---|---|---|
| `Principal` | Base of all users and groups. Holds `uid`, `name`, `groups` | — |
| `User` | Anyone who can log in. Holds password, addresses, carts, orders, payment infos, session language/currency, `loginDisabled` | — |
| `Customer` | Storefront / OCC shopper | `john@mail.com`, `anonymous` |
| `Employee` | Internal staff: Backoffice users, ASM agents, admin | `admin`, `csagent` |
| `B2BCustomer` | Customer that belongs to a company unit (B2B) | buyer in company "Acme" |
| `UserGroup` | Group of principals; used for rights, prices, restrictions | `customergroup` |
| `B2BUnit` | A company or department in B2B | `Acme-Europe` |

**Key idea:** a group is also a Principal. So groups can be members of other groups, and anything you can give to a user (rights, restrictions, prices) you can give to a group.

### 1.2 Important attributes

| Owner type | Attribute | Meaning |
|---|---|---|
| Principal | `uid` | Unique login id. For customers it is usually the email in lowercase |
| Principal | `groups` | Groups this principal belongs to (many-to-many relation `PrincipalGroupRelation`) |
| User | `encodedPassword`, `passwordEncoding` | Hashed password and the encoder used (`pbkdf2` in modern versions; old projects may still have `md5` / `sha-256`) |
| User | `loginDisabled` | `true` blocks every login |
| User | `sessionLanguage`, `sessionCurrency` | Restored into the session at login |
| User | `addresses`, `defaultShipmentAddress`, `defaultPaymentAddress` | Address book |
| User | `carts`, `orders`, `paymentInfos` | What the user owns |
| User | `europe1PriceFactory_UPG/UDG/UTG` | User price / discount / tax group, used by the price factory |
| Customer | `customerID` | Technical customer id (often sent to ERP/CRM) |
| Customer | `type` (`CustomerType`) | `REGISTERED` or `GUEST` |
| Customer | `originalUid` | The uid as the user typed it (case kept) |
| Customer | `token` | Secure token for the forgot-password link |

### 1.3 Where the data lives (tables)

| Table | Content |
|---|---|
| `users` | All `User` subtypes (Customer, Employee, B2BCustomer) in one table; the `TypePkString` column says which type |
| `usergroups` | All `PrincipalGroup` subtypes (UserGroup, B2BUnit ...) |
| `pgrels` | Membership rows: which principal is in which group |
| `addresses` | Addresses (owner = user) |

This is why a **subtype of Customer does not need a new table**: it is stored in `users` with a different type PK.

### 1.4 Special users

| uid | Type | Why it exists |
|---|---|---|
| `admin` | Employee, member of `admingroup` | Full rights. Search restrictions are **not** applied to admin |
| `anonymous` | Customer | The session user before login. **One shared row** for all anonymous visitors. Their carts are told apart by the cart `guid`, not by user |

### 1.5 Important OOTB groups

| Group | Members | Purpose |
|---|---|---|
| `admingroup` | admin | Everything allowed |
| `employeegroup` | Employees | Base group for staff |
| `backofficeadmingroup`, `backofficeworkflowadmingroup`, ... | Backoffice users | Backoffice perspectives and rights |
| `customergroup` | All registered customers | Storefront rights; OCC role `ROLE_CUSTOMERGROUP` |
| `customermanagergroup` | Customer service | OCC role used to act for other customers |
| `asagentgroup` (+ `asagentsalesgroup` ...) | ASM agents | Assisted Service Module |
| `b2bcustomergroup`, `b2badmingroup`, `b2bmanagergroup`, `b2bapprovergroup` | B2B users | B2B roles: buyer, admin, manager, approver |

### 1.6 How many "user types" are there? (interview answer)

Answer in two ways:

1. **By item type:** Customer, Employee, B2BCustomer (plus the groups UserGroup and B2BUnit). Custom projects may add subtypes.
2. **By business role:**
   - Anonymous visitor (`anonymous`)
   - Guest customer (`CustomerType.GUEST`)
   - Registered customer (`CustomerType.REGISTERED`)
   - B2B customer (buyer / approver / manager / admin by group)
   - Employee / Backoffice user
   - ASM agent (employee acting for a customer)
   - Admin
   - Technical / integration users (used by OAuth clients, Integration API, CronJobs)

---

## 2. Groups decide almost everything

| What | Driven by |
|---|---|
| Can I log in to the storefront / Backoffice / ASM? | Group membership + `loginDisabled` |
| Which price do I see? | User price group (`UPG`) on the user or one of its groups |
| Which discount / tax? | `UDG` / `UTG` |
| Which products can I see? | Catalog version `readPrincipals` + search restrictions |
| Which CMS components can I see? | `CMSUserGroupRestriction` / `CMSUserRestriction` |
| Which Backoffice types/attributes can I edit? | Type / attribute permissions on groups |
| Which OCC endpoints can I call? | `@Secured({"ROLE_CUSTOMERGROUP", ...})` from group → role mapping |

Group membership in ImpEx:

```impex
INSERT_UPDATE Customer;uid[unique=true];name;groups(uid)
;john@mail.com;John Smith;customergroup,goldcustomergroup
```

---

## 3. How Hybris identifies the user and the user type

### 3.1 Where "current user" comes from

```
HTTP request
   │
   ▼
HttpSession ──holds──▶ JaloSession (Hybris session)
                          │
                          └── attribute "user" = CustomerModel / EmployeeModel
                                         ▲
UserService.getCurrentUser() ────────────┘
```

- Before login the session user is `anonymous`.
- After a successful login, the success handler sets the real user: `userService.setCurrentUser(customer)`.
- Every service that needs "who" calls `userService.getCurrentUser()`.

### 3.2 Checking the type in code

```java
UserModel user = userService.getCurrentUser();

boolean anonymous = userService.isAnonymousUser(user);
boolean admin     = userService.isAdmin(user);
boolean customer  = user instanceof CustomerModel;
boolean employee  = user instanceof EmployeeModel;
boolean b2b       = user instanceof B2BCustomerModel;          // b2bcommerce
boolean guest     = customer && CustomerType.GUEST.equals(((CustomerModel) user).getType());

UserGroupModel gold = userService.getUserGroupForUID("goldcustomergroup");
boolean isGold      = userService.isMemberOfGroup(user, gold);  // checks sub-groups too
```

At the facade level (storefront / OCC):

```java
customerFacade.getCurrentCustomer();       // CustomerData
customerFacade.isAnonymousUser();          // used in many JSPs/controllers
```

### 3.3 Groups → Spring Security roles

When the user logs in, `CoreUserDetailsService` loads the user and turns **every group** (including parent groups) into a Spring authority:

```
customergroup   ──▶  ROLE_CUSTOMERGROUP
asagentgroup    ──▶  ROLE_ASAGENTGROUP
```

That is why OCC controllers look like:

```java
@Secured({ "ROLE_CUSTOMERGROUP", "ROLE_TRUSTED_CLIENT", "ROLE_CUSTOMERMANAGERGROUP" })
@GetMapping("/{userId}/addresses")
public AddressListWsDTO getAddresses(...) { ... }
```

### 3.4 Identification per channel

| Channel | How the user is identified | Extra checks |
|---|---|---|
| Accelerator storefront | Spring Security form login → `AcceleratorAuthenticationProvider` (extends `CoreAuthenticationProvider`) | Rejects `loginDisabled`; rejects admin-group members; brute-force counter |
| Spartacus / OCC | OAuth2 bearer token → user from token → `UserMatchingFilter` sets session user | Path user (`current`, `anonymous`, or a uid only for trusted/manager roles) |
| Backoffice | Backoffice login → Employee | `backOfficeLoginDisabled`, Backoffice role groups |
| ASM | Agent (Employee in `asagentgroup`) logs in, then **emulates** a customer | The session user becomes the customer; the agent is kept in the ASM session |
| CronJob | `sessionUser` of the CronJob (usually admin) | — |
| Integration API | Technical user with basic auth / OAuth client | Integration groups like `integrationadmingroup` |

---

## 4. Services around the user ("how many services are impacted")

### 4.1 Layering

```
Controller (storefront / OCC)
     │
     ▼
CustomerFacade (DefaultCustomerFacade)        ← Data objects, converters/populators
     │
     ▼
CustomerAccountService (DefaultCustomerAccountService) ← business rules
     │
     ▼
UserService, PasswordEncoderService, ModelService, FlexibleSearchService
     │
     ▼
Type system / DB (users, usergroups, pgrels)
```

### 4.2 Service map

| Area | Service / bean | What it does for the user |
|---|---|---|
| Identity | `UserService` | Get/set current user, groups, set password, anonymous/admin checks |
| Account | `CustomerAccountService` | Register, change password, forgotten password, addresses, payment infos, order history, close account |
| Facade | `CustomerFacade` | Register, login success, update profile, change uid, guest flows |
| Password | `PasswordEncoderService` | Encode and check passwords |
| Session | `SessionService` | Current session, attributes, `executeInLocalView` |
| i18n | `CommonI18NService`, `StoreSessionFacade` | Session language and currency |
| Site | `BaseSiteService`, `BaseStoreService`, `CMSSiteService` | Current site / store for this user |
| Cart | `CartService`, `CommerceCartService`, `CartFacade` | Session cart, restore and merge carts at login |
| Price | Price factory (`Europe1PriceFactory`), `PriceService` | Price by user price group |
| Address | `AddressService`, `CustomerAccountService` | Address book, default addresses |
| Order | `CustomerAccountService.getOrderList`, `OrderFacade` | Order history (protected by restrictions) |
| Payment | `CustomerAccountService` payment infos | Saved cards |
| Email | `EventService` → listener → `BusinessProcessService` | Registration, forgot password, order emails |
| Security token | `SecureTokenService` | Encrypt/decrypt the forgot-password token |
| Consent / GDPR | `ConsentService`, retention framework | Marketing consents, account close and data cleanup |
| ASM | `AssistedServiceService` / `AssistedServiceFacade` | Agent emulation |
| B2B | `B2BUnitService`, `B2BCustomerService`, approval process | Unit, budget, approval |
| Personalization | `cxservices` segments | Segments per user / session |
| CMS | `CMSRestrictionService` | Show/hide components per user |
| Wishlist, coupons, notifications | `Wishlist2Service`, customer coupon service, stock notification | Optional extensions |

**Interview line:** "One login touches around ten services: security (UserDetailsService, password encoder), UserService, SessionService, i18n (language/currency), CommerceCartService (merge), price factory (new price group), CMS restrictions, personalization, events/business process for audit or emails, and for B2B the unit service."

### 4.3 Events and business processes

```
CustomerAccountService.register()
    └─▶ eventService.publishEvent(new RegisterEvent(...))
            └─▶ RegistrationEventListener
                    └─▶ businessProcessService.createProcess("customerRegistrationEmailProcess")
                            └─▶ actions → generate email → send
```

Same pattern: `ForgottenPwdEvent`, `ChangeUIDEvent`, `UpdatedProfileEvent`, `OrderPlacedEvent`. User events extend `AbstractCommerceUserEvent` and carry site, store, customer, language and currency, so the email can be rendered in the right language and site.

---

## 5. Session

### 5.1 Three "sessions"

| Name | What it is |
|---|---|
| `HttpSession` | Servlet container session, identified by `JSESSIONID` cookie |
| `JaloSession` | Hybris session object stored inside the `HttpSession`. Holds the session context |
| `SessionService` / `Session` | ServiceLayer wrapper over `JaloSession`. Use this in code |

### 5.2 What is in the Hybris session

| Attribute | Set by |
|---|---|
| `user` | Login success / `UserMatchingFilter` / ASM emulate |
| `language`, `currency` | `StorefrontFilter`, URL encoding, user's saved preferences |
| `cart` | `CartService.getSessionCart()` (created lazily) |
| current site / store | `CMSSiteFilter` / `BaseSiteMatchingFilter` |
| session catalog versions | `CMSSiteFilter` (online versions of the site's catalogs) |
| price/discount/tax groups (`UPG`, `UDG`, `UTG`) | Set from the user when the user changes |
| `disableRestrictions` flag | `SearchRestrictionService` |
| timezone, locale | i18n |

### 5.3 Storefront filter chain (Accelerator)

Order is configured in the storefront's `spring-filter-config.xml`. The important ones:

| Filter | Job |
|---|---|
| Platform / session filters | Create or attach the `JaloSession` to the request |
| `StorefrontFilter` | Initialise language/currency, remember referer |
| `CMSSiteFilter` | Resolve the site from URL, set site, store, catalog versions |
| `CartRestorationFilter` | For anonymous users: restore the cart from the cart cookie (cart guid); for logged-in users: load their cart |
| `AnonymousCheckoutFilter` | Clean up guest state when the guest leaves checkout |
| `CustomerLocationRestorationFilter` | Restore store-locator location |
| `UrlEncoderFilter` | Language/currency from URL patterns |
| Spring Security filter chain | Login, logout, remember-me, CSRF |

### 5.4 Session life

```
1. First request      → new HttpSession + JaloSession, user = anonymous
2. Browse / add cart  → session cart (anonymous), cart guid saved in cookie
3. Login              → Spring Security authenticates
                        → session ID is changed (session fixation protection)
                        → session.user = customer, language/currency restored
                        → carts restored / merged
4. Requests           → same session; price group, restrictions use session.user
5. Logout / timeout   → session invalidated; next request is a new anonymous session
```

Timeouts: HTTP session timeout comes from the web app (`web.xml` / storefront config); the Hybris session has its own timeout property (`default.session.timeout`). Keep them aligned.

### 5.5 `executeInLocalView`: run code as another user / without restrictions

```java
Object result = sessionService.executeInLocalView(new SessionExecutionBody() {
    @Override
    public Object execute() {
        searchRestrictionService.disableSearchRestrictions();
        return giftCardDao.findByCode(code);        // only inside this block
    }
}, userService.getAdminUser());                      // optional: run as admin
```

- Creates a **temporary copy** of the session context. After the block, the real session is unchanged.
- Return only safe data. Never leak a whole model the user should not see.

### 5.6 Sessions in a cluster

| Option | How |
|---|---|
| Sticky sessions | Load balancer sends a user to the same node (common default) |
| Session failover | `spring-session` support: sessions stored in the DB so another node can continue. Enabled per web extension by properties (`spring.session.enabled`, `spring.session.<ext>.save`, cookie name) |
| OCC | Mostly stateless: user from token, cart from URL. A Hybris session still exists per request, but you should not rely on it |

**Pitfalls**

- Putting big objects (lists of products, models) in the session → memory and failover problems. Store ids, not models.
- Models stored in the session are not serializable-friendly for failover.

---

## 6. Cache for the user

### 6.1 Region cache (platform cache)

| Region | What is cached | User example |
|---|---|---|
| Entity cache | Item data by PK | The `Customer` row, its addresses, groups |
| Query cache | FlexibleSearch results | "find customer by uid", "orders of user" |
| Type system cache | Type metadata | `Customer` type definition |

Sizes are set with `regioncache.*` properties. You can see hits/misses in HAC → Monitoring → Cache.

### 6.2 Invalidation

```
Node 1: modelService.save(customer)
          │
          ├─▶ DB updated
          ├─▶ local cache entry invalidated
          └─▶ cluster invalidation message ──▶ Node 2, Node 3 drop the entry
```

- Query cache entries are invalidated when **any** item of the queried type changes. A busy type (for example, many customer updates) gives low query cache hits.
- If you change data by **direct SQL**, the cache does not know. Never do that, or clear the cache.

### 6.3 Session is not cache

- The `UserModel` in the session is a model object. If another node changes the customer, call `modelService.refresh(user)` if you need fresh data inside a long session.
- Group membership changes are seen on the next lookup, but Spring Security authorities are calculated **at login**. A user added to a new group must **log in again** to get the new `ROLE_...` in OCC/storefront.

### 6.4 HTTP / CDN cache and user data

| Rule | Why |
|---|---|
| Never cache pages with personal data in a shared cache (CDN) | User A would see user B's name or cart |
| Prices differ per user group | Cache keys must include the price group, or do not cache that part |
| OCC user endpoints use `@CacheControl(directive = CacheControlDirective.NO_CACHE)` or `PRIVATE` | Product endpoints can be `PUBLIC` |
| Spring `@Cacheable` in OCC (e.g. product cache) must not hold user-specific data unless the key includes the user | Same reason |

---

## 7. Restrictions and access control

### 7.1 Search restrictions

A `SearchRestriction` adds a **WHERE condition** to every FlexibleSearch on a type, for a given principal (user or group).

```impex
INSERT_UPDATE SearchRestriction;code[unique=true];name[lang=en];principal(uid);restrictedType(code);active;generate;query
;customerOwnOrders;Customer sees own orders;customergroup;Order;true;true;"{user} = ?session.user"
;b2bUnitProducts;Products of my unit;b2bcustomergroup;Product;true;true;"{pk} IN ({{ SELECT {p.pk} FROM {Product AS p} WHERE ... }})"
```

Rules:

| Rule | Detail |
|---|---|
| Applies to | FlexibleSearch only (DAO queries) |
| Does not apply to | `modelService.get(pk)`, direct relation getters, Solr search, admin user |
| Who | The principal and all its members (a group restriction applies to all customers in it) |
| Session params | `?session.user`, `?session.currency`, `?session.language`, custom session attributes |
| Disable | `searchRestrictionService.disableSearchRestrictions()` inside `executeInLocalView` |

### 7.2 Type and attribute permissions (user rights)

Used mainly by **Backoffice** (and `PermissionCheckingService` in code): read, change, create, remove on a type or attribute, for a principal.

```impex
$START_USERRIGHTS
Type;UID;MemberOfGroups;Password;Target;read;change;create;remove;change_perm
UserGroup;productmanagergroup;employeegroup;;;;;;;
;;;;Product;+;+;+;-;-
;;;;Product.europe1Prices;+;-;-;-;-
$END_USERRIGHTS
```

### 7.3 Catalog visibility

Each `CatalogVersion` has `readPrincipals` and `writePrincipals`. Only catalog versions that are both **in the session** and **readable** by the user are searched. Online versions are readable by `customergroup` (and anonymous via groups) in a standard setup.

### 7.4 CMS restrictions (what the storefront shows)

| Restriction | Shows the component when |
|---|---|
| `CMSUserRestriction` | Current user is one of the listed users |
| `CMSUserGroupRestriction` | Current user is in a listed group (`includeSubgroups`) |
| `CMSTimeRestriction` | Inside a date range |
| `CMSCatalogRestriction`, `CMSCategoryRestriction`, `CMSProductRestriction` | On specific catalog/category/product pages |
| `CMSInverseRestriction` | Negates another restriction |

Example: "Gold customers see a free-shipping banner" = banner component + `CMSUserGroupRestriction` on `goldcustomergroup`.

### 7.5 Other access checks

- `loginDisabled` on User, `backOfficeLoginDisabled` for Backoffice.
- B2B: `B2BCustomer.active`, B2B unit active, approval permissions (budget, order threshold).
- OCC: `@Secured` roles + path-user check (`current` vs other uid).

---

## 8. Storefront user flows

### 8.1 Registration

```
RegisterPageController / LoginPageController (POST /register)
   │  RegisterForm → validator (RegistrationValidator)
   ▼
customerFacade.register(RegisterData)
   │  new CustomerModel; uid = email.toLowerCase(); originalUid = email
   ▼
customerAccountService.register(customer, password)
   ├─ check uid is unique  → DuplicateUidException
   ├─ userService.setPassword(customer, password, encoding)
   ├─ add to customergroup
   ├─ modelService.save(customer)
   └─ publish RegisterEvent → email business process
   ▼
autoLoginStrategy.login(email, password, request, response)   ← logs user in directly
```

### 8.2 Login

```
POST /j_spring_security_check (username, password)
   │
   ▼
AcceleratorAuthenticationProvider.authenticate()
   ├─ brute-force check (BruteForceAttackCounter) → locks user after N failures
   ├─ CoreUserDetailsService.loadUserByUsername(uid)   (groups → ROLE_*)
   ├─ password check (PasswordEncoderService)
   ├─ loginDisabled / admin-group checks
   ▼
StorefrontAuthenticationSuccessHandler.onAuthenticationSuccess()
   ├─ customerFacade.loginSuccess()
   │     ├─ userService.setCurrentUser(customer)
   │     ├─ restore sessionLanguage / sessionCurrency
   │     └─ update session price groups
   ├─ cart: restore the customer's saved cart and merge the anonymous cart
   │        (CartFacade.restoreAnonymousCartAndMerge / restoreSavedCart)
   ├─ GUIDCookieStrategy.setCookie()  → secure GUID cookie for hard login
   └─ redirect (target URL / referer / checkout)
```

### 8.3 Soft login vs hard login

| | Soft login | Hard login |
|---|---|---|
| How | Remember-me cookie (`AcceleratorRememberMeServices`) | Typed password in this session |
| Can browse, see name, cart | Yes | Yes |
| Can open My Account / checkout | No → redirect to login | Yes |
| Check | `@RequireHardLogIn` on controller → `RequireHardLoginBeforeControllerHandler` compares the secure GUID cookie with the session GUID | |

### 8.4 Guest checkout

```
Anonymous user at checkout → "Checkout as guest" with email
   └─ customerFacade.createGuestUserForAnonymousCheckout(email, name)
        uid  = <random guid>|email      (so the same email can check out many times)
        type = GUEST
        cart.user = guest
Order placed → OrderConfirmation page offers "create account"
   └─ customerFacade.changeGuestToCustomer(password, orderGuid)
        uid = email, type = REGISTERED, order stays linked
```

### 8.5 Forgot password

```
customerFacade.forgottenPassword(uid)
  └─ customerAccountService.forgottenPassword(customer)
       ├─ token = secureTokenService.encryptData(uid + timestamp)
       ├─ customer.token = token; save
       └─ publish ForgottenPwdEvent → email with link ?token=...
User clicks link → customerFacade.updatePassword(token, newPassword)
       ├─ decrypt token, check expiry, compare with customer.token
       ├─ set new password, clear token
```

### 8.6 Change email (uid) / password / profile

- `customerFacade.changeUid(newEmail, currentPassword)` → checks password, checks new uid unique, `ChangeUIDEvent`. The storefront must refresh the Spring Security context because the username changed.
- `customerFacade.changePassword(old, new)`.
- `customerFacade.updateProfile(CustomerData)` → `UpdatedProfileEvent`.

### 8.7 Logout, lock, close

| Flow | What happens |
|---|---|
| Logout | `StorefrontLogoutSuccessHandler`: session invalidated, cookies removed, redirect to home as anonymous |
| Brute force | Too many failed logins → `loginDisabled = true` (until reset by support or a job) |
| Close account | `customerFacade.closeAccount()` → login disabled, deactivation date set; GDPR retention jobs later anonymise / delete data |

### 8.8 ASM (Assisted Service Module)

```
Agent opens storefront with ?asm=true → logs in as Employee (asagentgroup)
   └─ emulate customer (by uid or cart)
        session.user = customer        (all services now act as the customer)
        ASM session keeps the agent    (audit: who really did it)
   └─ end session → back to agent / anonymous
```

### 8.9 B2B user specifics

| Item | Note |
|---|---|
| `B2BCustomer.defaultB2BUnit` | Which unit the buyer orders for |
| Roles by group | `b2bcustomergroup` (buyer), `b2bapprovergroup`, `b2bmanagergroup`, `b2badmingroup` |
| Unit-based visibility | Orders, cost centers, budgets visible per unit (search restrictions) |
| Approval | Order above threshold → approval process → approver email |

---

## 9. OCC (headless / Spartacus) user

### 9.1 URLs

| URL | Meaning |
|---|---|
| `/occ/v2/{site}/users/current` | The user from the access token |
| `/occ/v2/{site}/users/anonymous/carts/{guid}` | Anonymous cart by guid |
| `/occ/v2/{site}/users/{uid}` | Another user; only for `ROLE_TRUSTED_CLIENT` / `ROLE_CUSTOMERMANAGERGROUP` (ASM) |
| `POST /users` | Register (client-credentials token) |
| `POST /users/anonymous/carts/{guid}/email` | Guest checkout email |

### 9.2 Request flow

```
Spartacus ─(Bearer token)─▶ /occ/v2/electronics/users/current/carts
   │
   ├─ OAuth2 filter: token → authentication (username + ROLE_*)
   ├─ BaseSiteMatchingFilter: site, catalog versions
   ├─ UserMatchingFilter: path "current" → session.user = token user
   │                      path uid ≠ token user → only if trusted/manager role
   ├─ CartMatchingFilter: cart from path
   └─ Controller @Secured → Facade → Service
```

### 9.3 Login and cart merge in Spartacus

1. Spartacus gets a token with the password grant (or a newer flow, depending on version).
2. It calls the carts endpoint with `oldCartId` (anonymous guid) and `toMergeCartGuid` → `CommerceCartService` merges.
3. The token, not a session, identifies the user on every call.

---

## 10. Custom attributes on the user (step by step)

### 10.1 Choose the right model

| Need | Use |
|---|---|
| One more field on every customer (e.g. `loyaltyTier`) | **Add an attribute** to `Customer` with `autocreate="false" generate="false"` |
| A different kind of customer with its own behaviour | **Subtype** `extends Customer` (same `users` table) |
| A list of things per customer (e.g. loyalty transactions) | **New item type + one-to-many relation** |
| A value computed from other data (e.g. age from birthday) | **Dynamic attribute** with an `attributeHandler` (not stored) |

### 10.2 items.xml

```xml
<enumtypes>
    <enumtype code="LoyaltyTier" autocreate="true" generate="true">
        <value code="SILVER"/>
        <value code="GOLD"/>
        <value code="PLATINUM"/>
    </enumtype>
</enumtypes>

<itemtypes>
    <itemtype code="Customer" autocreate="false" generate="false">
        <attributes>
            <attribute qualifier="loyaltyTier" type="LoyaltyTier">
                <persistence type="property"/>
                <modifiers optional="true"/>
            </attribute>
            <attribute qualifier="birthDate" type="java.util.Date">
                <persistence type="property"/>
            </attribute>
            <attribute qualifier="age" type="java.lang.Integer">
                <persistence type="dynamic" attributeHandler="customerAgeAttributeHandler"/>
                <modifiers write="false"/>
            </attribute>
        </attributes>
    </itemtype>
</itemtypes>
```

Then: `ant all` → HAC **Update** (select only your extension's project data if needed) → `CustomerModel.getLoyaltyTier()` exists, column added to `users`.

### 10.3 Dynamic attribute handler

```java
public class CustomerAgeAttributeHandler extends AbstractDynamicAttributeHandler<Integer, CustomerModel> {
    @Override
    public Integer get(CustomerModel customer) {
        Date birth = customer.getBirthDate();
        return birth == null ? null
             : Period.between(birth.toInstant().atZone(ZoneId.systemDefault()).toLocalDate(),
                              LocalDate.now()).getYears();
    }
}
```

```xml
<bean id="customerAgeAttributeHandler" class="com.my.core.attribute.CustomerAgeAttributeHandler"/>
```

### 10.4 Expose to the storefront (Data + populator)

`mycommercefacades-beans.xml`:

```xml
<bean class="de.hybris.platform.commercefacades.user.data.CustomerData">
    <property name="loyaltyTier" type="String"/>
</bean>
<bean class="de.hybris.platform.commercefacades.user.data.RegisterData">
    <property name="birthDate" type="java.util.Date"/>
</bean>
```

Populator:

```java
public class LoyaltyCustomerPopulator implements Populator<CustomerModel, CustomerData> {
    @Override
    public void populate(CustomerModel source, CustomerData target) {
        if (source.getLoyaltyTier() != null) {
            target.setLoyaltyTier(source.getLoyaltyTier().getCode());
        }
    }
}
```

Add it to the existing converter without overriding it:

```xml
<bean id="loyaltyCustomerPopulator" class="com.my.facades.populators.LoyaltyCustomerPopulator"/>

<bean parent="modifyPopulatorList">
    <property name="list" ref="customerConverter"/>
    <property name="add" ref="loyaltyCustomerPopulator"/>
</bean>
```

### 10.5 Save it (registration / profile)

Extend the facade and redefine the alias:

```java
public class MyCustomerFacade extends DefaultCustomerFacade {
    @Override
    protected void setCommonPropertiesForRegister(RegisterData data, CustomerModel customer) {
        super.setCommonPropertiesForRegister(data, customer);
        customer.setBirthDate(data.getBirthDate());
        customer.setLoyaltyTier(LoyaltyTier.SILVER);
    }
}
```

```xml
<alias name="myCustomerFacade" alias="customerFacade"/>
<bean id="myCustomerFacade" class="com.my.facades.MyCustomerFacade" parent="defaultCustomerFacade"/>
```

Then add the field to `RegisterForm`, the JSP/tag, and the validator.

### 10.6 Expose in OCC

```xml
<!-- *-beans.xml in your occ extension -->
<bean class="de.hybris.platform.commercewebservicescommons.dto.user.UserWsDTO">
    <property name="loyaltyTier" type="String"/>
</bean>
```

Add `loyaltyTier` to the `UserWsDTO` field-level mapping (DEFAULT/FULL) so it appears in the response.

### 10.7 Make it production ready

| Item | How |
|---|---|
| Validation | `ValidateInterceptor<CustomerModel>` (e.g. birthDate not in future) |
| Default values | `PrepareInterceptor` or `defaultvalue` in items.xml |
| Backoffice | `*-backoffice-config.xml`: add the attribute to the Customer editor area |
| Data | ImpEx with `INSERT_UPDATE Customer;uid[unique=true];loyaltyTier(code)` |
| Index | Add a DB index in items.xml if you search by it |
| Integration | Add it to the Integration Object if it goes to CRM/ERP |
| GDPR | If personal data, include it in export/erase logic |

### 10.8 Override an OOTB user service

Never edit platform code. Extend the default class and redefine the alias:

```xml
<alias name="myCustomerAccountService" alias="customerAccountService"/>
<bean id="myCustomerAccountService" class="com.my.core.MyCustomerAccountService"
      parent="defaultCustomerAccountService"/>
```

---

## 11. End-to-end user activity (the full story)

| # | Moment | What Hybris does | Main services |
|---|---|---|---|
| 1 | First visit | New HttpSession + JaloSession, user = `anonymous`, site/catalogs/language/currency set by filters | Filters, `SessionService`, `CMSSiteService` |
| 2 | Browse | Product search (Solr) and PDP; prices from the anonymous price group; CMS restrictions evaluated | Solr facades, price factory, `CMSRestrictionService` |
| 3 | Add to cart | Session cart created for anonymous; cart guid cookie | `CommerceCartService`, `CartService` |
| 4 | Register / login | Spring Security authenticates; session id changed; `session.user = customer` | `CoreUserDetailsService`, `CustomerFacade` |
| 5 | After login | Language/currency restored; price group changes → prices may change; carts merged | `StoreSessionFacade`, price factory, `CommerceCartService` |
| 6 | Personal content | CMS group restrictions, personalization segments | CMS, cxservices |
| 7 | Checkout | Hard login check; addresses, delivery, payment | `CheckoutFacade`, `CustomerAccountService` |
| 8 | Place order | Cart → Order; `OrderPlacedEvent`; order process; email; export to ERP | `CommerceCheckoutService`, `BusinessProcessService` |
| 9 | My Account | Order history (search restriction: own orders only), addresses, consents | `CustomerAccountService`, `ConsentService` |
| 10 | Logout / timeout | Session invalidated; back to anonymous | Spring Security |
| 11 | Close account | Login disabled; retention jobs anonymise / delete | Retention framework |

---

## 12. Common production issues (good for "tell me a problem")

| Problem | Cause | Fix |
|---|---|---|
| Customer cannot see own orders in OCC | Search restriction query wrong, or the cronjob user context | Check restriction; test in HAC FlexibleSearch as that user |
| User added to a group but OCC still says 403 | Roles are computed at login/token time | New token / re-login |
| Wrong price after login | User price group not set on user/group, or price cached in CDN | Check `UPG`; fix CDN cache keys |
| Same email registered twice with different case | uid not lowercased in a custom flow | Always lowercase uid; keep `originalUid` |
| Guest checkout email "already exists" | Custom code used plain email as uid | Use `guid\|email` for guests |
| Session memory too high | Big objects stored in session | Store ids only |
| User sees another user's data | Personal page cached in CDN / shared Spring cache | `NO_CACHE`/`PRIVATE`, per-user keys |
| Job cannot read customer data | Search restrictions apply to the job user | Run as admin or disable restrictions in `executeInLocalView` |
| After uid change, user is logged out or errors | Security context still holds the old username | Refresh authentication after `changeUid` |
| Login brute-force lock affects real users | Low threshold | Tune threshold; add captcha; unlock flow |

---

## 13. HAC Groovy scripts to practise

```groovy
// Who is the current user in HAC?
userService.currentUser.uid

// Find a customer and its groups
def c = userService.getUserForUID('john@mail.com')
println c.itemtype + ' ' + c.type + ' ' + c.groups*.uid

// Is the customer in a group (including sub-groups)?
userService.isMemberOfGroup(c, userService.getUserGroupForUID('customergroup'))

// Run a query as this customer (restrictions applied)
sessionService.executeInLocalView(new de.hybris.platform.servicelayer.session.SessionExecutionBody() {
    Object execute() {
        flexibleSearchService.search('SELECT {pk} FROM {Order}').result.size()
    }
}, c)
```

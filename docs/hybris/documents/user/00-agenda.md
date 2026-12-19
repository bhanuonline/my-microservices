# User in SAP Commerce (Hybris): Agenda from Start to End

## Why this topic matters

Almost every feature in SAP Commerce depends on **who the current user is**:

- what price they see (user price group)
- which products and CMS components they can see (catalog visibility, CMS restrictions)
- which cart they own (session cart, anonymous cart, saved cart)
- which orders and addresses they can read (search restrictions)
- whether they can log in at all (storefront, Backoffice, OCC, ASM)

In interviews this is a favourite area because it touches the **type system, session, security, cache, restrictions and storefront** all at once. A typical question is:

> *"An anonymous user adds two products to the cart and then logs in. Walk me through everything that happens inside Hybris."*

By the end of this agenda you should be able to answer that whole chain without gaps.

```
  Anonymous visit ──▶ Browse ──▶ Add to cart ──▶ Login / Register ──▶ Cart merge
        │                                              │
        ▼                                              ▼
  JaloSession (user = anonymous)              Spring Security + CoreUserDetailsService
  language, currency, site, catalogs          session.user = customer
                                                       │
  My Account ◀── Checkout (hard login) ◀── Price by user group ◀──┘
        │
        ▼
  Order placed ──▶ Events ──▶ Business process ──▶ Email
        │
        ▼
  Logout / session timeout / account close (GDPR retention)
```

---

## Files in this topic

| # | File | Focus |
|---|------|-------|
| 00 | [00-agenda.md](00-agenda.md) | This file: the study order |
| 01 | [01-user-deep-dive.md](01-user-deep-dive.md) | Full deep dive: type model, user types, identification, services, session, cache, restrictions, storefront, OCC, custom attributes, end-to-end activity |
| 02 | [02-user-interview-scenarios.md](02-user-interview-scenarios.md) | 30-second answer, 2-minute project story, scenario-based questions with answers, rapid-fire table |

---

## Stepwise agenda (study in this order)

### Part A — The user data model (deep dive §1–§2)

| Step | Topic | Outcome |
|------|-------|---------|
| A1 | `Principal` → `User` / `PrincipalGroup` hierarchy | Draw the type tree from memory |
| A2 | `Customer`, `Employee`, `B2BCustomer`, `UserGroup`, `B2BUnit` | Know which type is used where |
| A3 | Special users: `admin`, `anonymous` | Explain why anonymous is a real Customer row |
| A4 | Customer types: REGISTERED, GUEST (enum `CustomerType`) | Explain guest uid format `guid\|email` |
| A5 | Groups: `customergroup`, `employeegroup`, `admingroup`, `asagentgroup`, B2B groups | Map groups to permissions |
| A6 | DB tables: `users`, `usergroups`, `pgrels` | Answer "where is a customer stored" |

### Part B — How Hybris identifies the user (deep dive §3)

| Step | Topic | Outcome |
|------|-------|---------|
| B1 | `UserService.getCurrentUser()` and the session | Know where "current user" comes from |
| B2 | `isAnonymousUser`, `isAdmin`, `isMemberOfGroup`, `instanceof` | Identify user type in code |
| B3 | Groups → Spring Security authorities (`ROLE_CUSTOMERGROUP`) | Explain `@Secured` in OCC |
| B4 | Storefront vs Backoffice vs OCC vs ASM identification | Know which login uses which check |

### Part C — Services around the user (deep dive §4)

| Step | Topic | Outcome |
|------|-------|---------|
| C1 | Layering: Controller → `CustomerFacade` → `CustomerAccountService` → `UserService` → `ModelService` | Draw the layers |
| C2 | Every service touched by user activity (cart, price, address, order, consent, email, ASM...) | Answer "how many services are impacted" |
| C3 | Events + business processes (register, forgot password, change uid) | Explain email sending |

### Part D — Session (deep dive §5)

| Step | Topic | Outcome |
|------|-------|---------|
| D1 | `HttpSession` vs `JaloSession` vs `SessionService` | Explain the three "sessions" |
| D2 | What is stored in the session (user, cart, language, currency, catalog versions, price groups) | List session attributes |
| D3 | Storefront filter chain that fills the session | Name the filters |
| D4 | Login, session fixation, timeout, logout | Explain life of a session |
| D5 | `executeInLocalView`, session failover (Spring Session), OCC statelessness | Answer cluster/session questions |

### Part E — Cache (deep dive §6)

| Step | Topic | Outcome |
|------|-------|---------|
| E1 | Region cache: entity, query, type system | Explain how a Customer model is cached |
| E2 | Cluster invalidation | Explain "user updated on node 1, node 2 sees old data" |
| E3 | Session-level data vs cache | Know what is not cache |
| E4 | HTTP / CDN / OCC `@CacheControl` for user pages | Never cache personal pages publicly |

### Part F — Restrictions and access (deep dive §7)

| Step | Topic | Outcome |
|------|-------|---------|
| F1 | Search restrictions (`SearchRestriction`) | Write one in ImpEx |
| F2 | Type / attribute permissions (user rights, Backoffice) | Explain read/change/create/remove |
| F3 | Catalog version read/write principals | Explain product visibility per user |
| F4 | CMS restrictions (user, user group, time, catalog) | Show different banners per user |
| F5 | Disabling restrictions safely | Use `executeInLocalView` correctly |

### Part G — Storefront user flows (deep dive §8)

| Step | Topic | Outcome |
|------|-------|---------|
| G1 | Registration flow end to end | Walk through the code |
| G2 | Login flow: `AcceleratorAuthenticationProvider`, success handler, cart merge | Walk through the code |
| G3 | Soft login vs hard login (remember-me, GUID cookie, `@RequireHardLogIn`) | Explain why checkout asks for password again |
| G4 | Guest checkout and guest → registered | Explain the uid trick |
| G5 | Forgot password (secure token), change email, change password | Explain token flow |
| G6 | Logout, brute-force lock, account close / GDPR | Cover the end of the lifecycle |
| G7 | ASM (agent emulates customer) and B2B user specifics | Answer advanced questions |

### Part H — OCC (headless) user (deep dive §9)

| Step | Topic | Outcome |
|------|-------|---------|
| H1 | `/users/current`, `/users/anonymous`, `/users/{uid}` | Read OCC user URLs |
| H2 | OAuth2 token → user → `UserMatchingFilter` | Explain how OCC finds the user |
| H3 | Register, guest, cart merge in Spartacus | Map storefront flows to OCC |

### Part I — Customising the user (deep dive §10)

| Step | Topic | Outcome |
|------|-------|---------|
| I1 | Add a custom attribute to `Customer` in `items.xml` | Do it from memory |
| I2 | Attribute vs subtype vs relation vs dynamic attribute | Choose correctly |
| I3 | Expose it: `beans.xml` → populator → facade → controller / WsDTO | Full stack |
| I4 | Save it at registration / profile update (reverse populator) | Full stack |
| I5 | Interceptors, validation, Backoffice config, ImpEx | Production-ready |
| I6 | Override OOTB user services safely (alias) | Never touch platform code |

### Part J — End-to-end user activity (deep dive §11) and interview (file 02)

| Step | Topic | Outcome |
|------|-------|---------|
| J1 | Full timeline: first visit → order → logout → GDPR | Tell the whole story |
| J2 | Common production issues and how to debug them | Answer "tell me a problem you solved" |
| J3 | Scenario questions (file 02) | Practise spoken answers |

---

## How to study

1. Read `01-user-deep-dive.md` one part per day (A → J).
2. After each part, open HAC → Console → Groovy and try the small scripts in that section.
3. Close the file and draw the diagrams from memory.
4. Practise `02-user-interview-scenarios.md` out loud. Keep each answer under 2 minutes.

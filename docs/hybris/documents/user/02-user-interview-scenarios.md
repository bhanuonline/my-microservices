# User in SAP Commerce (Hybris): Interview Answers and Scenarios

## 30-second answer

> "In SAP Commerce every user is a Principal. Users are mainly Customers, Employees and, in B2B, B2BCustomers, and groups are Principals too. Almost everything is driven by group membership: login rights, prices through user price groups, search restrictions, CMS restrictions and OCC roles like ROLE_CUSTOMERGROUP. The current user lives in the Hybris session, and UserService.getCurrentUser() reads it. Before login it is the shared 'anonymous' customer. After login, Spring Security sets the real customer, the language and currency are restored, and the anonymous cart is merged. For custom data I add attributes to Customer in items.xml, then expose them with a populator and save them through an extended facade."

## 2-minute project story

> "In my project we added a loyalty programme. I added `loyaltyTier` and `birthDate` to the `Customer` type with `autocreate=false`, so no new table was needed, plus a dynamic `age` attribute with an attribute handler. I extended `DefaultCustomerFacade` to set the tier at registration and redefined the `customerFacade` alias. To show it, I added the field to `CustomerData` in beans.xml and a populator added to `customerConverter` through `modifyPopulatorList`, and for Spartacus I added it to `UserWsDTO` and the field-level mapping.
>
> Gold customers needed different prices and a special banner. We put them in `goldcustomergroup`, gave that group a user price group, and used a `CMSUserGroupRestriction` on the banner. One production issue: after a nightly job moved users into the gold group, Spartacus users still got the old prices and 403s on a new endpoint. The cause was that roles and the session price group are set at login and token time, so we forced a token refresh after the tier change. A second issue was that the tier-calculation CronJob could not see some orders because of search restrictions. We ran that part in `sessionService.executeInLocalView` with restrictions disabled and returned only the totals."

---

## Scenario-based questions

### Section 1 — User model and types

**Q1. How many types of users are there in Hybris?**
By item type: `Customer`, `Employee`, `B2BCustomer` (all subtypes of `User`), and groups: `UserGroup`, `B2BUnit` (subtypes of `PrincipalGroup`). By role: anonymous, guest, registered, B2B roles (buyer, approver, manager, admin), employee/Backoffice, ASM agent, admin, and technical integration users.

**Q2. Why is `anonymous` a real Customer row and not just "null"?**
So every piece of code can always call `getCurrentUser()` and get a real model. Carts, prices, restrictions and CMS restrictions all work the same way. All anonymous visitors share this one row; their carts are told apart by the cart guid stored in a cookie.

**Q3. How do you tell a guest from a registered customer?**
`CustomerModel.getType()` is `CustomerType.GUEST`, and the uid has the form `<guid>|email`. The guid lets the same email check out as a guest many times.

**Q4. Should I create `LoyaltyCustomer extends Customer` or add attributes to Customer?**
Add attributes when every customer may have the field. Create a subtype only if it is really a different kind of customer with its own behaviour. Both are stored in the `users` table. A subtype makes ImpEx, OCC and existing code (which creates plain `CustomerModel`) harder, so the attribute is usually the better choice.

**Q5. Where is a customer stored in the database?**
`users` table (all User subtypes, the type PK tells them apart). Groups are in `usergroups`, and memberships are in `pgrels`.

### Section 2 — Identification and security

**Q6. How does Hybris know which user is making the request?**
Storefront: Spring Security session → Hybris session attribute `user`. OCC: the OAuth token → `UserMatchingFilter` sets the session user for that request. In code: `userService.getCurrentUser()`.

**Q7. How does a group become `ROLE_CUSTOMERGROUP`?**
`CoreUserDetailsService` loads the user's groups (with parent groups) and builds authorities as `ROLE_` + the group uid in upper case.

**Q8. A user was added to a new group, but OCC still returns 403. Why?**
Authorities are built at login / token creation time. The old token still has the old roles. The user must get a new token (log in again).

**Q9. Can an employee log in to the Accelerator storefront?**
Not with admin rights: `AcceleratorAuthenticationProvider` rejects admin-group members. Staff use ASM to act for customers instead.

**Q10. How do you check in code whether the user is in a group, including sub-groups?**
`userService.isMemberOfGroup(user, group)`, which also checks nested groups. Do not compare `user.getGroups()` directly, because that list holds only direct groups.

**Q11. How is the password stored?**
As a hash in `encodedPassword`, with the encoder name in `passwordEncoding`. Set it with `userService.setPassword(user, plain, encoding)`, never by hand. Modern versions use `pbkdf2`. Old `md5` users can be re-encoded at their next login.

### Section 3 — Session

**Q12. What is the difference between HttpSession, JaloSession and SessionService?**
HttpSession is the servlet session (`JSESSIONID`). JaloSession is the Hybris session context stored inside it. SessionService is the ServiceLayer API you use in code.

**Q13. What does the Hybris session hold?**
User, language, currency, cart, site/store, session catalog versions, price/discount/tax groups, the restriction-disable flag, and custom attributes.

**Q14. Walk me through what happens when an anonymous user with a cart logs in.**
1. Spring Security posts to `/j_spring_security_check`.
2. `AcceleratorAuthenticationProvider` checks brute force, loads the user (`CoreUserDetailsService`), checks the password and `loginDisabled`.
3. The session id is changed (session fixation protection).
4. `StorefrontAuthenticationSuccessHandler` calls `customerFacade.loginSuccess()`: session user = customer, language and currency restored, price groups updated.
5. The anonymous cart is merged with the customer's last saved cart (`CommerceCartService` merge).
6. The secure GUID cookie is set for hard login, then the user is redirected.
7. Prices can change now because the user price group is different.

**Q15. A job must read all customers' orders, but it gets only some. Fix it.**
Search restrictions are applied for the job user. Run the job as admin, or wrap the query in `sessionService.executeInLocalView(...)` and call `searchRestrictionService.disableSearchRestrictions()` inside it.

**Q16. Does `executeInLocalView` make the logged-in user an admin?**
No. It copies the session context for that block only. After the block, the real session is unchanged.

**Q17. We have 4 nodes. A user loses the cart when a node goes down. What do you do?**
Sticky sessions alone lose the session on node failure. Enable session failover (Spring Session storing sessions in the DB) for the storefront extension, keep session data small and serialisable, and remember that carts are in the DB anyway: the cart can be restored from the cookie guid (anonymous) or the user's saved cart.

**Q18. Session memory is growing fast. What do you check?**
Custom code that puts big objects (product lists, full models, search results) in the session. Store ids instead. Also check bots creating many sessions and the session timeout.

**Q19. Is OCC stateful?**
It is designed to be stateless: the user comes from the token, the cart from the URL. A Hybris session is created per request, but you should not keep state in it between calls.

### Section 4 — Cache

**Q20. How is a Customer cached?**
In the region cache: the entity cache by PK, and FlexibleSearch results (e.g. "find by uid") in the query cache. A save invalidates the entries locally and on other nodes through cluster invalidation messages.

**Q21. Someone updated customers with a direct SQL script and the storefront shows old data. Why?**
The cache did not get invalidation events. Clear the cache in HAC, and never update Hybris tables directly. Use ImpEx or services.

**Q22. User A saw user B's name in the header. What happened?**
A personal page or fragment was cached in a shared cache (CDN or Spring cache without a user key). Mark personal pages and OCC user endpoints `NO_CACHE` / `PRIVATE`, and load user parts with separate uncached calls.

**Q23. Prices are different per user group. Can we cache the product page in the CDN?**
Only if the cache key includes the price group, or if the price is loaded separately (an uncached AJAX/OCC call). Otherwise one group would see another group's price.

### Section 5 — Restrictions

**Q24. How do you make customers see only their own orders?**
A `SearchRestriction` on type `Order` for `customergroup` with query `{user} = ?session.user`. OOTB DAOs also filter by user, but the restriction protects every FlexibleSearch.

**Q25. My search restriction does not work. Why could that be?**
- The session user is admin (admin is never restricted).
- The code uses `modelService.get(pk)`, a relation getter, or Solr (not FlexibleSearch).
- Restrictions are disabled in the session.
- `active=false`, or the principal is not in the user's groups.

**Q26. Difference between search restrictions, user rights and CMS restrictions?**
Search restriction = which rows a FlexibleSearch returns. User rights = what a principal may read/change/create/remove on a type or attribute (mostly Backoffice). CMS restriction = whether a CMS component/page is shown to the current user.

**Q27. Show a "Free shipping for Gold" banner only to gold customers.**
Create the banner component and add a `CMSUserGroupRestriction` with `goldcustomergroup`. No code is needed.

**Q28. B2B buyers must see only products allowed for their unit.**
A search restriction on `Product` for `b2bcustomergroup` that joins to the allowed-products data of the session user's unit, or separate catalogs with `readPrincipals` per unit group. Also filter Solr results, because search restrictions do not apply to Solr.

### Section 6 — Storefront flows

**Q29. Explain registration end to end.**
Controller validates `RegisterForm` → `customerFacade.register(RegisterData)` → new `CustomerModel` with lowercase uid → `customerAccountService.register()` checks unique uid, encodes the password, saves, publishes `RegisterEvent` → listener starts `customerRegistrationEmailProcess` → email. Then `AutoLoginStrategy` logs the user in.

**Q30. Why does checkout ask for the password again when "remember me" was used?**
Remember-me is a soft login. Checkout and My Account have `@RequireHardLogIn`, which compares the secure GUID cookie with the session. With only remember-me, the GUID is missing, so the user is sent to login.

**Q31. How does forgot password work, and how is it secured?**
`SecureTokenService` creates an encrypted token with the uid and time. It is stored in `customer.token` and sent by email (`ForgottenPwdEvent`). On reset, the token is decrypted, checked for expiry and compared with the stored one, and then cleared. So it works only once and only for a limited time.

**Q32. Guest wants to create an account after placing an order.**
`customerFacade.changeGuestToCustomer(password, orderGuid)`: the uid becomes the plain email, the type becomes REGISTERED, and the order stays with the same customer.

**Q33. How does a customer change their email?**
`customerFacade.changeUid(newEmail, password)` checks the password and that the new uid is unique, then publishes `ChangeUIDEvent`. The Spring Security context must be refreshed with the new username, or the next request fails.

**Q34. How do you stop brute-force login attacks?**
OOTB, the accelerator brute-force counter disables login after N failed attempts. Add captcha, rate limits at the WAF/CDN, and an unlock flow (support or forgot password).

**Q35. How does ASM work?**
An employee in `asagentgroup` logs in to ASM and emulates a customer. The session user becomes the customer, so every service behaves as if the customer were logged in. The agent is kept in the ASM session for audit. In OCC, the agent uses `ROLE_CUSTOMERMANAGERGROUP` and calls `/users/{customerUid}/...`.

**Q36. How do you close an account in a GDPR-friendly way?**
`closeAccount` disables login and sets a deactivation date. The retention framework (cleanup jobs and hooks) later anonymises or deletes personal data such as addresses and payment info, while keeping the orders needed for legal and accounting reasons.

### Section 7 — Customisation

**Q37. Add a `loyaltyTier` field to customer and show it in Spartacus. List every step.**
1. `items.xml`: attribute on `Customer` (`autocreate="false" generate="false"`).
2. `ant all`, then HAC Update.
3. `beans.xml`: `CustomerData.loyaltyTier`.
4. Populator added to `customerConverter` with `modifyPopulatorList`.
5. `UserWsDTO.loyaltyTier` plus the field-level mapping.
6. Saving: extended `DefaultCustomerFacade` (alias) or a reverse populator.
7. Backoffice editor config, ImpEx, interceptor for validation.
8. Integration Object if it goes to CRM.

**Q38. Dynamic vs persistent attribute: when do you use each?**
Dynamic when the value is computed (age from birth date, full name). It is not stored and cannot be used in FlexibleSearch. Persistent when you must search, sort or index by it.

**Q39. How do you change OOTB registration behaviour without editing platform code?**
Extend `DefaultCustomerFacade` or `DefaultCustomerAccountService`, override the method, and redefine the Spring alias (`customerFacade` / `customerAccountService`) in your extension's `spring.xml`.

**Q40. How do you validate a custom customer attribute everywhere (storefront, OCC, ImpEx, Backoffice)?**
A `ValidateInterceptor<CustomerModel>` registered with an `InterceptorMapping`. It runs on every `modelService.save()`, whatever the channel. Form validators only protect one channel.

---

## Rapid-fire follow-ups

| Question | Short answer |
|---|---|
| Base type of all users and groups? | `Principal` |
| Is a group a Principal? | Yes, so groups can be in groups |
| Get current user? | `userService.getCurrentUser()` |
| Anonymous check? | `userService.isAnonymousUser(user)` / `customerFacade.isAnonymousUser()` |
| Guest uid format? | `<guid>\|email` |
| Customer type enum? | `CustomerType` (REGISTERED, GUEST) |
| Table for users? | `users`; groups in `usergroups`; memberships in `pgrels` |
| Group → role? | `ROLE_` + uid in upper case, built at login |
| Block a user? | `loginDisabled = true` |
| Password set? | `userService.setPassword(user, pwd, encoding)` |
| Who skips search restrictions? | admin, or code inside a disabled-restrictions local view |
| Restriction session param? | `?session.user` |
| Show component per group? | `CMSUserGroupRestriction` |
| Price per customer group? | User price group (`UPG`) on user or group |
| Soft vs hard login? | Remember-me vs password typed in this session; `@RequireHardLogIn` |
| Cart for anonymous? | Session cart + guid cookie (`CartRestorationFilter`) |
| Cart merge at login? | `CommerceCartService` merge, called from the login success flow |
| Registration email? | `RegisterEvent` → listener → business process |
| Forgot password security? | `SecureTokenService` encrypted, time-limited, single-use token |
| OCC other user's data? | Only `ROLE_TRUSTED_CLIENT` / `ROLE_CUSTOMERMANAGERGROUP` |
| Add field to customer? | items.xml attribute, `autocreate=false generate=false` |
| Add field to response? | beans.xml + populator via `modifyPopulatorList` |
| Override service? | Extend default class + redefine alias |
| Validate on every save? | `ValidateInterceptor` |
| Cache user pages in CDN? | No: `NO_CACHE` / `PRIVATE` |

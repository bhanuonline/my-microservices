# 17. OAuth2 and OCC Security

## What is OAuth2 in SAP Commerce?

Every OCC call (except a few public ones) must carry an **access token**. SAP Commerce ships its **own OAuth2 Authorization Server** (the `oauth2` extension, web root `/authorizationserver`). The OCC web app acts as the **Resource Server**: it validates the token and turns it into a Spring Security `Authentication` with roles.

```
            (1) credentials / grant                   (3) Bearer token
┌──────────┐ ─────────────────────▶ ┌─────────────────────────┐
│  Client  │                        │ Authorization Server    │
│ (Spartac │ ◀──── (2) access_token │ /authorizationserver    │
│ us, app) │       + refresh_token  │ (oauth2 extension)      │
└────┬─────┘                        └───────────┬─────────────┘
     │ (3) Authorization: Bearer <token>        │ shared token store (DB)
     ▼                                          ▼
┌───────────────────────────────────────────────────────────┐
│ Resource Server = /occ/v2 (commercewebservices)          │
│ validate token → user + authorities → @Secured checks    │
└───────────────────────────────────────────────────────────┘
```

---

## 1. OAuth2 Refresher

| Term | In SAP Commerce |
|------|-----------------|
| **Resource Owner** | The customer (or employee) who owns the data |
| **Client** | The app calling the API, e.g. `mobile_android`, `spartacus_client`, `asm`, an integration client. Stored as `OAuthClientDetails` |
| **Authorization Server** | `/authorizationserver` (oauth2 extension) |
| **Resource Server** | `/occ/v2` (and other web apps protected by OAuth, e.g. `odata2webservices` when configured) |
| **Access token** | Short-lived bearer token (opaque by default) |
| **Refresh token** | Long-lived; exchanged for a new access token |
| **Scope** | A label on what the token may do (e.g. `basic`, `openid`) |
| **Authorities (roles)** | `ROLE_CLIENT`, `ROLE_TRUSTED_CLIENT`, `ROLE_CUSTOMERGROUP`... used by `@Secured` |
| **Grant type** | How the token is obtained: password, client_credentials, authorization_code, refresh_token |

### Authentication vs Authorization

- **Authentication**: *who are you?* (username/password, client secret)
- **Authorization**: *what may you do?* (roles/scopes checked by `@Secured`)

OAuth2 is a **delegated authorization** framework. OpenID Connect (OIDC) adds identity (the ID token) on top. Commerce supports `openid` scope in newer versions.

---

## 2. Extensions and Endpoints

| Extension | Role |
|-----------|------|
| `oauth2` | Item types (`OAuthClientDetails`, token items), token services, the `/authorizationserver` web module |
| `authorizationserver` (newer releases) | Separated authorization server web extension in recent versions |
| `commercewebservices` | Resource server configuration for OCC (`security` spring config) |
| `assistedservicewebservices` | ASM-specific OCC endpoints, uses trusted client tokens |

| Endpoint | Purpose |
|----------|---------|
| `POST /authorizationserver/oauth/token` | Issue a token (all grant types) |
| `GET /authorizationserver/oauth/authorize` | Authorization code flow: login + consent page |
| `POST /authorizationserver/oauth/revoke` | Revoke a token (logout) |
| `/authorizationserver/oauth/check_token` (if enabled) | Introspection |
| `/.well-known/openid-configuration`, `jwks` (OIDC-enabled versions) | OIDC discovery |

---

## 3. `OAuthClientDetails`: Configuring a Client

Every client application is a row of item type `OAuthClientDetails`.

| Attribute | Meaning | Example |
|-----------|---------|---------|
| `clientId` | Unique client id | `mobile_android` |
| `clientSecret` | Secret (stored **encoded** in recent versions) | `secret` |
| `resourceIds` | Which resource servers the token is valid for | `hybris` |
| `authorizedGrantTypes` | Allowed grants | `password,refresh_token,client_credentials` |
| `scope` | Allowed scopes | `basic,openid` |
| `authorities` | Roles given to **client-only** tokens (client_credentials) | `ROLE_CLIENT` or `ROLE_TRUSTED_CLIENT` |
| `registeredRedirectUri` | Allowed redirect URIs (authorization_code) | `https://shop.com/callback` |
| `accessTokenValiditySeconds` | Access token TTL | `3600` |
| `refreshTokenValiditySeconds` | Refresh token TTL | `2592000` |
| `autoApprove` | Skip the consent screen | `true` |

### ImpEx

```impex
INSERT_UPDATE OAuthClientDetails ; clientId[unique=true] ; resourceIds ; scope        ; authorizedGrantTypes                                   ; authorities        ; clientSecret ; registeredRedirectUri                          ; accessTokenValiditySeconds ; refreshTokenValiditySeconds
                                 ; mobile_android        ; hybris      ; basic        ; authorization_code,refresh_token,password,client_credentials ; ROLE_CLIENT ; secret       ; http://localhost:9001/authorizationserver/oauth2_callback ; 43200 ; 2592000
                                 ; trusted_client        ; hybris      ; extended     ; authorization_code,refresh_token,password,client_credentials ; ROLE_TRUSTED_CLIENT ; secret ;                                     ; 3600 ; 86400
                                 ; asm                   ; hybris      ; basic,openid ; password,refresh_token                                  ; ROLE_CLIENT,ROLE_TRUSTED_CLIENT ; secret ;                  ; 3600 ; 86400
```

> **Production rule:** never ship `secret` as a secret. Use different clients per channel (web, iOS, Android, integration), store secrets in CCv2 environment properties or ImpEx with secure values, and grant only the grant types each client needs.

### Public vs confidential clients

| Type | Example | Can keep a secret? | Recommended grant |
|------|---------|--------------------|-------------------|
| Confidential | Server-side BFF, integration middleware, CPI | Yes | client_credentials, authorization_code |
| Public | Browser SPA (Spartacus), mobile app | No (the secret is visible in JS/APK) | authorization_code + **PKCE** |

---

## 4. Grant Types in Detail

### 4.1 Client Credentials: *the app itself, no user*

Used for anonymous/guest actions and server-to-server calls.

```bash
curl -k -X POST https://localhost:9002/authorizationserver/oauth/token \
  -d grant_type=client_credentials -d client_id=mobile_android -d client_secret=secret
```

```json
{ "access_token": "pP0vC3...", "token_type": "bearer", "expires_in": 43199, "scope": "basic" }
```

- Authorities = the client's `authorities` (e.g. `ROLE_CLIENT`)
- No refresh token
- OCC usage: `users/anonymous/carts`, guest checkout, register a user (`POST /users`)

### 4.2 Resource Owner Password: *the user gives a password to the app*

```bash
curl -k -X POST https://localhost:9002/authorizationserver/oauth/token \
  -d grant_type=password -d client_id=mobile_android -d client_secret=secret \
  -d username=keenreviewer1@hybris.com -d password=1234
```

```json
{ "access_token": "...", "token_type": "bearer", "refresh_token": "...", "expires_in": 43199, "scope": "basic" }
```

- Authorities = **the user's groups** mapped to roles (`customergroup` → `ROLE_CUSTOMERGROUP`)
- Historically Spartacus's default login flow
- **Deprecated in OAuth 2.1.** Prefer authorization code + PKCE for new projects

### 4.3 Authorization Code (+ PKCE): *the recommended user login*

```
1. App generates code_verifier (random) and code_challenge = BASE64URL(SHA256(verifier))
2. Browser → GET /authorizationserver/oauth/authorize?response_type=code
               &client_id=spartacus&redirect_uri=https://shop.com/callback
               &scope=basic openid&code_challenge=...&code_challenge_method=S256&state=xyz
3. User logs in on the authorization server login page (or the configured IdP)
4. Redirect → https://shop.com/callback?code=AbC123&state=xyz
5. App → POST /oauth/token  grant_type=authorization_code&code=AbC123
          &redirect_uri=...&client_id=spartacus&code_verifier=<verifier>
6. ← access_token (+ refresh_token, + id_token with openid)
```

- The password is never seen by the app
- PKCE protects public clients from authorization code interception
- Works well with external IdPs (SAP Customer Data Cloud/Gigya, Azure AD B2C, Okta) where a **federated login** issues Commerce tokens

### 4.4 Refresh Token

```bash
curl -k -X POST https://localhost:9002/authorizationserver/oauth/token \
  -d grant_type=refresh_token -d client_id=mobile_android -d client_secret=secret \
  -d refresh_token=<refresh_token>
```

Spartacus does this automatically on a 401 `InvalidTokenError` (token interceptor), then retries the request.

### 4.5 Implicit

The token is returned directly in the URL fragment. **Deprecated and insecure**: do not use it.

### Which grant when?

| Scenario | Grant |
|----------|-------|
| Guest browsing / guest cart / register | client_credentials |
| Customer login in an SPA / mobile app | authorization_code + PKCE (legacy: password) |
| Keep the user logged in | refresh_token |
| CPI / middleware calling OCC | client_credentials with a dedicated client |
| ASM agent | password / code with an `asm` client → emulate customers |

---

## 5. Token Storage and Lifecycle

### Where are tokens stored?

By default tokens are **opaque random strings**, and the token data lives in the **database**, so all cluster nodes share it.

| Item type (newer releases) | Stores |
|----------------------------|--------|
| `OAuthAccessToken` | Token id, serialized authentication, client, user, expiry, refresh-token link |
| `OAuthRefreshToken` | Refresh token + authentication |
| `OAuthAuthorizationCode` | Short-lived codes for the code flow |

(Older versions used Spring JDBC token store tables such as `oauth_access_token` / `oauth_refresh_token`.)

### Why does a DB token store matter?

- **Revocation works** (delete the row = token invalid immediately)
- **Cluster-safe:** any node can validate the token
- **Cost:** a DB/cache lookup per request. Commerce caches token lookups to reduce load

### Opaque vs JWT

| | Opaque (default) | JWT (configurable/newer) |
|---|---|---|
| Validation | Lookup in the token store | Signature check, no DB lookup |
| Revocation | Immediate | Hard (wait for expiry, or keep a deny-list) |
| Size | Small | Larger, contains claims |
| Use | Standard OCC | When external services must validate tokens themselves |

### Lifecycle

```
 issue ──▶ use (Bearer) ──▶ expire (accessTokenValiditySeconds)
   │                           │
   │                           └─▶ refresh_token grant ──▶ new access token
   └─▶ revoke (logout) ──▶ row deleted ──▶ 401 on next use
```

- **Logout:** `POST /authorizationserver/oauth/revoke` with `token=<access_token>` (Spartacus does this on logout)
- **Password change / account disable:** revoke the user's tokens (OOTB, a password change removes the tokens)
- **Cleanup:** expired tokens pile up in the table, so schedule a cleanup job for expired tokens to keep the table small

---

## 6. How OCC Validates a Token (Resource Server Flow)

```
Request: GET /occ/v2/electronics/users/current/orders
Header : Authorization: Bearer pP0vC3...
 │
 ▼
Spring Security filter chain (commercewebservices security config)
 │
 ├─ OAuth2 authentication processing filter
 │     extract token → token services → token store lookup
 │     ├─ not found / expired       → 401 InvalidTokenError
 │     ├─ resourceIds mismatch      → 401
 │     └─ ok → OAuth2Authentication(client + user + authorities)
 │             stored in SecurityContextHolder
 │
 ├─ UserMatchingFilter
 │     "current" → principal name from token → userService.setCurrentUser
 │     "{customerId}" → only if authorities include ROLE_TRUSTED_CLIENT / ROLE_CUSTOMERMANAGERGROUP
 │     "anonymous" → anonymous user
 │
 ├─ Controller method @Secured({...})
 │     authority not present → 403 ForbiddenError
 │
 └─ Business logic runs as the resolved user
```

### Security config (simplified idea)

```xml
<!-- commercewebservices security spring config -->
<security:http pattern="/v2/**" entry-point-ref="oauthAuthenticationEntryPoint"
               access-decision-manager-ref="webSecurityAccessDecisionManager"
               create-session="stateless">
    <security:anonymous username="anonymous" granted-authority="ROLE_ANONYMOUS"/>
    <security:intercept-url pattern="/**" requires-channel="https"/>
    <security:custom-filter ref="oauth2ResourceServerFilter" before="PRE_AUTH_FILTER"/>
    <security:access-denied-handler ref="oauthAccessDeniedHandler"/>
</security:http>

<security:global-method-security secured-annotations="enabled"/>
```

Key points: **stateless**, **HTTPS only**, **anonymous allowed** (so public endpoints like product search work without a token), and **method security** with `@Secured`.

---

## 7. Roles and Authorities

| Role | Comes from | Typical use |
|------|-----------|-------------|
| `ROLE_ANONYMOUS` | No token | Public reads (products, CMS) |
| `ROLE_CLIENT` | client_credentials token of a normal client | Anonymous carts, guest checkout, register |
| `ROLE_TRUSTED_CLIENT` | client_credentials token of a **trusted** client | Act on any user (`users/{id}`), back-end integrations, ASM |
| `ROLE_CUSTOMERGROUP` | User belongs to `customergroup` | Own account, own carts and orders |
| `ROLE_CUSTOMERMANAGERGROUP` | User in `customermanagergroup` (ASM agent) | Emulate customers |
| `ROLE_GUEST` | Guest checkout user | Limited guest operations |
| Custom (e.g. `ROLE_B2BADMINGROUP`) | Any user group, by naming convention `ROLE_` + uppercase uid | B2B admin endpoints |

> **Rule:** a user group `xyzgroup` becomes the authority `ROLE_XYZGROUP`. That is how `@Secured("ROLE_CUSTOMERGROUP")` works.

### Typical `@Secured` combinations

```java
// public read
@Secured(...)  // none → anyone, even anonymous

// customer-owned resource
@Secured({ "ROLE_CUSTOMERGROUP", "ROLE_TRUSTED_CLIENT", "ROLE_CUSTOMERMANAGERGROUP" })

// guest cart operations
@Secured({ "ROLE_CLIENT", "ROLE_CUSTOMERGROUP", "ROLE_CUSTOMERMANAGERGROUP", "ROLE_TRUSTED_CLIENT" })

// back-office / integration only
@Secured("ROLE_TRUSTED_CLIENT")
```

---

## 8. Anonymous vs Logged-in User and Cart Merge

### Guest journey

```
1. client_credentials → token (ROLE_CLIENT)
2. POST /users/anonymous/carts             → cart GUID "a1b2-c3d4"
3. POST /users/anonymous/carts/a1b2-c3d4/entries
   (the GUID acts like a secret; anyone with the GUID + a client token can use that anonymous cart)
```

### The user logs in

```
4. password / code grant → token (ROLE_CUSTOMERGROUP)
5. GET  /users/current/carts?savedCartsOnly=false   → does the user already have a cart?
6. POST /users/current/carts?oldCartId=a1b2-c3d4&toMergeCartGuid=<existingUserCartGuid>
   → anonymous entries merged into the user's cart (CommerceCartMergingStrategy)
   → anonymous cart removed
```

If there is no existing user cart, `oldCartId` alone **restores** the anonymous cart under the user.

### Guest checkout

```
PUT /users/anonymous/carts/{guid}/email?email=guest@mail.com
→ a guest customer is created (uid = <uuid>|guest@mail.com)
→ place the order as anonymous with the guid
→ later: "create account from guest order" (POST /users/{guid}/convert?password=...)
```

---

## 9. ASM: Customer Emulation

The **Assisted Service Module** lets a call-center agent act on behalf of a customer.

```
1. Agent logs in through the ASM client:
   grant_type=password, client_id=asm, username=agent@shop.com
   → token with ROLE_CUSTOMERMANAGERGROUP (agent belongs to customermanagergroup / asagentgroup)

2. Agent calls customer endpoints using the customer's id, not "current":
   GET /occ/v2/electronics/users/keenreviewer1@hybris.com/carts/current

3. UserMatchingFilter sees that the authority allows emulation
   → sets the customer as the current user for this request

4. Every action is attributable to the agent (audit) while affecting the customer's data
```

Spartacus ASM adds the agent token and builds `users/{customerId}` URLs automatically.

> **Security risk:** never give `ROLE_TRUSTED_CLIENT` or `ROLE_CUSTOMERMANAGERGROUP` to a public client. It can read every customer.

---

## 10. Step by Step: Secure a Custom Endpoint

**Requirement:** an endpoint that only loyalty partners (server to server) may call to add points to any customer.

### Step 1: Create a dedicated user group and client

```impex
INSERT_UPDATE UserGroup ; uid[unique=true]        ; locName[lang=en]
                        ; loyaltypartnergroup     ; Loyalty Partners

INSERT_UPDATE OAuthClientDetails ; clientId[unique=true] ; resourceIds ; scope   ; authorizedGrantTypes ; authorities              ; clientSecret            ; accessTokenValiditySeconds
                                 ; loyalty_partner       ; hybris      ; loyalty ; client_credentials   ; ROLE_LOYALTYPARTNERGROUP ; <strong-generated-secret> ; 900
```

### Step 2: Protect the controller

```java
@Controller
@RequestMapping(value = "/{baseSiteId}/loyalty/partners/points")
public class LoyaltyPartnerController extends BaseCommerceController
{
    @Secured("ROLE_LOYALTYPARTNERGROUP")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void addPoints(@RequestBody final LoyaltyPointsWsDTO body)
    {
        validate(body, "loyaltyPoints", loyaltyPointsValidator);
        loyaltyFacade.addPoints(body.getCustomerUid(), body.getPoints(), body.getTransactionId()); // idempotent by transactionId
    }
}
```

### Step 3: Test the negative cases

| Call | Expected |
|------|----------|
| No token | 401 |
| Customer token (ROLE_CUSTOMERGROUP) | 403 |
| `mobile_android` client token (ROLE_CLIENT) | 403 |
| `loyalty_partner` token | 202 |
| Same `transactionId` twice | 202, points added only once (idempotency) |

### Step 4: Hardening

- Short token validity (900 s) for machine clients
- IP allow-listing for the partner (CCv2 endpoint IP filter)
- Audit log of every call (who, when, transactionId)

---

## 11. Common Errors and Debugging

| Response | Cause | Fix |
|----------|-------|-----|
| `401 {"error":"invalid_client"}` | Wrong clientId/secret | Check `OAuthClientDetails`, secret encoding |
| `400 {"error":"invalid_grant","error_description":"Bad credentials"}` | Wrong username/password, or the user is disabled | Check the user, `loginDisabled`, password encoding |
| `400 {"error":"unsupported_grant_type"}` | The grant isn't in `authorizedGrantTypes` | Add the grant to the client |
| `401 InvalidTokenError` | Expired, revoked or unknown token | Refresh / log in again |
| `401` with a valid token | `resourceIds` mismatch, token from another env | Align `resourceIds` (`hybris`) |
| `403 ForbiddenError` | Token lacks a role required by `@Secured` | Check the client authorities / user groups |
| `403` on `users/{id}` | A non-trusted client trying to access another user | Use `current`, or a trusted client |
| `400 invalid_scope` | Requested scope not allowed for the client | Fix `scope` |
| `redirect_uri mismatch` | Code flow redirect not registered | Fix `registeredRedirectUri` |
| CORS error in the browser | Missing `corsfilter.*` properties for `/authorizationserver` and `/occ` | Configure CORS for both web apps |

**Debug tips:** enable `log4j2.logger.springsecurity.name=org.springframework.security` at DEBUG on local, check the token row in HAC FlexibleSearch (`SELECT * FROM {OAuthAccessToken}`), and decode JWTs (if used) with a JWT decoder.

---

## 12. Security Best Practices

1. **HTTPS everywhere.** Tokens are bearer credentials: whoever holds one is authorized.
2. **Separate clients per channel and integration**, with the least grant types, roles and scope possible.
3. **Short access tokens** (minutes to hours) plus refresh tokens; short-lived tokens for machine clients.
4. **PKCE** for SPAs and mobile; phase out the password grant.
5. **Never trust a `userId` in the path** for customer endpoints; use `current`. Only trusted roles may emulate.
6. **Revoke on logout and password change**; clean up expired tokens.
7. **Don't log tokens**, secrets or passwords. Mask the Authorization header in access logs.
8. **Rotate client secrets** and keep them in environment configuration, not Git.
9. **Rate limit** `/oauth/token` (brute force) and enable account lockout policies.
10. **CORS:** allow only known origins.

---

## 13. Interview Q&A

**Q1. How is OCC secured?**
With OAuth2. The `oauth2` extension provides the authorization server (`/authorizationserver/oauth/token`); OCC is a resource server that validates bearer tokens and maps them to authorities used by `@Secured`.

**Q2. Which grant types do you use, and when?**
client_credentials for anonymous/guest and machine-to-machine; authorization_code + PKCE (or password in legacy Spartacus) for customer login; refresh_token to stay logged in; trusted clients/ASM for emulation.

**Q3. Where are tokens stored, and why?**
In the database (`OAuthAccessToken`/`OAuthRefreshToken` items, or JDBC tables in older versions). This makes them cluster-wide and revocable. Tokens are opaque by default; JWT is possible.

**Q4. `ROLE_CLIENT` vs `ROLE_TRUSTED_CLIENT`?**
`ROLE_CLIENT` is a normal app with no user: it can only do anonymous operations. `ROLE_TRUSTED_CLIENT` is a back-end client trusted to act on any user (`users/{id}`). It must never be given to a public app.

**Q5. How does `users/current` work?**
`UserMatchingFilter` reads the principal from the OAuth2 authentication and sets it as the session user. `current` is therefore always the token owner; a user can't impersonate someone else by changing the URL.

**Q6. What happens to the anonymous cart on login?**
Spartacus calls `POST /users/current/carts?oldCartId={anonGuid}&toMergeCartGuid={userCartGuid}`. The commerce cart merging strategy merges the entries and removes the anonymous cart. Without a user cart, it is restored to the user.

**Q7. How does ASM work with OCC?**
The agent authenticates with an ASM client and has `ROLE_CUSTOMERMANAGERGROUP`. They then call endpoints with `users/{customerId}`; the user filter allows the emulation because of the role.

**Q8. 401 vs 403?**
401 means not authenticated (missing, invalid or expired token). 403 means authenticated but not allowed (the role is missing for `@Secured`, or emulating another user without trust).

**Q9. How do you log out a user in OCC?**
Revoke the token through `/authorizationserver/oauth/revoke` (this deletes it from the store). The client deletes it locally; the refresh token is revoked as well.

**Q10. How would you integrate an external identity provider (e.g. CDC/Gigya, Azure AD B2C)?**
Use the code flow (OIDC) with the IdP. Commerce trusts the IdP token through an integration extension or a custom token granter that exchanges the IdP token for a Commerce token, and maps or creates the customer on first login.

---

## 14. Summary

| Concept | Key class / config |
|---------|-------------------|
| Authorization server | `oauth2` extension, `/authorizationserver/oauth/token` |
| Client config | `OAuthClientDetails` (clientId, secret, grants, authorities, scope, resourceIds, TTLs) |
| Token store | DB items `OAuthAccessToken`, `OAuthRefreshToken` (opaque tokens) |
| Resource server | commercewebservices security config, stateless, HTTPS |
| Roles | Group `xgroup` → `ROLE_XGROUP`; `ROLE_CLIENT`, `ROLE_TRUSTED_CLIENT`, `ROLE_CUSTOMERGROUP`, `ROLE_CUSTOMERMANAGERGROUP` |
| Endpoint protection | `@Secured` |
| User resolution | `UserMatchingFilter` (`current`, `anonymous`, `{id}` for trusted) |
| Cart merge | `oldCartId` + `toMergeCartGuid` |
| Logout | `/oauth/revoke` |

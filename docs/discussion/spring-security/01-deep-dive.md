# Spring Security — Deep Dive

> Read this to **understand**. For what to **say** in the interview, see [02-interview-answers.md](02-interview-answers.md).
> Internals (filter chain, `FilterChainProxy`, `@Order`, login flow) are explained in detail in your notes: [`docs/spring/security/spring-security.md`](../../spring/security/spring-security.md). This file covers **each feature**: what it is, why it exists, how it works, and where your projects use it.

---

## 1. Introduction

Spring Security is a security framework that provides:

| # | Feature | One-line meaning | Used in my project? |
|---|---|---|---|
| 1 | **Authentication** | Who are you? | ✅ everywhere |
| 2 | **Authorization** | Are you allowed? | ✅ URL rules + `@PreAuthorize` |
| 3 | **Session Management** | How login is remembered between requests | ✅ angle-app |
| 4 | **CSRF Protection** | Stop other sites from sending requests as you | ✅ angle-app web chain |
| 5 | **Password Encoding** | Never store plain passwords | ✅ BCrypt, DelegatingPasswordEncoder |
| 6 | **Remember Me** | Stay logged in after the browser closes | ✅ angle-app (DB tokens) |
| 7 | **OAuth2** | Standard way to issue and use tokens | ✅ auth-server, gateway, client-app |
| 8 | **JWT** | Self-contained signed token | ✅ gateway → see [JWT discussion](../jwt/01-deep-dive.md) |
| 9 | **LDAP** | Login against company directory (AD) | ❌ not used, know the concept |
| 10 | **Method Security** | Security on Java methods, not just URLs | ✅ auth-server `@PreAuthorize` |

It sits **before Spring MVC** and intercepts every request:

```
Request → Tomcat → DelegatingFilterProxy → FilterChainProxy → SecurityFilterChain (filters)
                                                                     │
                                                    401 / 403  ◀─────┤ fail
                                                                     ▼ pass
                                                   DispatcherServlet → Controller
```

> **Key idea:** your controller never sees an unauthenticated or unauthorized request. Security is a *separate layer*, not `if` checks inside business code.

**Why use a framework instead of writing it yourself?** Security bugs are subtle (session fixation, timing attacks on password compare, CSRF, token validation). Spring Security has years of fixes for these, and gives secure defaults the moment you add the starter.

---

## 2. Authentication — "Who are you?"

### How it works
```
Filter (reads credentials)          e.g. UsernamePasswordAuthenticationFilter, BasicAuthenticationFilter,
        │                                BearerTokenAuthenticationFilter
        ▼
AuthenticationManager  (ProviderManager)
        │  asks each provider: "can you handle this type of credential?"
        ▼
AuthenticationProvider             DaoAuthenticationProvider  → UserDetailsService + PasswordEncoder
                                   JwtAuthenticationProvider  → JwtDecoder
                                   LdapAuthenticationProvider → LDAP server
        │
        ▼
Authentication (principal + authorities)  →  SecurityContextHolder
```

- **Filter** = gets the credential from the request.
- **Provider** = knows how to *check* one kind of credential.
- **Result** = an `Authentication` object stored in `SecurityContextHolder` (thread-local).

### Ways to authenticate (credential types)
Form login · HTTP Basic · JWT Bearer · OAuth2 login (Google/your auth server) · API key (custom filter) · LDAP · X.509 cert.

### In my project
- **angle-app**: form login for the browser, HTTP Basic for `/api/**` and `/actuator/**`. Users are in MySQL, loaded by `JpaUserDetailsService`. Plus a **2FA (TOTP) filter** (`TwoFactorAuthenticationFilter`) added *after* `UsernamePasswordAuthenticationFilter`: password OK is not enough, the code must also pass.
- **api-gateway**: JWT Bearer **or** API key (custom `ApiKeyAuthenticationConverter` placed before JWT).

---

## 3. Authorization — "Are you allowed?"

### Two levels
| Level | Where | Example |
|---|---|---|
| **URL** (request) | `SecurityFilterChain` → `AuthorizationFilter` | `.requestMatchers("/api/admin/**").hasRole("ADMIN")` |
| **Method** | `@PreAuthorize` on service/controller methods | see section 10 |

### Roles vs authorities
- **Authority** = any permission string: `SCOPE_admin.read`, `ORDER_DELETE`.
- **Role** = an authority with the `ROLE_` prefix. `hasRole("ADMIN")` == `hasAuthority("ROLE_ADMIN")`.

### Modern vs old (interview point, your notes cover the old way)
- **Spring Security 6+**: `AuthorizationFilter` + **`AuthorizationManager`** (one simple interface: `check(authentication, object) → decision`).
- **Old (≤5)**: `FilterSecurityInterceptor` + `AccessDecisionManager` + voters. These are **deprecated** now. Know both, but say "in Spring Security 6 it's `AuthorizationManager`".

### 401 vs 403
- **401** = authentication failed or missing → handled by `AuthenticationEntryPoint`.
- **403** = authenticated but not allowed → handled by `AccessDeniedHandler`.

### In my project
angle-app `/api/**` chain: `/api/admin/**`, `/api/backtest/**` and some admin `POST`s need `ROLE_ADMIN`. A custom `accessDeniedHandler` returns JSON `{"error":"Admin role required"}` instead of an HTML page, because React calls these APIs.

---

## 4. Session Management

### The problem
After login, the server must remember the user on the next request. By default Spring stores the `SecurityContext` in the `HttpSession` (key `SPRING_SECURITY_CONTEXT`) and the browser keeps a `JSESSIONID` cookie.

### Session creation policies
| Policy | Meaning | Use for |
|---|---|---|
| `ALWAYS` | Always create a session | Rare |
| `IF_REQUIRED` *(default)* | Create only when needed (e.g. at login) | Browser apps |
| `NEVER` | Never *create*, but *use* one if it already exists | API that shares the browser's login |
| `STATELESS` | Never create, never use | JWT / Basic APIs |

### Session attacks Spring protects against
- **Session fixation**: an attacker gives you a known session id before you log in, then uses it after you log in. Fix: **change the session id on login**. Options: `changeSessionId()` (**default**), `migrateSession()` (new session, copy attributes), `newSession()`, `none()`.
- **Concurrent sessions**: `maximumSessions(1)` = one login per user. `maxSessionsPreventsLogin(true)` blocks the new login instead of kicking out the old one.
- **Timeout**: `server.servlet.session.timeout=30m` (idle timeout). For an *absolute* maximum session time you need your own logic.

### In my project (angle-app — great example, 4 chains with different policies)
| Chain | Policy | Why |
|---|---|---|
| `/api/**` | `NEVER` | React app reuses the browser login session, but curl with Basic auth must not create sessions |
| `/actuator/**` | `STATELESS` | Scripts / monitoring, Basic auth each call |
| `/admin/**`, web | `IF_REQUIRED` + `invalidSessionUrl` + `migrateSession` | Normal browser login. Expired cookie goes to a friendly page, not a 403 |

Plus `AbsoluteSessionTimeoutFilter` = logs the user out after a fixed max time even if they stay active (trading app safety). Custom cookie name `ANGLE_SESSION`.

---

## 5. CSRF Protection

### The attack
You are logged into `bank.com` (cookie in browser). You open `evil.com`, which has a hidden form posting to `bank.com/transfer`. **The browser sends your cookie automatically**, so the bank thinks it's you.

### Spring's fix: synchronizer token
- Server gives the page a random **CSRF token** (hidden field / header `X-XSRF-TOKEN`).
- Every `POST/PUT/DELETE/PATCH` must send it back. `CsrfFilter` compares → if missing or wrong → **403**.
- `evil.com` can't read your page, so it can't know the token.
- `GET` is not checked → never change data on `GET`.

### When to disable
CSRF only matters when **the browser sends credentials automatically**, which means cookies.
- Session cookie auth → **keep CSRF on**.
- `Authorization: Bearer` header / Basic from scripts → safe to disable (the browser never adds that header by itself).
- Extra defence: `SameSite=Lax/Strict` cookies, so the browser doesn't send the cookie on cross-site POSTs.

### In my project
- angle-app **web + admin chains: CSRF ON** (Thymeleaf forms, logout is `POST /logout` with token).
- angle-app `/api/**`: CSRF **off**, but the session cookie is `SameSite=Lax`, so cross-site POSTs arrive without the cookie (the reason is written as a comment in `SecurityConfig`).
- api-gateway: off, Bearer JWT only.

---

## 6. Password Encoding

### Rules
1. **Never store plain text.** Never use fast hashes (MD5, SHA-256) for passwords: GPUs try billions per second.
2. Use a **slow, salted, adaptive** hash: **BCrypt** (default), SCrypt, Argon2, PBKDF2.

### BCrypt in one look
```
$2a$10$N9qo8uLOickgx2ZMRZoMye IjZAgcfl7p92ldGxad68LJZdL17lhWy
 │   │  └── salt (22 chars)    └── hash
 │   └── cost = 10 → 2^10 rounds (raise it as hardware gets faster)
 └── algorithm version
```
- Salt is **random and stored inside the hash**, so two users with the same password get different hashes, and rainbow tables don't work.
- `encoder.matches(raw, hash)` re-hashes with the stored salt and compares (constant time).

### `DelegatingPasswordEncoder` — for migrating algorithms
Stored value has a prefix: `{bcrypt}$2a$10$...`, `{noop}admin123`, `{argon2}...`.
It reads the prefix and uses the right encoder. New passwords use the default (bcrypt). This lets you **change algorithm without forcing all users to reset**: re-hash on next successful login (`UserDetailsPasswordService` / `upgradeEncoding`).

### In my project
- angle-app: `new BCryptPasswordEncoder(10)`. Spring finds the bean automatically, so the default `DaoAuthenticationProvider` uses it with `JpaUserDetailsService`. `UserService` uses the same bean to hash on signup.
- auth-server: `PasswordEncoderFactories.createDelegatingPasswordEncoder()`. DB migration stores `{bcrypt}$2a$10$…`. Client secrets are also encoded.

---

## 7. Remember Me

### The problem
Session dies when the browser closes or times out. The user wants to "stay logged in for 14 days" without keeping a long server session.

### How it works
On login with the checkbox → Spring sets a **long-lived remember-me cookie**. Later, when there's no session, `RememberMeAuthenticationFilter` reads the cookie and logs the user in automatically (creating a new session).

### Two implementations
| | `TokenBasedRememberMeServices` (simple) | `PersistentTokenBasedRememberMeServices` (secure) |
|---|---|---|
| Cookie holds | `username:expiry:hash(username:expiry:password:key)` | `series:token` (random values) |
| Stored on server | Nothing | Table `persistent_logins` |
| Revoke | Only by changing password or key | Delete the row |
| Theft detection | ❌ | ✅ token **rotates on every use**. If an old token shows up with a valid series → `CookieTheftException` → all that user's tokens deleted |

### Important security point
A user logged in by remember-me is **not "fully authenticated"**. For sensitive actions (change password, place a big order) use `isFullyAuthenticated()` / `fullyAuthenticated()` to force a real password login.

### In my project
angle-app uses the **persistent** version: `JdbcTokenRepositoryImpl` on MySQL (`persistent_logins` auto-created on first boot), custom cookie name, validity and key from `RememberMeProperties`. `userDetailsService` is set **explicitly**, because with multiple filter chains Spring's auto-detection fails. Logout deletes both `ANGLE_SESSION` and the remember-me cookie.

---

## 8. OAuth2

### What problem it solves
"Let app A access my data in service B **without giving A my password**", and in microservices: "**one** login server issues tokens, all services trust it".

### The 4 roles (and which Spring module plays each)
| OAuth2 role | Meaning | Spring module | My project |
|---|---|---|---|
| **Resource Owner** | The user | — | — |
| **Authorization Server** | Logs user in, issues tokens | Spring Authorization Server | `infra/auth-server` (:8095) |
| **Resource Server** | API that accepts tokens | `oauth2ResourceServer()` | `api-gateway`, `infra/resource-server` |
| **Client** | App that gets a token and calls APIs | `oauth2Login()` / `oauth2Client()` | `study-projects/client-app` |

### Grant types (how a client gets a token)
| Grant | Use | Status |
|---|---|---|
| **Authorization Code + PKCE** | User logs in via browser (web, SPA, mobile) | ✅ recommended |
| **Client Credentials** | Service-to-service, no user | ✅ |
| **Refresh Token** | Get a new access token without logging in again | ✅ |
| Password, Implicit | Old | ❌ removed in OAuth 2.1 |

### Authorization code flow (short)
```
1. Browser → client-app → redirect to auth-server /oauth2/authorize
2. User logs in on auth-server (client never sees the password)
3. auth-server redirects back with ?code=xyz
4. client-app (back-channel) POST /oauth2/token with code + secret/PKCE → gets access_token (JWT) + refresh_token
5. client-app calls API with Authorization: Bearer <JWT>
```

### OAuth2 vs OIDC
OAuth2 = **authorization** (access token: "what can you do"). **OpenID Connect** adds **authentication** on top: an **ID token** (always JWT) saying who the user is, plus a `/userinfo` endpoint. "Login with Google" = OIDC.

---

## 9. JWT
Full topic: **[JWT deep dive](../jwt/01-deep-dive.md)**.
Short link to Spring Security: JWT is the *token format* most OAuth2 resource servers receive. Spring validates it with `.oauth2ResourceServer(o -> o.jwt())` + `issuer-uri`. Signature, expiry and issuer are checked locally with the public key from JWKS.

---

## 10. LDAP (not used in my project — be honest, know the concept)

### What it is
**LDAP** = a protocol to query a directory server (Microsoft **Active Directory**, OpenLDAP) where big companies keep employees, passwords and groups. Use it so internal apps log in with the **company account**, with no separate user table.

### How Spring does it (`spring-security-ldap`)
- **Bind authentication** (common): Spring tries to *log in to LDAP as the user* (`uid=bhanu,ou=people,dc=company,dc=com` + password). Bind success = password correct. The password is never read by the app.
- **Password comparison**: reads the stored hash and compares (less common).
- **Authorities**: `LdapAuthoritiesPopulator` reads the user's groups (`cn=admins`) → `ROLE_ADMINS`.
- AD shortcut: `ActiveDirectoryLdapAuthenticationProvider`.

```java
http.formLogin(Customizer.withDefaults());
// + an LDAP AuthenticationManager bean, e.g.
// new ActiveDirectoryLdapAuthenticationProvider("company.com", "ldap://ad.company.com:389")
```

**Today**: many companies put an identity provider (Keycloak, Okta, Azure AD) in front of LDAP and apps use **OIDC** instead of talking to LDAP directly.

**Interview line:** *"I haven't used LDAP in a project. My apps use DB users and OAuth2. But I know Spring supports it as just another `AuthenticationProvider`, usually bind authentication against AD, with groups mapped to roles."*

---

## 11. Method Security

### Why
URL rules protect *endpoints*. But the same service method can be called from many places (REST, Kafka listener, scheduler). Method security protects the **method itself**, and can check **data**, like "user can only see their own order".

### Enable
```java
@EnableMethodSecurity            // Spring Security 6 (replaces @EnableGlobalMethodSecurity)
                                 // prePostEnabled is ON by default
// securedEnabled = true   → @Secured
// jsr250Enabled  = true   → @RolesAllowed
```

### Annotations
| Annotation | When it checks | Example |
|---|---|---|
| `@PreAuthorize` | **Before** method | `@PreAuthorize("hasRole('ADMIN')")` |
| `@PreAuthorize` with params | Before, using arguments | `@PreAuthorize("#userId == authentication.name")` |
| `@PostAuthorize` | **After**, can check return value | `@PostAuthorize("returnObject.owner == authentication.name")` |
| `@PreFilter` / `@PostFilter` | Filters a collection argument / result | `@PostFilter("filterObject.owner == authentication.name")` |
| `@Secured` | Before, roles only, no SpEL | `@Secured("ROLE_ADMIN")` |

Fails → `AccessDeniedException` → **403**.

### How it works + the trap
It uses **Spring AOP proxies** (like `@Transactional`). So:
- **Self-invocation doesn't work**: `this.deleteUser()` inside the same class skips the proxy, so **no security check**.
- Works only on Spring beans and public methods.

### In my project
auth-server `UserRestController` uses fine-grained scopes:
```java
@PreAuthorize("hasAuthority('SCOPE_admin.read')")   list(), get()
@PreAuthorize("hasAuthority('SCOPE_admin.write')")  create(), update(), delete()
@PreAuthorize("hasAuthority('SCOPE_admin.unlock')") unlock()
```
Same pattern in `ClientRestController` and `AuditRestController`. A token with only `admin.read` can list users but gets **403** on delete. That's least privilege.

---

## 12. Putting it together — my projects as one picture

```
                 ┌──────────────────────── angle-app (monolith, browser + API) ──────────────────────┐
                 │ 4 SecurityFilterChains by @Order:                                                   │
                 │  /api/**      Basic + session(NEVER), no CSRF, ROLE_ADMIN rules, JSON 401/403, 2FA, rate limit │
                 │  /actuator/** Basic, STATELESS, ROLE_ADMIN                                          │
                 │  /admin/**    form login, ROLE_ADMIN, remember-me, 2FA, CSRF                        │
                 │  /**          form login, session, remember-me, CSRF, BCrypt users in MySQL         │
                 └─────────────────────────────────────────────────────────────────────────────────────┘

  ┌──────────── microservices ───────────────────────────────────────────────────────────────┐
  │ auth-server (OAuth2 Authorization Server): issues RS256 JWT, DelegatingPasswordEncoder,   │
  │             @PreAuthorize with SCOPE_admin.read / write / unlock                          │
  │ api-gateway (Resource Server): validates JWT or API key, /admin/** needs SCOPE_admin,     │
  │             TokenRelay to services, CSRF off                                              │
  └───────────────────────────────────────────────────────────────────────────────────────────┘
```

**Design reason in one line:** browser-facing monolith → **sessions + CSRF + remember-me**. API/microservices → **stateless JWT + OAuth2**. Spring Security supports both, even inside one app with multiple filter chains.

---

## 13. Quick self-test
1. Default session creation policy? → `IF_REQUIRED`.
2. `NEVER` vs `STATELESS`? → NEVER uses an existing session. STATELESS ignores it completely.
3. Why disable CSRF for JWT APIs? → No cookie is sent automatically.
4. Why BCrypt not SHA-256? → Slow + salted + adjustable cost.
5. How does persistent remember-me detect theft? → Token rotates. Old token + valid series = theft → wipe all tokens.
6. Remember-me user doing a password change? → Require `fullyAuthenticated`.
7. OAuth2 grant for service-to-service? → Client credentials.
8. `@PreAuthorize` not working on an internal call? → Self-invocation bypasses the AOP proxy.
9. Spring Security 6 replacement for `AccessDecisionManager`? → `AuthorizationManager`.
10. LDAP bind authentication? → Log in to LDAP as the user. Success = correct password.

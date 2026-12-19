# Spring Security — Study Notes

Study guide for interview + concept clarity. Sequenced from big-picture → mechanics → advanced customization.

---

## Table of contents

1. [The one key idea](#1-the-one-key-idea)
2. [Request flow — where Spring Security fits](#2-request-flow--where-spring-security-fits)
3. [Authentication vs Authorization](#3-authentication-vs-authorization)
4. [The filter-chain architecture](#4-the-filter-chain-architecture)
5. [The 5 core objects you configure](#5-the-5-core-objects-you-configure)
6. [The 3 customization zones](#6-the-3-customization-zones)
7. [Default configuration (what you get for free)](#7-default-configuration-what-you-get-for-free)
8. [How defaults are replaced (auto-config mechanism)](#8-how-defaults-are-replaced-auto-config-mechanism)
9. [Writing a custom `SecurityConfig`](#9-writing-a-custom-securityconfig)
10. [What `.loginPage(...)` actually changes](#10-what-loginpage-actually-changes)
11. [Login flow — POST /login is claimed by a filter](#11-login-flow--post-login-is-claimed-by-a-filter)
12. [Authentication sub-flow (deeper)](#12-authentication-sub-flow-deeper)
13. [Authorization sub-flow — `AccessDecisionManager` / voters](#13-authorization-sub-flow--accessdecisionmanager--voters)
14. [After-login redirect — `RequestCache` + `SavedRequest`](#14-after-login-redirect--requestcache--savedrequest)
15. [Session-based vs stateless](#15-session-based-vs-stateless)
16. [SecurityContext lifecycle across requests](#16-securitycontext-lifecycle-across-requests)
17. [CSRF protection](#17-csrf-protection)
18. [AuthenticationEntryPoint](#18-authenticationentrypoint)
19. [Accessing the authenticated user in code](#19-accessing-the-authenticated-user-in-code)
20. [Handlers vs Events vs Filters vs Controllers](#20-handlers-vs-events-vs-filters-vs-controllers)
21. [Interview Q&A](#21-interview-qa)
22. [Recommended learning path](#22-recommended-learning-path)

**Part 2 — Architecture deep dive**

23. [Why Spring Security? (vs writing your own)](#23-why-spring-security-vs-writing-your-own)
24. [Complete architecture — one big picture](#24-complete-architecture--one-big-picture)
25. [Login sequence diagram (step by step)](#25-login-sequence-diagram-step-by-step)
26. [The `Authentication` object — before and after login](#26-the-authentication-object--before-and-after-login)
27. [`ProviderManager` and providers — class relationship](#27-providermanager-and-providers--class-relationship)
28. [`ExceptionTranslationFilter` — who decides 401 vs 403](#28-exceptiontranslationfilter--who-decides-401-vs-403)
29. [Authorization in Spring Security 6 — `AuthorizationManager`](#29-authorization-in-spring-security-6--authorizationmanager)
30. [`SecurityContextHolder` and ThreadLocal](#30-securitycontextholder-and-threadlocal)
31. [Tomcat + DispatcherServlet integration](#31-tomcat--dispatcherservlet-integration)
32. [What Spring Boot auto-configures (exactly)](#32-what-spring-boot-auto-configures-exactly)
33. [JWT flow inside Spring Security](#33-jwt-flow-inside-spring-security)
34. [OAuth2 authorization-code flow](#34-oauth2-authorization-code-flow)
35. [Extension points — everything can be replaced](#35-extension-points--everything-can-be-replaced)
36. [Most important interfaces](#36-most-important-interfaces)
37. [Interview Q&A — "Why does X exist?"](#37-interview-qa--why-does-x-exist)
38. [Cheat sheet + final one-liner](#38-cheat-sheet--final-one-liner)

---

## 1. The one key idea

**Spring Security is not inside your controller.** It is a layer that intercepts every HTTP request **before** it reaches your controller. Its job is to decide:

- **Who is the user?** — Authentication
- **Is the user allowed to access this resource?** — Authorization

Only after both questions are answered successfully does your application execute its business logic.

---

## 2. Request flow — where Spring Security fits

```
        Internet
           │
           ▼
        Tomcat
           │
           ▼
   Spring Security      ← Security starts here
           │
   Is user authenticated?
     ┌─────┴─────┐
     │           │
     No          Yes
     │           │
     ▼           ▼
   401/403    DispatcherServlet
              │
              ▼
          Controller
              │
              ▼
           Service
              │
              ▼
          Repository
              │
              ▼
           Database
```

**Depending on your configuration, Spring Security can check:**

- Username and password
- JWT access token
- User roles (`ADMIN`, `USER`)
- Authorities (permissions)
- Session
- CSRF token (for browser-based apps)
- CORS rules

All these checks happen **before** your business logic runs.

---

## 3. Authentication vs Authorization

Two words that sound similar but do different things.

| | Authentication | Authorization |
|---|---|---|
| **Question** | Who are you? | Are you allowed? |
| **Example** | Verifying password | Checking role / permission |
| **Happens** | Once, at login | On every protected request |

Ex: 

| Airport           | Spring Security         |
| ----------------- | ----------------------- |
| Airport Manager   | **FilterChainProxy**    |
| Security Lane     | **SecurityFilterChain** |
| Security Officers | **VirtualFilterChain**  |


You almost always do **authentication first**, then **authorization** on each request.

---

## 4. The filter-chain architecture

Spring Security is essentially a **stack of filters** that runs inside Tomcat's filter pipeline.

### The 3 top-level components

| Component | Responsibility |
|---|---|
| **DelegatingFilterProxy** | Bridge between Tomcat and Spring. Delegates the request to Spring Security. |
| **FilterChainProxy** | Central coordinator. Selects the appropriate `SecurityFilterChain` and executes it. |
| **SecurityFilterChain** | Contains the ordered list of security filters and the authorization rules for matching requests. |

### The full pipeline

```
Browser
   │
   ▼
Tomcat
   │
   ▼
┌────────────────────────────────────┐
│ DelegatingFilterProxy              │
│ "Forward to Spring Security"       │
└────────────────────────────────────┘
   │
   ▼
┌────────────────────────────────────┐
│ FilterChainProxy                   │
│ "Which SecurityFilterChain?"       │
└────────────────────────────────────┘
   │
   ▼
┌────────────────────────────────────┐
│ SecurityFilterChain                │
│ Collection of security rules       │
└────────────────────────────────────┘
   │
   ▼
DisableEncodeUrlFilter                 (don't put session id in URLs)
   │
   ▼
SecurityContextHolderFilter            (load SecurityContext from session)
   │
   ▼
HeaderWriterFilter                     (security headers: X-Frame-Options, HSTS...)
   │
   ▼
CorsFilter                             (only if .cors() configured)
   │
   ▼
CsrfFilter                             (check CSRF token on POST/PUT/DELETE)
   │
   ▼
LogoutFilter                           (handles POST /logout)
   │
   ▼
UsernamePasswordAuthenticationFilter   (handles POST /login — formLogin)
   │
   ▼
BearerTokenAuthenticationFilter        (Authorization: Bearer <JWT> — oauth2ResourceServer)
   │
   ▼
BasicAuthenticationFilter              (Authorization: Basic ... — httpBasic)
   │
   ▼
RequestCacheAwareFilter                (restore saved request after login)
   │
   ▼
SecurityContextHolderAwareRequestFilter (request.isUserInRole() etc. work)
   │
   ▼
RememberMeAuthenticationFilter         (only if .rememberMe())
   │
   ▼
AnonymousAuthenticationFilter          (no user yet? put "anonymousUser")
   │
   ▼
ExceptionTranslationFilter             (catch exceptions → 401 / 403 / redirect)
   │
   ▼
AuthorizationFilter                    (URL rules: permitAll, hasRole...)
   │
   ▼
DispatcherServlet
   │
   ▼
Controller → Service → Repository → Database
```

Each filter does one job. `CsrfFilter` blocks bad POSTs. `LogoutFilter` intercepts `/logout`. `UsernamePasswordAuthenticationFilter` intercepts `POST /login`. `AuthorizationFilter` enforces URL rules. And so on.

---

## 5. The 5 core objects you configure

Spring Security has hundreds of classes, but only 5 you'll touch at first.

### 5.1 `SecurityFilterChain` — the config bean

One `@Bean` method where you declare public URLs, protected URLs, and which login mechanism to use.

```java
@Bean
SecurityFilterChain chain(HttpSecurity http) throws Exception {
    http
        .authorizeHttpRequests(a -> a
            .requestMatchers("/auth/login", "/css/**", "/js/**").permitAll()
            .anyRequest().authenticated())
        .formLogin(f -> f
            .loginPage("/auth/login")
            .defaultSuccessUrl("/dashboard"));
    return http.build();
}
```

### 5.2 `UserDetailsService` — how to look up users

An interface with one method: `loadUserByUsername(name) → UserDetails`. Spring calls it during login.

- **Learning**: `InMemoryUserDetailsManager` (users hardcoded in Java)
- **Real**: You implement it — usually calls a JPA repository

### 5.3 `PasswordEncoder` — never store plaintext

Hashes and verifies passwords. Default is `BCryptPasswordEncoder`.

```java
encoder.encode("demo123");        // → "$2a$10$Xf..." (store this)
encoder.matches("demo123", hash); // → true (login-time check)
```

### 5.4 `AuthenticationManager` — orchestrates the check

Given `(username, password)`, calls `UserDetailsService`, uses `PasswordEncoder` to compare, returns success/failure. You rarely touch it directly — Spring auto-wires it from your `UserDetailsService` + `PasswordEncoder` beans.

### 5.5 `SecurityContextHolder` — "who is logged in right now?"

Thread-local container. After login, Spring puts an `Authentication` object in it. Read it from any controller:

```java
@GetMapping("/welcome")
String welcome(Principal principal, Model model) {
    model.addAttribute("user", principal.getName()); // no more session.getAttribute()
    return "welcome";
}
```

---

## 6. The 3 customization zones

When you customize Spring Security, you're really customizing one of three zones:

| Zone | Core interfaces / classes | Purpose |
|---|---|---|
| **1. Authentication** | `UserDetailsService`, `AuthenticationProvider`, `AuthenticationManager` | Verify user credentials and build the `Authentication` object |
| **2. Authorization** | `AccessDecisionVoter`, `AccessDecisionManager`, HTTP security rules, `@PreAuthorize` | Decide what an authenticated user can access |
| **3. Protection / Filters** | `SecurityFilterChain`, custom `OncePerRequestFilter` | Add custom security logic (tokens, audit, rate-limit, headers) |

Any Spring Security customization you'll ever do sits in one of these three buckets.

---

## 7. Default configuration (what you get for free)

When you have zero `SecurityConfig`, Spring Security auto-configures:

1. **Every URL requires authentication** — `anyRequest().authenticated()`
2. **One in-memory user** — username `user`, random UUID password printed at startup
3. **Form login enabled** — Spring serves its own generated `/login` HTML page
4. **HTTP Basic auth enabled** — for API clients (curl, Postman)
5. **CSRF protection enabled** — POSTs need a token
6. **Session-based storage** — a `JSESSIONID` cookie holds the auth
7. **Default logout** at `POST /logout` (also serves `GET /logout` if CSRF is off)
8. **A default `AuthenticationEntryPoint`** — redirects unauthenticated browser requests to `/login`

That's Spring's opinion of "reasonable defaults." Designed so a fresh app is at least safe out of the box — not so you use it in production.

---

## 8. How defaults are replaced (auto-config mechanism)

The auto-config lives in a class called `SecurityAutoConfiguration` (from `spring-boot-autoconfigure`). It runs **only when there is no user-defined `SecurityFilterChain` bean in the context**.

The trigger is a Spring annotation on the auto-config class:

```java
@ConditionalOnMissingBean(SecurityFilterChain.class)
```

Read it literally: *"apply my configuration ONLY if the user did not define their own `SecurityFilterChain`."*

The moment you write:

```java
@Configuration
@EnableWebSecurity
public class SecurityConfig {
    @Bean
    SecurityFilterChain chain(HttpSecurity http) throws Exception {
        // your rules
    }
}
```

That `@Bean` exists → `@ConditionalOnMissingBean` fails → Spring's default filter chain is **not** created → your rules take over completely.

### There are actually TWO independent auto-configs

| Auto-config | Fires when… | What it provides |
|---|---|---|
| `SecurityAutoConfiguration` | No `SecurityFilterChain` bean exists | The default filter chain (form login on `/login`, etc.) |
| `UserDetailsServiceAutoConfiguration` | No `UserDetailsService` / `AuthenticationManager` / `AuthenticationProvider` bean exists | An in-memory user `user` with a random password logged at startup |

That's why the "Using generated security password" line keeps appearing until you provide **your own** `UserDetailsService` — even if you've written a `SecurityFilterChain`.

---

## 9. Writing a custom `SecurityConfig`

### The critical misconception to unlearn

- ❌ "SecurityConfig **adds** my rules on top of Spring's defaults."
- ✅ "SecurityConfig **replaces** the default `SecurityFilterChain` entirely. Anything you don't configure isn't there."

That's why, the first time people write a `SecurityConfig` with just:

```java
http.authorizeHttpRequests(a -> a.anyRequest().authenticated());
return http.build();
```

...they lose form login, lose CSRF exemptions, lose the login page — everything. They're not adding to defaults; they're starting from a smaller baseline and building back up.

*(Technically Spring gives you a small pre-populated `HttpSecurity` — CSRF is on, session management is set up — but the URL rules, login page, and logout behavior are yours to declare.)*

### Minimal working config

```java
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
            .authorizeHttpRequests(auth -> auth
                .anyRequest().authenticated())
            .formLogin(Customizer.withDefaults());
        return http.build();
    }
}
```

This is functionally very close to the defaults — the point of writing it is to prove *you* own the chain now.

---

## 10. What `.loginPage(...)` actually changes

That one method call flips **three things** inside Spring's `FormLoginConfigurer`:

1. **`AuthenticationEntryPoint`** — the "where do I send unauthenticated users?" handler switches from `/login` to the URL you pass.
2. **`loginProcessingUrl`** — the URL that receives the POSTed form. By default it's the SAME as the login page URL. So `POST /auth/login` is now what Spring's `UsernamePasswordAuthenticationFilter` intercepts.
3. **Auto-generated login page** — Spring's built-in HTML at `/login` gets turned OFF. Spring assumes you're serving your own HTML at the URL you named.

### Common gotcha — you MUST permit the login page URL

Otherwise you get an infinite redirect loop:

```
GET /auth/login → not authenticated → redirect to /auth/login → not authenticated → ...
```

Fix:

```java
.requestMatchers("/auth/login").permitAll()
```

---

## 11. Login flow — POST /login is claimed by a filter

### Before Spring Security

```
POST /miniapp/login
       ↓
Your @Controller.doLogin()
       ↓
You manually check credentials + put user in session
```

Your controller method was the entry point.

### After Spring Security

```
POST /miniapp/login
       ↓
[ Filter chain ]
       ↓
UsernamePasswordAuthenticationFilter   ← intercepted HERE, before controller
       ↓
    - Reads username + password from form
    - Calls UserDetailsService.loadUserByUsername("alex")
    - Uses PasswordEncoder.matches(...)
    - On success: stores Authentication in SecurityContext, redirects to /welcome
    - On failure: redirects to /login?error
       ↓
Your @Controller.doLogin()   ← NEVER CALLED
```

**Key point**: The request never reaches any controller for POST /login. That's why any manual `doLogin()` method in your controller becomes dead code the moment `.loginPage(...)` is set.

---

## 12. Authentication sub-flow (deeper)

Inside `UsernamePasswordAuthenticationFilter`, the credential check goes through several layers:

```
UsernamePasswordAuthenticationFilter
              │
              ▼
     AuthenticationManager
              │
              ▼
┌────────────────────────────────────────┐
│   One or more AuthenticationProvider   │
│   (DAO, LDAP, JWT, OAuth2, custom...)  │
└────────────────────────────────────────┘
              │
              ▼
UserDetailsService → loads user from DB
              │
              ▼
PasswordEncoder → verifies password
              │
              ▼
Authentication (principal + roles)
stored in SecurityContextHolder
```

### Roles of each object

- **`AuthenticationManager`** — entry point. Delegates to providers.
- **`AuthenticationProvider`** — knows how to check ONE type of credential (username/password, JWT, LDAP, etc.). Multiple providers can be chained.
- **`UserDetailsService`** — loads the user record (from memory, DB, LDAP).
- **`PasswordEncoder`** — hashes the submitted password and compares against the stored hash.
- **`Authentication`** — the result. Contains principal + authorities. Stored in `SecurityContextHolder`.

### Outcomes

- **Success** — fully authenticated `Authentication` object stored in `SecurityContextHolder` and in the HTTP session.
- **Failure** — throws exception → `ExceptionTranslationFilter` catches it → redirects to `/login?error`.

---

## 13. Authorization sub-flow — `AccessDecisionManager` / voters

Once authenticated, every request runs through the authorization sub-flow: "can this user access THIS URL/method?"

```
AuthorizationFilter (or FilterSecurityInterceptor in older versions)
              │
              ▼
    AccessDecisionManager
              │
              ▼
    AccessDecisionVoters (role checks, expressions)
              │
    ┌─────────┴─────────┐
    │                   │
   allow                deny
    │                   │
    ▼                   ▼
Controller runs   403 Forbidden (or redirect)
```

### Common voters

- **`WebExpressionVoter`** — evaluates SpEL expressions like `hasRole('ADMIN')`
- **`RoleVoter`** — matches role names directly
- **`AuthenticatedVoter`** — checks the authentication level (anonymous / remember-me / full)

### `AccessDecisionManager` strategies

- **`AffirmativeBased`** (default) — allow if ANY voter says yes
- **`ConsensusBased`** — majority wins
- **`UnanimousBased`** — all voters must agree

Most apps never touch this — the defaults work fine. Interview-worthy to know it exists.

> ⚠️ **Spring Security 6 update:** `AccessDecisionManager` and voters are **deprecated**. The modern way is `AuthorizationFilter` + **`AuthorizationManager`**. In an interview, say the new way first and mention voters as the old way. See [section 29](#29-authorization-in-spring-security-6--authorizationmanager).

---

## 14. After-login redirect — `RequestCache` + `SavedRequest`

### Two scenarios

**Scenario A — user was redirected TO login from a protected page:**

1. User visits `/dashboard` (protected)
2. Not authenticated → Spring saves `/dashboard` in the session
3. Redirects to `/auth/login`
4. User logs in successfully
5. Spring reads the saved URL → redirects to `/dashboard` ✅

**Scenario B — user visited `/auth/login` directly:**

1. No saved URL exists
2. After login, Spring redirects to `/` (the default fallback)

### The mechanism (interview-worthy)

- When an unauthenticated user hits a protected URL, `ExceptionTranslationFilter` catches the "access denied" and asks a bean called `RequestCache` to **save the original request**.
- Default implementation: `HttpSessionRequestCache` — stores it in the `HttpSession`.
- After login, `SavedRequestAwareAuthenticationSuccessHandler` checks the cache. If a saved request exists, redirect there. If not, redirect to the fallback URL.

### Flow diagram

```
GET /dashboard  → ExceptionTranslationFilter catches "not authenticated"
                → RequestCache.saveRequest(...) puts URL in session
                → EntryPoint redirects to /auth/login
                │
                ▼
POST /auth/login  → UsernamePasswordAuthenticationFilter validates
                  → Success
                  → SavedRequestAwareAuthenticationSuccessHandler runs
                  → Reads saved request from cache
                  → Redirect to /dashboard
```

### Three ways to configure post-login destination

```java
// (1) Fallback only — go here IF no saved request exists
.defaultSuccessUrl("/dashboard")

// (2) Always — ignore saved request, always go here
.defaultSuccessUrl("/dashboard", true)

// (3) Full custom logic — role-based routing, etc.
.successHandler((req, res, auth) -> {
    boolean admin = auth.getAuthorities().stream()
        .anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"));
    res.sendRedirect(admin ? "/admin" : "/dashboard");
})
```

---

## 15. Session-based vs stateless

### Session-based

- After login, Spring stores auth in `HttpSession`
- Browser gets a `JSESSIONID` cookie
- Every subsequent request loads the auth from the session
- Same model as manual session code, but Spring manages it

### Stateless (typical for REST APIs with JWT)

- No session, no cookie
- Every request carries a token in `Authorization: Bearer ...`
- Server validates the token per-request

You can have both in the same app — `SecurityFilterChain` supports multiple chains matched by URL.

### Important: session key is `SPRING_SECURITY_CONTEXT`

`session.getAttribute("user")` returns **null** — you never set that key. Spring stores auth under the key `SPRING_SECURITY_CONTEXT`. Always read via `Principal` / `Authentication`, never directly from the session.

---

## 16. SecurityContext lifecycle across requests

Because HTTP is stateless, the `SecurityContext` needs to be **loaded** at the start of each request and **saved** at the end — otherwise the user would need to re-authenticate on every request.

```
[ Request start ]
        ↓
SecurityContextHolderFilter loads security context from session
        ↓
Filters + controller use SecurityContextHolder.getContext()
        ↓
SecurityContextHolderFilter saves context back to session
        ↓
[ Response sent ]
```

### Where the context lives

- **During the request** — thread-local (`SecurityContextHolder`)
- **Between requests** — HTTP session, under key `SPRING_SECURITY_CONTEXT`

### Version notes

- **Older Spring Security (< 6)** — done by `SecurityContextPersistenceFilter`
- **Spring Security 6+** — done by `SecurityContextHolderFilter` (load happens automatically at the start; save happens on-demand)

### For stateless (JWT) auth

There is no persistence — the context is populated from the incoming token on every request and discarded after.

---

## 17. CSRF protection

**CSRF (Cross-Site Request Forgery)**: a malicious site tricks your logged-in browser into making a state-changing request to your app.

Spring Security's `CsrfFilter` blocks any POST/PUT/DELETE that doesn't include a valid CSRF token. A logout form will get **403 Forbidden** unless the token is included.

### Two options

**Keep CSRF on (recommended for browser-facing apps):**

```html
<form th:action="@{/logout}" method="post">
    <input type="hidden" th:name="${_csrf.parameterName}" th:value="${_csrf.token}"/>
    <button type="submit">Sign out</button>
</form>
```

Thymeleaf's Spring Security dialect auto-injects `_csrf` when the dependency is on the classpath.

**Turn CSRF off:**

```java
.csrf(csrf -> csrf.disable())
```

Only OK for pure REST APIs authenticated by tokens (JWT). **Never** for browser-facing forms.

---

## 18. AuthenticationEntryPoint

If a tutorial mentions "entry point", they usually mean `AuthenticationEntryPoint` — a specific Spring Security interface.

**Its job:** what happens when an unauthenticated user tries to hit a protected page?

- For form login: default entry point **redirects to `/login`**
- For REST APIs: you configure it to **return HTTP 401** instead

### Two things called "entry point" (do not confuse them)

1. **Where the request first lands in code** — that's the filter (like `UsernamePasswordAuthenticationFilter`)
2. **`AuthenticationEntryPoint` interface** — the "what do I do when someone isn't logged in?" hook

---

## 19. Accessing the authenticated user in code

| Method | Use when | Recommended |
|---|---|:---:|
| `Authentication` | Controller needs full authentication details | ⭐⭐⭐⭐⭐ |
| `Principal` | You only need the username | ⭐⭐⭐⭐ |
| `@AuthenticationPrincipal` | You need your custom `UserDetails` object | ⭐⭐⭐⭐⭐ |
| `SecurityContextHolder` | Service, utility, scheduled job, or code without request parameters | ⭐⭐⭐ |
| Thymeleaf `sec:authentication` | Display user info directly in UI | ⭐⭐⭐⭐⭐ |

### Examples

```java
// Simplest — just need the username
@GetMapping("/welcome")
String welcome(Principal principal) {
    return "Hello, " + principal.getName();
}

// Full authentication object — get authorities, credentials, details
@GetMapping("/whoami")
String whoami(Authentication auth) {
    return auth.getName() + " has " + auth.getAuthorities();
}

// From anywhere (service, scheduled job)
Authentication auth = SecurityContextHolder.getContext().getAuthentication();
```

---

## 20. Handlers vs Events vs Filters vs Controllers

| Component | Think of it as | Example |
|---|---|---|
| **Handler** | Control the authentication flow | Redirect, custom response, login/logout behavior |
| **Event + Listener** | React AFTER something happened | Audit logs, emails, notifications, metrics |
| **Filter** | Inspect EVERY request before/after it reaches controllers | JWT validation, request logging, API key validation, CORS |
| **Controller** | Handle normal business pages and APIs | `/dashboard`, `/profile`, `/orders` |

### Simple rule

- Need to change what the user receives? → **Handler**
- Need to perform additional work after an authentication event? → **Event Listener**
- Need to process every incoming request? → **Filter**

### When to use each — matrix

| Requirement | Handler | Event/Listener | Filter |
|---|:---:|:---:|:---:|
| Redirect after login | ✅ | ❌ | ❌ |
| Redirect after logout | ✅ | ❌ | ❌ |
| Show custom login error | ✅ | ❌ | ❌ |
| Save login audit | ❌ | ✅ | ❌ |
| Update last-login time | ⚠️ possible | ✅ recommended | ❌ |
| Send login email | ❌ | ✅ | ❌ |
| Publish Kafka message | ❌ | ✅ | ❌ |
| Validate JWT | ❌ | ❌ | ✅ |
| Log every request | ❌ | ❌ | ✅ |
| Add correlation ID | ❌ | ❌ | ✅ |
| Check API key | ❌ | ❌ | ✅ |

### Which extension point matches which requirement

| Requirement | Best choice |
|---|---|
| Redirect after login | `AuthenticationSuccessHandler` |
| Redirect after logout | `LogoutSuccessHandler` |
| Custom login failure page | `AuthenticationFailureHandler` |
| Audit login/logout | `AuthenticationSuccessEvent` + `@EventListener` |
| Send email after login | `@EventListener` |
| Update last-login time | Either `AuthenticationSuccessHandler` or `@EventListener` |
| Count failed login attempts | `AbstractAuthenticationFailureEvent` + `@EventListener` |

---

## 21. Interview Q&A

**Q1: What happens if I add `spring-boot-starter-security` and don't configure anything?**
> Every endpoint requires auth, one in-memory user `user` with a random password logged at startup, Spring's default `/login` page.

**Q2: How do I turn Spring Security off during development?**
> Two options: exclude `SecurityAutoConfiguration` in `@SpringBootApplication`, or provide a `SecurityFilterChain` that `permitAll()` everything. Interviewers like knowing both.

**Q3: How does Spring Security know whether to use its defaults or my config?**
> `@ConditionalOnMissingBean(SecurityFilterChain.class)` on `SecurityAutoConfiguration`. If your bean exists, the auto-config bails.

**Q4: Is `@EnableWebSecurity` required on my config class?**
> In modern Spring Boot (2.7+) it's included automatically when you're using the security starter. Adding it explicitly is harmless and makes intent clear.

**Q5: Difference between 401 and 403?**
> 401 = not authenticated (no or bad credentials). 403 = authenticated but not authorized for this resource.

**Q6: Where does Spring store the authenticated user during a session?**
> Under the `HttpSession` attribute key `SPRING_SECURITY_CONTEXT`. Not `"user"` or any name you'd guess. That's why manual `session.getAttribute("user")` returns null.

**Q7: When does `POST /login` reach the controller?**
> It doesn't. `UsernamePasswordAuthenticationFilter` in the filter chain intercepts before controllers. Any `@PostMapping("/login")` becomes dead code.

**Q8: After successful login, how does Spring know where to send the user?**
> `SavedRequestAwareAuthenticationSuccessHandler` checks `RequestCache` for a saved request. If present → redirect there. Otherwise → the fallback URL (`/` by default, or whatever `.defaultSuccessUrl(url)` sets).

**Q9: Difference between `hasRole("ADMIN")` and `hasAuthority("ROLE_ADMIN")`?**
> They mean the same thing. `hasRole(x)` automatically prepends `ROLE_` to the string. Roles are just authorities with a `ROLE_` prefix convention.

**Q10: Can a user have multiple roles?**
> Yes. `.roles("USER", "TRADER", "ADMIN")` gives three authorities. Check any with `.hasAnyRole("USER", "TRADER")`.

**Q11: What are the three customization zones in Spring Security?**
> Authentication (`UserDetailsService`, `AuthenticationProvider`, `AuthenticationManager`), Authorization (`AccessDecisionManager`, voters, `@PreAuthorize`), and Filters (`SecurityFilterChain`, custom `OncePerRequestFilter`).

**Q12: What does `AccessDecisionManager` do?**
> It combines the votes of multiple `AccessDecisionVoter`s to make the final "allow / deny" decision. Default strategy is `AffirmativeBased` — one yes is enough.

**Q13: How is the SecurityContext preserved across requests?**
> `SecurityContextHolderFilter` (was `SecurityContextPersistenceFilter` before Spring Security 6) loads the context from the session at the start of a request, and saves it back at the end. Between requests, it lives in the `HttpSession` under key `SPRING_SECURITY_CONTEXT`.

---

## 22. Recommended learning path

| Stage | Topic | What it teaches |
|:---:|---|---|
| 1️⃣ | Filter chain intuition | Security runs BEFORE your controllers |
| 2️⃣ | Defaults vs custom config | `@ConditionalOnMissingBean` mechanism |
| 3️⃣ | Minimal `SecurityFilterChain` | Reproduce defaults with your own bean |
| 4️⃣ | `.loginPage()` + custom login HTML | Take over the login page |
| 5️⃣ | `UserDetailsService` | Replace the auto-generated `user` account |
| 6️⃣ | `PasswordEncoder` (BCrypt) | Never store plaintext |
| 7️⃣ | Roles and authorities | Authorization for URLs and methods |
| 8️⃣ | `Principal` / `Authentication` / `@AuthenticationPrincipal` | Access the authenticated user |
| 9️⃣ | Handlers | Customize login/logout redirect behavior |
| 🔟 | Events & Listeners | Audit logging and post-authentication actions |
| 1️⃣1️⃣ | Custom Filters | JWT, API keys, correlation IDs |
| 1️⃣2️⃣ | Multiple `SecurityFilterChain`s | Session for browser, JWT for API |
| 1️⃣3️⃣ | OAuth2 Client | "Login with Google/GitHub" |
| 1️⃣4️⃣ | OAuth2 Resource Server | Protect APIs with tokens |

---

## The one-line summary

> **Spring Security is a filter chain that runs before your controllers to answer two questions: *who are you* (authentication) and *are you allowed* (authorization). It's auto-configured with safe-but-annoying defaults. Your `SecurityConfig` is how you replace those defaults with your own rules that match your app's actual URLs and users.**

## Q:Why do we need multiple SecurityFilterChains?

>  Different parts of an application often require different security policies. For example, a REST API may use JWT authentication, an admin portal may use OAuth2 with MFA, and a public website may allow anonymous access. Instead of applying the same filters to every request, Spring Security allows multiple SecurityFilterChains. FilterChainProxy evaluates each chain in order, selects the first one whose request matcher matches the incoming request, and executes only the filters configured for that chain
## Q what is decide FilterChainProxy?
>  FilterChainProxy decides which SecurityFilterChain to use by evaluating them one by one. @Order determines the sequence in which those chains are evaluated. FilterChainProxy does not sort or prioritize chains itself—it simply iterates over the ordered list provided by the Spring container.
## Q: Why do we need @Order if FilterChainProxy already matches the request?
> Because a single request can match more than one SecurityFilterChain. FilterChainProxy does not evaluate all matching chains and choose the most specific one. It simply iterates through the configured chains and selects the first matching chain. @Order determines that evaluation order, ensuring that more specific chains (like /admin/**) are checked before broader chains (like /**).

## Q1: Why multiple chains — can't one handle everything?
> Because different URL groups need completely different security rules that are hard to fit in one chain.
  Example: browser pages need session + CSRF + form login. REST APIs need stateless + no CSRF + JWT. If you try to do both in ONE chain, you end up with tangled if URL starts with /api logic everywhere. Two chains = clean separation.

## Q2: When do you need multiple? (example)

    Most common scenario: Browser UI + REST API in the same app.
    
    @Bean @Order(1)
    SecurityFilterChain apiChain(HttpSecurity http) {
    http.securityMatcher("/api/**")     // ← only /api/* URLs
    .csrf(c -> c.disable())
    .sessionManagement(s -> s.sessionCreationPolicy(STATELESS))
    .authorizeHttpRequests(a -> a.anyRequest().authenticated())
    .oauth2ResourceServer(o -> o.jwt(Customizer.withDefaults()));
    return http.build();
    }
    
    @Bean @Order(2)
    SecurityFilterChain webChain(HttpSecurity http) {
    http.authorizeHttpRequests(a -> a
    .requestMatchers("/auth/**").permitAll()
    .anyRequest().authenticated())
    .formLogin(f -> f.loginPage("/auth/login"));
    return http.build();
    }
    
    Other scenarios: admin console + public site, multi-tenant app, actuator endpoints with different auth.

## Q3: Who picks which chain runs?

    FilterChainProxy. For each incoming request:
    - Goes through chains in @Order sequence (lowest number first)
    - Checks the securityMatcher(...) on each chain
    - First match wins — that chain runs, others are skipped

    So /api/holdings → matches chain #1 → API chain runs. /dashboard → doesn't match #1 → matches #2 (no matcher = catch-all) → web chain runs.
    Key rule: put the more specific chain first (lower @Order), the catch-all last.

## Q:At startup app what happen ?

    | Component             | Startup                    | Every Request                         |
    | --------------------- | -------------------------- | ------------------------------------- |
    | DelegatingFilterProxy | ✅ Created/registered       | ✅ `doFilter()` called                 |
    | FilterChainProxy      | ✅ Created as a Spring bean | ✅ `doFilter()` called                 |
    | SecurityFilterChain   | ✅ Built once               | ❌ Not rebuilt; only selected and used |
    
                        Startup
                       │
                       ▼
    Create DelegatingFilterProxy      (Once)
    
    Create FilterChainProxy           (Once)
    
    Build SecurityFilterChains        (Once)
    
    --------------------------------------------
    
                 Every HTTP Request
                       │
                       ▼
    DelegatingFilterProxy.doFilter()
    
                    ↓
                    
                    FilterChainProxy.doFilter()
                    
                    ↓
                    
                    Find Matching SecurityFilterChain
                    
                    ↓
                    
                    Execute Filters
                    
                    ↓
                    
                    DispatcherServlet

## Q: Are DelegatingFilterProxy, FilterChainProxy, and SecurityFilterChain executed only during startup or on every request?

    Configured at startup. Executed every request.

    ┌───────────────────────┬───────────────────────────────────────────────────────────────┬────────────────────────────────────────────┐
    │       Component       │                            Startup                            │               Every request                │
    ├───────────────────────┼───────────────────────────────────────────────────────────────┼────────────────────────────────────────────┤
    │ DelegatingFilterProxy │ Created once, registered with Tomcat                          │ doFilter() runs                            │
    ├───────────────────────┼───────────────────────────────────────────────────────────────┼────────────────────────────────────────────┤
    │ FilterChainProxy      │ Created once, holds the list of all SecurityFilterChain beans │ doFilter() runs — picks the matching chain │
    ├───────────────────────┼───────────────────────────────────────────────────────────────┼────────────────────────────────────────────┤
    │ SecurityFilterChain   │ Configured once (rules + filter list built)                   │ Its filters execute in order               │
    └───────────────────────┴───────────────────────────────────────────────────────────────┴────────────────────────────────────────────┘
    
    SecurityFilterChain → Defines which security filters should be applied for a matching request.
    FilterChainProxy → Selects the first matching SecurityFilterChain for the request.
    VirtualFilterChain → Executes the filters in the selected SecurityFilterChain one by one.

    So: beans built at startup, filter methods called on every incoming HTTP request.

                        Request
                           │
                           ▼
                  DelegatingFilterProxy
                           │
                           ▼
                   FilterChainProxy
                           │
          Select matching SecurityFilterChain
                           │
                           ▼
          SecurityFilterChain (Configuration)
                           │
            Contains List<Filter>
                           │
                           ▼
                  VirtualFilterChain
                           │
           Executes filters one by one
                           │
         ┌─────────────────┼─────────────────┐
         ▼                 ▼                 ▼
    SecurityContext   Authentication   Authorization
    Filter             Filter           Filter

## Q: Servlet Filter vs Spring Security Filter
    
    | Servlet Filter                                                           | Spring Security Filter                                                                    |
    | ------------------------------------------------------------------------ | ----------------------------------------------------------------------------------------- |
    | Registered with Tomcat                                                   | Registered inside `SecurityFilterChain`                                                   |
    | Runs as part of the servlet filter chain                                 | Runs inside Spring Security after `DelegatingFilterProxy`                                 |
    | Implement `Filter`                                                       | Usually extend `OncePerRequestFilter`                                                     |
    | Configured in `web.xml` (traditional) or `FilterRegistrationBean` (Boot) | Configured using `HttpSecurity.addFilterBefore()`, `addFilterAfter()`, or `addFilterAt()` |

## Q : Spring Boot auto-registers any Filter?
    Because Spring Boot auto-registers any Filter bean into Tomcat's servlet filter chain — not Spring Security's chain.
    
    Why it runs
    
    Your class has:
    - @Component → Spring makes it a bean
      - extends OncePerRequestFilter → which implements jakarta.servlet.Filter
    
    Spring Boot has a rule: any Filter bean in the context is automatically added to the servlet filter chain by Tomcat. It runs on every request, regardless of SecurityFilterChain config.
    
    Two filter chains exist (not the same thing)
    
    Request
    │
    ▼
    Tomcat's Servlet Filter chain          ← LoggingFilter runs HERE (before Spring Security)
    │
    ▼
    DelegatingFilterProxy
    │
    ▼
    Spring Security's SecurityFilterChain  ← where CsrfFilter, LogoutFilter, etc. live
    │
    ▼
    DispatcherServlet → Controller
    
    To disable auto-registration
    
    Option 1 — remove @Component.
    
    Option 2 — explicitly register and disable:
    
    @Bean
    public FilterRegistrationBean<LoggingFilter> disableLoggingFilter(LoggingFilter filter) {
    FilterRegistrationBean<LoggingFilter> bean = new FilterRegistrationBean<>(filter);
    bean.setEnabled(false);
    return bean;
    }
    
    To scope it to specific URLs only
    
    @Bean
    public FilterRegistrationBean<LoggingFilter> loggingFilter(LoggingFilter filter) {
    FilterRegistrationBean<LoggingFilter> bean = new FilterRegistrationBean<>(filter);
    bean.addUrlPatterns("/api/*");  // only for /api/*
    return bean;
    }

---
---

# Part 2 — Architecture Deep Dive

---

## 23. Why Spring Security? (vs writing your own)

Spring Security is a security framework that provides:

| Feature | One line |
|---|---|
| Authentication | Who are you? |
| Authorization | Are you allowed? |
| Session Management | Remember the user between requests, stop session fixation |
| CSRF Protection | Stop other sites from posting with your cookie |
| Password Encoding | BCrypt/Argon2, never plain text |
| Remember Me | Stay logged in after the browser closes |
| OAuth2 | Authorization Server, Resource Server, Client |
| JWT | Validate Bearer tokens |
| LDAP | Login with company directory / Active Directory |
| Method Security | `@PreAuthorize` on Java methods |

**Why not write it yourself with an interceptor + `if` checks?**

| Writing your own | Spring Security |
|---|---|
| Security `if`s mixed into controllers | Separate layer, runs **before** the controller |
| Easy to forget one endpoint | `anyRequest().authenticated()` = **secure by default** |
| You must know every attack (session fixation, CSRF, timing attacks, header injection) | Years of fixes built in |
| One login type | Plug in many: form, Basic, JWT, OAuth2, LDAP, SAML |

> **Security first, business logic later.** The controller only runs if security said yes.

---

## 24. Complete architecture — one big picture

```
                 ┌──────────────┐
                 │   Browser    │
                 └──────┬───────┘
                        │ HTTP request
                        ▼
┌──────────────────────────────────────────────────────────────────────┐
│ TOMCAT (servlet container)                                           │
│                                                                      │
│  Servlet filter chain:                                               │
│   CharacterEncodingFilter → ... → DelegatingFilterProxy → ...        │
│                                         │                            │
│   ┌─────────────────────────────────────▼─────────────────────────┐  │
│   │ SPRING SECURITY (a Spring bean)                               │  │
│   │                                                               │  │
│   │  FilterChainProxy ("springSecurityFilterChain")               │  │
│   │     │  picks FIRST matching SecurityFilterChain               │  │
│   │     ▼                                                         │  │
│   │  SecurityFilterChain #1 (/api/**)   SecurityFilterChain #2    │  │
│   │     │                                (/**)                    │  │
│   │     ▼                                                         │  │
│   │  SecurityContextHolderFilter → CsrfFilter → LogoutFilter      │  │
│   │  → Authentication filters ───────────┐                        │  │
│   │  → AnonymousAuthenticationFilter     │                        │  │
│   │  → ExceptionTranslationFilter        ▼                        │  │
│   │  → AuthorizationFilter      AuthenticationManager             │  │
│   │                              (ProviderManager)                │  │
│   │                                 │                             │  │
│   │                                 ▼                             │  │
│   │                          AuthenticationProvider               │  │
│   │                          ├ UserDetailsService → DB            │  │
│   │                          └ PasswordEncoder                    │  │
│   │                                 │                             │  │
│   │                                 ▼                             │  │
│   │                       SecurityContextHolder (ThreadLocal)     │  │
│   └───────────────────────────────┬───────────────────────────────┘  │
│                                   ▼                                  │
│   DispatcherServlet → HandlerMapping → Controller → Service → Repo   │
└──────────────────────────────────────────────────────────────────────┘
                                    │
                                    ▼
                                 Database
```

---

## 25. Login sequence diagram (step by step)

`POST /login` with `username=bhanu&password=secret` (form login):

```mermaid
sequenceDiagram
    autonumber
    participant B as Browser
    participant T as Tomcat
    participant D as DelegatingFilterProxy
    participant F as FilterChainProxy
    participant U as UsernamePasswordAuthenticationFilter
    participant M as AuthenticationManager (ProviderManager)
    participant P as DaoAuthenticationProvider
    participant S as UserDetailsService
    participant DB as Database
    participant E as PasswordEncoder
    participant H as SecurityContextHolder
    participant SH as AuthenticationSuccessHandler

    B->>T: POST /login (username, password)
    T->>D: doFilter()
    D->>F: delegate to Spring bean
    F->>U: run matching chain's filters
    U->>U: build UsernamePasswordAuthenticationToken (unauthenticated)
    U->>M: authenticate(token)
    M->>P: supports(token)? yes → authenticate(token)
    P->>S: loadUserByUsername("bhanu")
    S->>DB: SELECT user + roles
    DB-->>S: row
    S-->>P: UserDetails (hashed password, roles)
    P->>E: matches(rawPassword, hash)
    E-->>P: true
    P-->>M: Authentication (authenticated, authorities)
    M-->>U: Authentication (credentials erased)
    U->>H: setContext(Authentication) + save in HttpSession
    U->>SH: onAuthenticationSuccess()
    SH-->>B: 302 redirect to saved URL or /dashboard
```

The same flow as plain text (if Mermaid doesn't render):

```
Browser ──POST /login──▶ Tomcat ──▶ DelegatingFilterProxy ──▶ FilterChainProxy
                                                                  │
                                         UsernamePasswordAuthenticationFilter
                                         creates UsernamePasswordAuthenticationToken
                                                                  │ authenticate()
                                                       AuthenticationManager (ProviderManager)
                                                                  │
                                                       DaoAuthenticationProvider
                                                ┌─────────────────┴──────────────────┐
                                     UserDetailsService                       PasswordEncoder
                                     loadUserByUsername() → DB                matches(raw, hash)
                                                └─────────────────┬──────────────────┘
                                                      Authentication (success)
                                                                  │
                                                   SecurityContextHolder + HttpSession
                                                                  │
                                                   AuthenticationSuccessHandler → 302 redirect
```

> ⚠️ **Common mistake:** after a successful `POST /login`, the request does **NOT** go to the DispatcherServlet or any controller. The filter **finishes the request itself** with a redirect (success handler) or `/login?error` (failure handler). Controllers run on the **next** request (`GET /dashboard`), which loads the user from the session.

**On failure:** `BadCredentialsException` → `AuthenticationFailureHandler` → redirect `/login?error`. The authentication filter handles its own failure. `ExceptionTranslationFilter` is not involved here.

---

## 26. The `Authentication` object — before and after login

`Authentication` is both the **input** to `authenticate()` and the **output**.

```
BEFORE (created by the filter)                AFTER (returned by provider)
┌────────────────────────────────────┐        ┌───────────────────────────────────────┐
│ UsernamePasswordAuthenticationToken│        │ UsernamePasswordAuthenticationToken   │
│ principal   = "bhanu"  (String)    │  ───▶  │ principal   = UserDetails object      │
│ credentials = "secret"             │        │ credentials = null  (erased!)         │
│ authorities = []                   │        │ authorities = [ROLE_USER, ROLE_ADMIN] │
│ authenticated = false              │        │ authenticated = true                  │
│ details = IP, sessionId            │        │ details = IP, sessionId               │
└────────────────────────────────────┘        └───────────────────────────────────────┘
```

| Field | Meaning |
|---|---|
| `principal` | Who: username before, `UserDetails` (or `Jwt`) after |
| `credentials` | Proof: password. **Erased after login** (`ProviderManager.eraseCredentialsAfterAuthentication = true`) |
| `authorities` | `Collection<GrantedAuthority>`: roles and permissions |
| `details` | Extra info: remote IP, session id (`WebAuthenticationDetails`) |
| `isAuthenticated()` | true only after a provider verified it |

Different login types use different `Authentication` classes:

| Login type | Authentication class |
|---|---|
| Form / Basic | `UsernamePasswordAuthenticationToken` |
| JWT | `JwtAuthenticationToken` |
| OAuth2 login | `OAuth2AuthenticationToken` |
| Remember-me | `RememberMeAuthenticationToken` |
| Not logged in | `AnonymousAuthenticationToken` |

---

## 27. `ProviderManager` and providers — class relationship

```
          «interface»
     AuthenticationManager
       authenticate(auth)
               ▲
               │ implements
        ProviderManager ─────────────────────── parent AuthenticationManager (optional)
               │ has List<AuthenticationProvider>          (asked if no provider matches)
     ┌─────────┼──────────────┬────────────────────┬──────────────────────┐
     ▼         ▼              ▼                    ▼                      ▼
DaoAuthentication  JwtAuthentication   LdapAuthentication   RememberMeAuthentication  Your custom
Provider           Provider            Provider             Provider                  Provider
     │                  │                    │
     ├ UserDetailsService  JwtDecoder        LDAP server
     │   → Database        → JWKS public key
     └ PasswordEncoder
```

**How `ProviderManager` picks a provider:**
1. Loop through providers.
2. `provider.supports(authentication.getClass())`? e.g. Dao supports `UsernamePasswordAuthenticationToken`, Jwt supports `BearerTokenAuthenticationToken`.
3. First provider that returns a non-null `Authentication` wins.
4. Throws `AuthenticationException` → stop, failure.
5. No provider supports it → ask the parent → still none → `ProviderNotFoundException`.

**Why this design:** you can support **many login types** in one app (DB users + LDAP + JWT) just by adding providers. The filters don't change.

---

## 28. `ExceptionTranslationFilter` — who decides 401 vs 403

It sits **just before `AuthorizationFilter`**, wraps it in a try/catch, and turns security exceptions into HTTP responses.

```
ExceptionTranslationFilter
   try {
       chain.doFilter()   ──▶  AuthorizationFilter throws an exception?
   } catch (...)
           │
  ┌────────┴───────────────────────────────────────┐
  ▼                                                ▼
AuthenticationException                    AccessDeniedException
(not logged in)                                    │
  │                                    ┌───────────┴────────────┐
  │                                    ▼                        ▼
  │                          user is ANONYMOUS          user is LOGGED IN
  │                                    │                        │
  ▼                                    ▼                        ▼
1. RequestCache.saveRequest()  (same as left side)     AccessDeniedHandler
2. AuthenticationEntryPoint                             → 403 Forbidden
   → form login: 302 to /login                            (or custom JSON / page)
   → REST/Basic/JWT: 401 Unauthorized
```

**Key points (interview-worthy):**
- An **anonymous** user hitting a protected URL gets `AccessDeniedException` from `AuthorizationFilter`. The filter sees "anonymous" and treats it as **not authenticated**, so the user is sent to the entry point (401 or login page), **not** 403.
- It only catches exceptions from filters **after** it (mainly `AuthorizationFilter`). Login failures in `UsernamePasswordAuthenticationFilter` are handled by that filter's `AuthenticationFailureHandler`.
- Customise with `.exceptionHandling(ex -> ex.authenticationEntryPoint(...).accessDeniedHandler(...))`. angle-app does this for `/api/**` to return JSON.

---

## 29. Authorization in Spring Security 6 — `AuthorizationManager`

```
Request (user already logged in)
        │
        ▼
AuthorizationFilter
        │ reads Authentication from SecurityContextHolder
        ▼
RequestMatcherDelegatingAuthorizationManager
        │ finds the first rule that matches the URL
        │   /admin/**  → AuthorityAuthorizationManager.hasRole("ADMIN")
        │   /public/** → permitAll
        │   anyRequest → AuthenticatedAuthorizationManager
        ▼
AuthorizationDecision(granted = true / false)
        │
   ┌────┴─────┐
 true       false → AccessDeniedException → ExceptionTranslationFilter → 401 / 403
   │
   ▼
DispatcherServlet → Controller
```

**One interface, one method:**
```java
@FunctionalInterface
public interface AuthorizationManager<T> {
    AuthorizationDecision check(Supplier<Authentication> authentication, T object);
}
```

**Custom rule example** (e.g. only during market hours):
```java
AuthorizationManager<RequestAuthorizationContext> marketHours = (auth, ctx) -> {
    LocalTime now = LocalTime.now(ZoneId.of("Asia/Kolkata"));
    boolean open = now.isAfter(LocalTime.of(9, 15)) && now.isBefore(LocalTime.of(15, 30));
    return new AuthorizationDecision(open && auth.get().isAuthenticated());
};

http.authorizeHttpRequests(a -> a
        .requestMatchers("/api/orders/**").access(marketHours)
        .anyRequest().authenticated());
```

| Old (≤ 5.x) | New (6.x) |
|---|---|
| `FilterSecurityInterceptor` | `AuthorizationFilter` |
| `AccessDecisionManager` + voters | `AuthorizationManager` |
| `authorizeRequests()` | `authorizeHttpRequests()` |
| `antMatchers()` / `mvcMatchers()` | `requestMatchers()` |
| `@EnableGlobalMethodSecurity` | `@EnableMethodSecurity` |
| `WebSecurityConfigurerAdapter` | `SecurityFilterChain` `@Bean` |

---

## 30. `SecurityContextHolder` and ThreadLocal

```
SecurityContextHolder
   └── SecurityContext
          └── Authentication
                 ├── Principal    = "bhanu"
                 ├── Credentials  = null (erased)
                 └── Authorities  = [ROLE_ADMIN, ROLE_USER]
```

**Each request has its own thread, so each has its own context:**

```
Request 1 (bhanu)  ──▶ Tomcat Thread-A ──▶ ThreadLocal ──▶ SecurityContext(bhanu, ROLE_ADMIN)
Request 2 (ravi)   ──▶ Tomcat Thread-B ──▶ ThreadLocal ──▶ SecurityContext(ravi,  ROLE_USER)
                                    ▲
                     users never see each other's authentication
```

**Lifecycle on one thread:**
```
request starts → SecurityContextHolderFilter loads context (session / token)
              → filters + controller + service read SecurityContextHolder.getContext()
request ends  → context CLEARED in finally{} (very important: Tomcat threads are pooled and reused)
```

**Storage strategies:**
| Mode | Meaning |
|---|---|
| `MODE_THREADLOCAL` *(default)* | Only the current thread sees it |
| `MODE_INHERITABLETHREADLOCAL` | Child threads created by this thread also see it |
| `MODE_GLOBAL` | One context for the whole JVM (desktop apps only) |

**Trap: `@Async` / thread pools lose the user.** A new thread has an empty context, so `getAuthentication()` returns `null`. Fix:
```java
@Bean
Executor taskExecutor() {
    ThreadPoolTaskExecutor pool = new ThreadPoolTaskExecutor();
    pool.initialize();
    return new DelegatingSecurityContextAsyncTaskExecutor(pool);  // copies context to worker thread
}
```

**WebFlux (our api-gateway) has no ThreadLocal**, because one request can hop across threads. It uses `ReactiveSecurityContextHolder`, which stores the context in the **Reactor Context**.

---

## 31. Tomcat + DispatcherServlet integration

**Two different filter chains exist:**
```
Tomcat's servlet filter chain                 (knows only jakarta.servlet.Filter)
 ├─ CharacterEncodingFilter
 ├─ ... other servlet filters
 ├─ DelegatingFilterProxy  ◀── Spring Boot registers it (order -100), name "springSecurityFilterChain"
 │        │
 │        └──▶ FilterChainProxy (Spring bean) ──▶ Spring Security's own filters
 │                                                  (Csrf, Authentication, Authorization...)
 └─ ...
        │
        ▼
DispatcherServlet  (the one servlet of Spring MVC)
```

**Why `DelegatingFilterProxy`?** Tomcat creates filters itself, **before** the Spring context is ready, and knows nothing about Spring beans. `DelegatingFilterProxy` is a plain servlet filter. On each request it looks up the bean named `springSecurityFilterChain` and calls it. It does **no security itself**, it is only a bridge.

In Spring Boot: `SecurityFilterAutoConfiguration` registers `DelegatingFilterProxyRegistrationBean` → you never write `web.xml`.

**DispatcherServlet is completely unaware of security.** By the time it runs:
- the user is already authenticated and authorized
- `SecurityContextHolder` already holds the `Authentication`

So the controller just reads it:
```java
@GetMapping("/me")
String me(Authentication auth,                         // full object
          Principal principal,                         // just the name
          @AuthenticationPrincipal UserDetails user) { // typed principal (or Jwt for JWT)
    return auth.getName() + " " + auth.getAuthorities();
}
```

```
Tomcat → Spring Security → DispatcherServlet → HandlerMapping → Controller → @ResponseBody → JSON
         (security)         (Spring MVC — never replaced by Spring Security)
```

---

## 32. What Spring Boot auto-configures (exactly)

| Auto-configuration | Creates | Backs off when you define |
|---|---|---|
| `SecurityAutoConfiguration` / `SpringBootWebSecurityConfiguration` | Default `SecurityFilterChain` (all authenticated, formLogin, httpBasic) | Your own `SecurityFilterChain` bean |
| `UserDetailsServiceAutoConfiguration` | `InMemoryUserDetailsManager` with user `user` + random password (`{noop}` prefix) | `UserDetailsService`, `AuthenticationProvider`, `AuthenticationManager` bean (or OAuth2 / resource-server config) |
| `SecurityFilterAutoConfiguration` | Registers `DelegatingFilterProxy` in Tomcat | — |
| `@EnableWebSecurity` (added by Boot) | `FilterChainProxy`, `HttpSecurity` prototype, `AuthenticationConfiguration` | — |

> ⚠️ **Correction to a common note:** Spring Boot does **not** create a `PasswordEncoder` bean. If you don't define one, Spring Security uses a `DelegatingPasswordEncoder` internally (reads `{bcrypt}`, `{noop}`... prefixes). The `AuthenticationManager` is built by Spring Security's `AuthenticationConfiguration` from your `UserDetailsService` + `PasswordEncoder` beans.

---

## 33. JWT flow inside Spring Security

```mermaid
sequenceDiagram
    autonumber
    participant C as Client
    participant AS as Auth Server
    participant BF as BearerTokenAuthenticationFilter
    participant JP as JwtAuthenticationProvider
    participant JD as JwtDecoder
    participant CV as JwtAuthenticationConverter
    participant H as SecurityContextHolder
    participant AF as AuthorizationFilter
    participant CT as Controller

    C->>AS: POST /oauth2/token (login / client credentials)
    AS-->>C: access_token (JWT, signed with private key)
    Note over C: stores token (memory / secure cookie)
    C->>BF: GET /orders  Authorization: Bearer eyJ...
    BF->>JP: authenticate(BearerTokenAuthenticationToken)
    JP->>JD: decode(token)
    JD->>JD: verify signature with JWKS public key (cached by kid), check exp / iss
    JD-->>JP: Jwt (claims)
    JP->>CV: convert(jwt) → scope/roles → authorities
    CV-->>JP: JwtAuthenticationToken
    JP-->>BF: authenticated
    BF->>H: set Authentication (no session — stateless)
    BF->>AF: continue chain
    AF->>AF: hasAuthority("SCOPE_orders.read")?
    AF->>CT: allowed
    CT-->>C: 200 JSON
```

**Modern vs old way:**
| Old tutorials | Modern Spring (use this) |
|---|---|
| Write `JwtFilter extends OncePerRequestFilter`, parse with jjwt, set context by hand | `.oauth2ResourceServer(o -> o.jwt(Customizer.withDefaults()))` + `spring.security.oauth2.resourceserver.jwt.issuer-uri` |

Full JWT topic: [`docs/discussion/jwt/01-deep-dive.md`](../../discussion/jwt/01-deep-dive.md)

---

## 34. OAuth2 authorization-code flow

```mermaid
sequenceDiagram
    autonumber
    participant U as User (Browser)
    participant C as Client App (oauth2Login)
    participant AS as Authorization Server
    participant RS as Resource Server (API)

    U->>C: GET /dashboard
    C-->>U: 302 → AS /oauth2/authorize?client_id&redirect_uri&scope&code_challenge
    U->>AS: login page (user types password HERE, not in client)
    AS-->>U: 302 → C /login/oauth2/code?code=xyz
    U->>C: GET /login/oauth2/code?code=xyz
    C->>AS: POST /oauth2/token (code + client secret / PKCE verifier)  [back channel]
    AS-->>C: access_token (JWT) + refresh_token (+ id_token if OIDC)
    C->>RS: GET /api/data  Authorization: Bearer <access_token>
    RS->>RS: Spring Security validates JWT (section 33)
    RS-->>C: 200 data
    C-->>U: dashboard page
```

| Spring piece | OAuth2 role | Config |
|---|---|---|
| Spring Authorization Server | Authorization Server | `spring-security-oauth2-authorization-server` |
| Resource Server | API protecting data | `.oauth2ResourceServer(o -> o.jwt())` |
| OAuth2 Client | App that logs the user in | `.oauth2Login()` |

Grant types: **authorization code + PKCE** (users), **client credentials** (service-to-service), **refresh token**. Password and implicit grants are removed in OAuth 2.1.

---

## 35. Extension points — everything can be replaced

**Can we override Spring Security? YES. Nearly every piece is an interface or a `@Bean`.**

```
               Request
                  │
     ┌────────────▼────────────┐
     │ SecurityFilterChain     │ ◀── ① @Bean SecurityFilterChain (rules, which filters)
     │                         │ ◀── ② addFilterBefore/After/At(customFilter)  (OncePerRequestFilter)
     │  Authentication filter  │ ◀── ③ extend UsernamePasswordAuthenticationFilter /
     │        │                │       AbstractAuthenticationProcessingFilter
     │        ▼                │
     │  AuthenticationManager  │ ◀── ④ @Bean AuthenticationManager
     │        │                │
     │  AuthenticationProvider │ ◀── ⑤ @Bean AuthenticationProvider (OTP, legacy system...)
     │   ├ UserDetailsService  │ ◀── ⑥ @Bean UserDetailsService (load from JPA)
     │   └ PasswordEncoder     │ ◀── ⑦ @Bean PasswordEncoder
     │        │                │
     │  success / failure      │ ◀── ⑧ AuthenticationSuccessHandler / FailureHandler
     │        │                │
     │  AuthorizationFilter    │ ◀── ⑨ AuthorizationManager (custom rule)
     │        │                │
     │  exceptions             │ ◀── ⑩ AuthenticationEntryPoint (401) / AccessDeniedHandler (403)
     │  logout                 │ ◀── ⑪ LogoutHandler / LogoutSuccessHandler
     └────────────┬────────────┘
                  ▼
             Controller          ◀── ⑫ @PreAuthorize / custom PermissionEvaluator
```

| # | Want to change | Replace / implement |
|---|---|---|
| 1 | URL rules, login types | `@Bean SecurityFilterChain` |
| 2 | Extra check on every request (API key, 2FA, rate limit, correlation id) | `OncePerRequestFilter` + `addFilterBefore/After/At` |
| 3 | New login request format (JSON login body) | Extend `UsernamePasswordAuthenticationFilter` |
| 4 | Whole authentication process | `@Bean AuthenticationManager` |
| 5 | How credentials are verified (OTP, external API) | `@Bean AuthenticationProvider` |
| 6 | Where users come from | `@Bean UserDetailsService` |
| 7 | Hash algorithm | `@Bean PasswordEncoder` |
| 8 | What happens after login success / fail | `AuthenticationSuccessHandler` / `AuthenticationFailureHandler` |
| 9 | Custom URL permission logic | `AuthorizationManager` |
| 10 | 401 / 403 response format | `AuthenticationEntryPoint` / `AccessDeniedHandler` |
| 11 | After logout | `LogoutSuccessHandler` |
| 12 | Object-level permission (`hasPermission(#id,'Order','WRITE')`) | `PermissionEvaluator` |

**Example ⑤ — custom `AuthenticationProvider`:**
```java
@Component
public class OtpAuthenticationProvider implements AuthenticationProvider {

    private final OtpService otpService;

    public OtpAuthenticationProvider(OtpService otpService) { this.otpService = otpService; }

    @Override
    public Authentication authenticate(Authentication auth) {
        String phone = auth.getName();
        String otp = (String) auth.getCredentials();
        if (!otpService.verify(phone, otp)) {
            throw new BadCredentialsException("Invalid OTP");
        }
        return new UsernamePasswordAuthenticationToken(phone, null,
                List.of(new SimpleGrantedAuthority("ROLE_USER")));
    }

    @Override
    public boolean supports(Class<?> type) {
        return UsernamePasswordAuthenticationToken.class.isAssignableFrom(type);
    }
}
```

**Example ② — custom filter in the chain:**
```java
public class ApiKeyFilter extends OncePerRequestFilter {
    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String key = req.getHeader("X-API-KEY");
        if (key != null && isValid(key)) {
            var auth = new UsernamePasswordAuthenticationToken("api-client", null,
                    List.of(new SimpleGrantedAuthority("ROLE_API")));
            SecurityContextHolder.getContext().setAuthentication(auth);
        }
        chain.doFilter(req, res);   // ALWAYS continue the chain
    }
}

http.addFilterBefore(new ApiKeyFilter(), UsernamePasswordAuthenticationFilter.class);
```
> ⚠️ Don't also annotate it `@Component`, or Spring Boot registers it **again** in Tomcat's chain (see the "Spring Boot auto-registers any Filter" Q above).

**Real examples in my projects:** angle-app `TwoFactorAuthenticationFilter`, `RateLimitFilter`, `CustomAuthenticationFailureHandler`, `CustomLogoutSuccessHandler`, `ApiAuthenticationEntryPoint`. api-gateway `ApiKeyAuthenticationConverter`, `AdminJwtAuthenticationConverter`.

---

## 36. Most important interfaces

| Interface | Job | Default implementation |
|---|---|---|
| `Authentication` | Holds principal + credentials + authorities | `UsernamePasswordAuthenticationToken` |
| `AuthenticationManager` | Entry point for `authenticate()` | `ProviderManager` |
| `AuthenticationProvider` | Verifies one credential type | `DaoAuthenticationProvider` |
| `UserDetails` | User record (username, hash, roles, locked, enabled) | `User` |
| `UserDetailsService` | `loadUserByUsername()` | `InMemoryUserDetailsManager`, `JdbcUserDetailsManager` |
| `GrantedAuthority` | One permission / role string | `SimpleGrantedAuthority` |
| `PasswordEncoder` | `encode()`, `matches()` | `DelegatingPasswordEncoder` → `BCryptPasswordEncoder` |
| `SecurityFilterChain` | Matcher + list of filters | `DefaultSecurityFilterChain` |
| `SecurityContext` | Holds the `Authentication` | `SecurityContextImpl` |
| `SecurityContextRepository` | Load / save context between requests | `HttpSessionSecurityContextRepository` |
| `AuthorizationManager` | Allow / deny decision | `AuthorityAuthorizationManager` |
| `AuthenticationEntryPoint` | Response when not logged in (401 / redirect) | `LoginUrlAuthenticationEntryPoint` |
| `AccessDeniedHandler` | Response when not allowed (403) | `AccessDeniedHandlerImpl` |

---

## 37. Interview Q&A — "Why does X exist?"

**Q: Why `DelegatingFilterProxy`?**
> Tomcat knows only servlet filters, not Spring beans, and creates filters before the Spring context exists. `DelegatingFilterProxy` is a plain filter registered in Tomcat that, per request, looks up the Spring bean `springSecurityFilterChain` and delegates to it. It's a bridge and does no security itself.

**Q: Why `FilterChainProxy`?**
> It's the real entry point of Spring Security. It holds all `SecurityFilterChain`s, picks the first one matching the request, runs its filters, and also clears the `SecurityContext` at the end and applies the HTTP firewall (blocks malicious URLs). One bean registered in Tomcat instead of 15 separate filters.

**Q: Why `AuthenticationManager`?**
> One simple entry point (`authenticate()`) for all filters. The filters don't care *how* a credential is checked. It delegates to providers.

**Q: Why `AuthenticationProvider`?**
> To support many login mechanisms side by side (database, LDAP, JWT, OAuth2, SAML, OTP). Each provider says which `Authentication` type it `supports()`.

**Q: Why `UserDetailsService`?**
> It separates *loading the user* (DB, LDAP, API) from *checking the password*. You change the user source without touching authentication logic.

**Q: Why `PasswordEncoder`?**
> Passwords are never stored or compared as plain text. It hashes with salt (BCrypt) and compares safely.

**Q: Why `SecurityContextHolder`?**
> So any code on the current request thread (controller, service, audit) can get the logged-in user without passing it as a parameter. It's ThreadLocal, so each request is isolated.

**Q: Why `OncePerRequestFilter`?**
> A request can pass through the filter chain more than once (forward, include, error dispatch). `OncePerRequestFilter` guarantees your custom logic runs **once per request**, for example not validating the token twice.

**Q: Why `ExceptionTranslationFilter`?**
> It turns security exceptions into HTTP responses. Not authenticated → `AuthenticationEntryPoint` (401 / login redirect, saving the original request). Authenticated but denied → `AccessDeniedHandler` (403).

**Q: How many filters does Spring Security have?**
> 30+ filter types exist in total. A default chain uses about **15**. Which ones run depends on your config (`formLogin` adds `UsernamePasswordAuthenticationFilter`, `oauth2ResourceServer` adds `BearerTokenAuthenticationFilter`...). Turn on `logging.level.org.springframework.security=TRACE` to see the exact list at startup.

**Q: After `POST /login` succeeds, does the controller run?**
> No. The authentication filter ends the request with the success handler (redirect). Controllers run on the next request.

**Q: Can we replace Spring Security components?**
> Yes, nearly all of them: chain, provider, user service, encoder, handlers, entry point, authorization manager, filters (see section 35).

---

## 38. Cheat sheet + final one-liner

```
Tomcat
  ↓
DelegatingFilterProxy          bridge: Tomcat → Spring bean
  ↓
FilterChainProxy               picks first matching SecurityFilterChain
  ↓
Security Filters               SecurityContextHolder · CSRF · Logout · Auth filters · Anonymous
  ↓                                                     · ExceptionTranslation · Authorization
AuthenticationManager          (ProviderManager) — only when credentials are present
  ↓
AuthenticationProvider         Dao / Jwt / Ldap / custom
  ↓
UserDetailsService + PasswordEncoder
  ↓
SecurityContextHolder          ThreadLocal: Authentication(principal, authorities)
  ↓
AuthorizationFilter            AuthorizationManager: permitAll / hasRole / authenticated
  ↓                            fail → ExceptionTranslationFilter → 401 / 403
DispatcherServlet
  ↓
Controller → Service → Repository → Database
```

**Remember three numbers:** 401 = who are you? · 403 = not allowed · login POST = never reaches the controller.

### Final interview one-liner
> **Spring Security is a servlet-filter-based framework that intercepts every HTTP request before it reaches Spring MVC. Tomcat hands the request to `DelegatingFilterProxy`, which delegates to `FilterChainProxy`, which picks the matching `SecurityFilterChain`. Authentication filters pass credentials to the `AuthenticationManager`, which uses an `AuthenticationProvider` (`UserDetailsService` + `PasswordEncoder`, or a JWT decoder) and stores the result in the ThreadLocal `SecurityContextHolder`. `AuthorizationFilter` then checks access with an `AuthorizationManager`, and only if allowed does the request reach the `DispatcherServlet` and the controller.**
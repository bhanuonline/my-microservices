# Spring Security — What to Say in the Interview

> Short, spoken answers. Full explanation is in [01-deep-dive.md](01-deep-dive.md).
> Pattern: **What → Why → How → Where I used it → Trade-off**

---

## Q1. What is Spring Security? — 30-second answer

> "Spring Security is the security framework for Spring apps. It handles **authentication**, who you are, and **authorization**, what you're allowed to do. It also gives session management, CSRF protection, password encoding, remember-me, OAuth2 and JWT support, LDAP and method-level security.
> It works as a **chain of servlet filters** that runs **before the DispatcherServlet**, so a request that isn't authenticated or allowed never reaches the controller. Security stays separate from business code."

---

## Q2. How have you used it? — 2-minute project story

> "I've used it in two styles.
>
> First, a **browser-based trading app**. I configured **four SecurityFilterChains** with `@Order`. `/api/**` uses HTTP Basic or the existing browser session, with policy `NEVER`, no CSRF, and JSON 401 and 403 responses for the React frontend. `/actuator/**` is stateless Basic, admin only. `/admin/**` and the main web chain use **form login** with sessions, **CSRF**, **persistent remember-me** stored in MySQL, and a custom **TOTP two-factor filter** placed after the username-password filter. Passwords are **BCrypt**, and users are loaded with a JPA `UserDetailsService`.
>
> Second, **microservices**. I have an **OAuth2 Authorization Server** that issues RS256-signed **JWTs**, and the **API gateway** is a **resource server** that validates them, or an API key, and relays the token downstream. On the auth-server admin APIs I use **method security**: `@PreAuthorize` with fine-grained scopes like `admin.read`, `admin.write` and `admin.unlock`.
>
> So for browser apps I use session, CSRF and remember-me. For APIs I use stateless JWT with OAuth2."

---

## Q3. One-liners for each feature (if they ask "explain X")

| Feature | Say this |
|---|---|
| **Authentication** | "A filter reads the credential, `AuthenticationManager` passes it to the right `AuthenticationProvider` (DAO, JWT, LDAP), and the result goes into `SecurityContextHolder`." |
| **Authorization** | "URL rules in the filter chain, checked by `AuthorizationFilter` with `AuthorizationManager` in Spring 6, plus method-level `@PreAuthorize`. 401 means not authenticated, 403 means not allowed." |
| **Session management** | "Default is a session with `IF_REQUIRED` policy. I use `STATELESS` for token APIs. Spring changes the session id on login to stop session fixation, and can limit concurrent sessions." |
| **CSRF** | "It stops another site from using the user's cookie to send a POST. Spring requires a random token on state-changing requests. Keep it on for cookie auth. It's safe to disable for Bearer-token APIs." |
| **Password encoding** | "BCrypt: slow, salted, adjustable cost. `DelegatingPasswordEncoder` stores a prefix like `{bcrypt}` so we can migrate algorithms without forcing a reset." |
| **Remember me** | "A long-lived cookie that logs the user in again. I used the **persistent** version: series and token in a DB table, the token rotates on each use, and reuse of an old token is detected as theft. Sensitive actions still need full login." |
| **OAuth2** | "A standard for issuing and using tokens. Spring has three parts: Authorization Server, Resource Server and Client. Use authorization code with PKCE for users and client credentials for services." |
| **JWT** | "A signed, self-contained token. The resource server checks it locally with the issuer's public key, so APIs stay stateless." → see [JWT answers](../jwt/02-interview-answers.md) |
| **LDAP** | "Login against a company directory like Active Directory, usually bind authentication with groups mapped to roles. I haven't used it in a project, but in Spring it's just another provider." |
| **Method security** | "`@EnableMethodSecurity` + `@PreAuthorize`/`@PostAuthorize`. It protects the method no matter who calls it, and can check data like `#id == authentication.name`. It's AOP-based, so self-invocation skips it." |

---

## Follow-up questions (rapid fire)

| Question | Short answer |
|---|---|
| Where does Spring Security sit? | Servlet filter (`DelegatingFilterProxy` → `FilterChainProxy`) before `DispatcherServlet`. |
| Why multiple filter chains? | Different URL groups need different rules (browser session vs API token). First match by `@Order` wins. |
| 401 vs 403? | 401 = who are you? (`AuthenticationEntryPoint`). 403 = I know you, not allowed (`AccessDeniedHandler`). |
| `hasRole` vs `hasAuthority`? | `hasRole("ADMIN")` = `hasAuthority("ROLE_ADMIN")`. |
| `NEVER` vs `STATELESS`? | NEVER won't create a session but uses one if it exists. STATELESS ignores sessions completely. |
| What is session fixation? | Attacker plants a session id before login. Fix: new id at login (`changeSessionId`, the default). |
| When is disabling CSRF OK? | When auth isn't sent automatically by the browser (Bearer header). Not with session cookies. |
| Why not SHA-256 for passwords? | Too fast to brute-force. Use BCrypt/Argon2 (slow, salted). |
| Remember-me token vs persistent? | Hash cookie (no DB, can't revoke) vs DB series+token (revocable, theft detection). |
| Is a remember-me user fully authenticated? | No. Use `fullyAuthenticated()` for sensitive operations. |
| `@PreAuthorize` not working? | Missing `@EnableMethodSecurity`, or self-invocation inside the same class. |
| `@Secured` vs `@PreAuthorize`? | `@Secured` = roles only. `@PreAuthorize` = SpEL, params, any expression. |
| OAuth2 vs OIDC? | OAuth2 = access (authorization). OIDC = adds ID token for identity (login). |
| Which grant for service-to-service? | Client credentials. |
| How to add custom security logic (2FA, API key, rate limit)? | Custom filter with `addFilterBefore/After/At`. I did all three. |
| How to get the current user? | `Authentication`/`Principal` param, `@AuthenticationPrincipal`, or `SecurityContextHolder.getContext()`. |
| What changed in Spring Security 6? | Lambda DSL only (no `WebSecurityConfigurerAdapter`), `authorizeHttpRequests` + `AuthorizationManager`, `@EnableMethodSecurity`, `requestMatchers` instead of `antMatchers`. |

---

## Tip: if you get stuck
Come back to the two questions: *"Spring Security answers **who are you** and **are you allowed**, in filters before the controller. Everything else, like sessions, CSRF, remember-me and JWT, is either **how we remember who you are** or **how we stop someone from pretending to be you**."*

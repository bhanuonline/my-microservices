# JWT — Deep Dive

> Read this to **understand**. For what to **say** in the interview, see [02-interview-answers.md](02-interview-answers.md).

---

## 1. The problem JWT solves (start here, always)

HTTP is stateless. After a user logs in, every next request must prove *"I am Bhanu and I am allowed to do this"*.

**Old way — server session:**

```
Login  → server creates session {id: abc123, user: bhanu, roles: [USER]} in memory/Redis
       → sends cookie JSESSIONID=abc123
Request → server receives abc123 → looks it up in session store → finds user
```

This works for one server. In microservices it hurts:

- 10 services × 3 instances = 30 places that must **look up the same session** → need a shared Redis, or sticky sessions.
- Every request = one extra network call to the session store.
- Session store becomes a **single point of failure** and a bottleneck.

**JWT way — self-contained token:**

```
Login  → auth server creates a token that CONTAINS the user info + a signature
Request → any service checks the signature with a public key → trusts the content
          (no database, no network call)
```

> **One line:** JWT moves the "who is this user" information *from the server's memory into the token itself*, and the signature makes it tamper-proof.

---

## 2. What a JWT is

**JWT = JSON Web Token** (RFC 7519). A compact, URL-safe string with 3 parts separated by dots:

```
eyJhbGciOiJSUzI1NiIsImtpZCI6IjEyMyJ9 . eyJzdWIiOiJiaGFudSIsInJvbGVzIjpbIlVTRVIiXX0 . SflKxwRJSMeKKF2QT4fwpMeJf36POk6yJV
         HEADER                                  PAYLOAD                                     SIGNATURE
```

### Header
```json
{ "alg": "RS256", "typ": "JWT", "kid": "6f1c-..." }
```
- `alg` — algorithm used to sign.
- `kid` — key id: tells the verifier *which* public key to use (important for key rotation).

### Payload (claims)
```json
{
  "iss": "http://localhost:8095",     // issuer – who created it
  "sub": "bhanu",                     // subject – who it is about
  "aud": "shop-api",                  // audience – who it is for
  "exp": 1765540800,                  // expiry (epoch seconds)
  "iat": 1765537200,                  // issued at
  "jti": "a1b2c3",                    // unique token id
  "scope": "read write",              // custom / OAuth claims
  "roles": ["USER"]
}
```
- **Registered claims:** `iss, sub, aud, exp, nbf, iat, jti`.
- **Custom claims:** anything you add (`roles`, `tenantId`, ...).

### Signature
```
RSASHA256( base64url(header) + "." + base64url(payload), privateKey )
```

### ⚠️ The #1 misunderstanding
Header and payload are only **Base64URL-encoded, not encrypted**. Anyone can paste the token into jwt.io and read it.

- **Signed (JWS)** = integrity: nobody can *change* it. Everyone can *read* it. ← 99% of JWTs
- **Encrypted (JWE)** = confidentiality: nobody can *read* it.

➡️ **Never put passwords, PAN, card numbers, or personal data in a JWT payload.**

---

## 3. How signing works — HS256 vs RS256

| | HS256 (symmetric) | RS256 / ES256 (asymmetric) |
|---|---|---|
| Keys | One shared secret | Private key signs, public key verifies |
| Who can create tokens | **Anyone who can verify** (same secret) | Only the auth server |
| Key distribution | Must copy secret to every service 😬 | Publish public key at `/oauth2/jwks` |
| Good for | Single monolith | **Microservices** |

**Why RS256 for microservices:** if `order-service` is hacked with HS256, the attacker has the secret and can **mint admin tokens**. With RS256 they only get a public key — useless for creating tokens.

### Verification steps (what Spring does for you)
1. Split token into 3 parts.
2. Read `kid` from header → fetch matching public key from JWKS (cached).
3. Recompute signature, compare → if mismatch → **401**.
4. Check `exp` (not expired), `nbf`, `iss` (matches configured issuer), optionally `aud`.
5. Convert claims → `Authentication` with authorities.

---

## 4. How it works in MY project (use this in the interview)

```
 ┌────────┐   1. POST /oauth2/token      ┌───────────────┐
 │ Client │ ───────────────────────────▶ │  auth-server  │  Spring Authorization Server
 │ (UI)   │ ◀─────────────────────────── │  :8095        │  signs JWT with RSA private key
 └────────┘   2. access_token (JWT)      └───────┬───────┘  publishes public key at /oauth2/jwks
     │                                           │
     │ 3. GET /orders                            │ 4. gateway fetches JWKS once (cached)
     │    Authorization: Bearer eyJ...           ▼
     │                                   ┌───────────────┐
     └─────────────────────────────────▶ │  api-gateway  │  validates signature, exp, iss
                                         │  :8080        │  maps scope/roles → authorities
                                         └───────┬───────┘  /admin/** needs SCOPE_admin or ROLE_ADMIN
                                                 │ 5. TokenRelay → forwards same JWT
                                                 ▼
                                    order-service / product-service ...
```

### Code pieces

**auth-server — RSA key with `kid`** (`infra/auth-server/.../config/Jwks.java`)
```java
KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
generator.initialize(2048);
return new RSAKey.Builder(publicKey).privateKey(privateKey)
        .keyID(UUID.randomUUID().toString())   // kid → enables rotation
        .build();
```
Keys are also stored via `JpaSigningKeyStore` / `VaultSigningKeyStore` so they survive restarts (a new random key on every restart would invalidate all tokens).

**api-gateway — just one property to become a resource server** (`application.yml`)
```yaml
spring.security.oauth2.resourceserver.jwt:
  issuer-uri: http://localhost:8095
```
Spring reads `http://localhost:8095/.well-known/openid-configuration` → finds `jwks_uri` → downloads the public keys → validates every token **locally**.

**api-gateway — rules** (`GatewaySecurityConfig.java`)
```java
.pathMatchers("/actuator/**", "/fallback/**").permitAll()
.pathMatchers("/admin/**").hasAnyAuthority("SCOPE_admin", "ROLE_ADMIN")
.anyExchange().authenticated()
.oauth2ResourceServer(o -> o.jwt(j -> j.jwtAuthenticationConverter(
        new AdminJwtAuthenticationConverter(adminProps))));
```

**Custom converter** (`AdminJwtAuthenticationConverter.java`) — default Spring only maps `scope` → `SCOPE_*`. I added mapping of a `roles` claim → `ROLE_*`, accepting both list and CSV/space-separated strings, so it works with different identity providers.

**TokenRelay** — gateway forwards the same Bearer token downstream so services can also know the user (`sub`) for auditing (`RouteAuditEntity` stores `actor` = JWT `sub`).

**csrf disabled** — safe here because auth is via `Authorization` header, not cookies. Browsers don't attach headers automatically, so CSRF doesn't apply.

---

## 5. Why JWT (and not session) — the "why did you use it" answer

1. **Stateless → horizontal scaling**: add gateway instances without shared session store.
2. **No network call per request**: verification is CPU only (signature check with a cached public key).
3. **One token, many services**: gateway and downstream services all trust the same issuer.
4. **Standard**: OAuth2 / OIDC use JWT; Spring Security supports it with one property; works with Keycloak, Okta, Auth0 if we switch.
5. **Carries authorization data**: roles/scopes travel with the request — no user DB lookup.

---

## 6. Where to use / where NOT to use

**Use JWT for:**
- Access tokens in microservices / APIs (our case).
- Service-to-service auth (`client_credentials` grant).
- SSO / OpenID Connect ID tokens.
- Short-lived signed links (password reset, email verify).

**Avoid JWT when:**
- Simple monolith with server-rendered pages → plain session is simpler and revocable.
- You need **instant logout / revoke** for every request (banking admin panel) → opaque token + introspection, or session.
- You'd put large data in it → token goes on every request (header size limits ~8 KB).

---

## 7. Problems with JWT and how to handle them (senior-level part)

| Problem | Why it happens | Fix |
|---|---|---|
| **Can't revoke** before expiry | Server doesn't store it | Short access token (5–15 min) + refresh token (revocable, stored server-side). For emergencies: denylist of `jti` in Redis until `exp` |
| **Token stolen** | XSS reads localStorage | Store in memory or `HttpOnly; Secure; SameSite` cookie; BFF pattern (our `bff/` module keeps tokens on server) |
| **`alg: none` attack** | Lib trusts header's alg | Server fixes allowed algs (Spring does) |
| **Alg confusion** (RS256→HS256 using public key as secret) | Same | Pin algorithm, use maintained library |
| **Key leak / rotation** | Keys live forever | `kid` + JWKS with multiple keys; add new key, sign with new, keep old until old tokens expire |
| **Stale roles** | Role changed but old token still says ADMIN | Short expiry; re-issue on refresh |
| **Clock skew** between servers | `exp` slightly off | Small allowed skew (Spring default 60s) |
| **Token too big** | Too many claims | Keep only ids/roles; fetch details from service |

### Access token vs refresh token
| | Access token | Refresh token |
|---|---|---|
| Format | JWT | Usually opaque random string |
| Lifetime | Short (minutes) | Long (hours/days) |
| Sent to | Every API | Only auth server `/oauth2/token` |
| Revocable | Not really | Yes (stored in DB) |

In our auth-server the TTLs are per client (`accessTokenTimeToLive`, `refreshTokenTimeToLive` in `ClientAdminService`).

---

## 8. JWT vs OAuth2 vs session (common confusion)

- **OAuth2** = a *protocol/framework* for getting a token (grant types: auth code + PKCE, client credentials, refresh).
- **JWT** = a *token format*. OAuth2 access tokens *can* be JWT or opaque.
- **OIDC** = identity layer on OAuth2; its **ID token is always JWT**.
- **Session** = server-side state + cookie.

So: *"We use OAuth2 (Spring Authorization Server) to issue tokens, and the token format is JWT signed with RS256."*

---

## 9. "Spring Security already handles security — why do we need JWT?"

This question tests whether you know the difference between **the framework** and **the credential**.

### The key idea: they do different jobs

| | Spring Security | JWT |
|---|---|---|
| What it is | A **framework** (filter chain) | A **token format** (a piece of data) |
| Job | *Check* every request: who is it? allowed or not? | *Carry* the proof of who the user is |
| Analogy | Security **guard** at the office door | The **ID card** you show the guard |

The guard (Spring Security) doesn't know you by himself. On every request he needs **some proof**. Spring Security supports several kinds of proof:

| Proof (credential) | How Spring checks it | Problem in microservices |
|---|---|---|
| Username + password every time (HTTP Basic) | Checks password in DB on **every** request | Password sent everywhere, DB hit every call |
| Session cookie (`JSESSIONID`) — **Spring's default form login** | Looks up session in server memory | Memory is per instance → need sticky sessions or shared Redis |
| **JWT Bearer token** | Verifies signature with public key | ✅ No lookup, any instance, any service |

So **Spring Security does not replace JWT, and JWT does not replace Spring Security.**
- JWT alone = just a string. Someone has to parse it, verify it, check expiry, and block requests → **Spring Security does that.**
- Spring Security alone = by default it uses **server sessions**, which don't scale well across many services → **JWT gives it a stateless credential.**

> **One line:** Spring Security is the *engine* that enforces security; JWT is the *fuel* it reads on every request. JWT helps Spring by letting it authenticate a request **without keeping session state**.

### How Spring handles a JWT internally (step by step)

Our gateway is WebFlux (reactive). The class names in brackets are for a normal servlet (Spring MVC) service.

```
Request: GET /orders   Authorization: Bearer eyJhbGc...
   │
   ▼
1. Security filter chain runs (SecurityWebFilterChain)      [SecurityFilterChain]
   │
   ▼
2. AuthenticationWebFilter + ServerBearerTokenAuthenticationConverter
   → pulls the token out of the "Authorization: Bearer" header
                                                            [BearerTokenAuthenticationFilter]
   │
   ▼
3. JwtReactiveAuthenticationManager → ReactiveJwtDecoder (Nimbus)
   → gets public key from JWKS (cached, by kid)
   → checks signature, exp, nbf, iss                        [JwtAuthenticationProvider → JwtDecoder]
   │   ✗ invalid → 401 Unauthorized
   ▼
4. JwtAuthenticationConverter → OUR AdminJwtAuthenticationConverter
   → claims "scope" → SCOPE_*,  "roles" → ROLE_*
   → builds JwtAuthenticationToken (principal = sub)
   │
   ▼
5. Stored in the SecurityContext (ReactiveSecurityContextHolder) [SecurityContextHolder]
   │
   ▼
6. Authorization rules run:
   .pathMatchers("/admin/**").hasAnyAuthority("SCOPE_admin","ROLE_ADMIN")
   │   ✗ missing authority → 403 Forbidden
   ▼
7. Request reaches the route / controller.
   Controller can read the user: @AuthenticationPrincipal Jwt jwt → jwt.getSubject()
```

**What *I* wrote vs what Spring did:**
- Spring did steps 1, 2, 3, 5 automatically: I only set `issuer-uri` and called `.oauth2ResourceServer(o -> o.jwt(...))`.
- I wrote step 4 (custom converter) and step 6 (the URL rules).

### Before and after JWT in Spring (to show the difference)

**Without JWT (default session-based):**
```java
http.formLogin(Customizer.withDefaults());   // login page → creates HttpSession → JSESSIONID cookie
// each request: Spring loads SecurityContext from the session (server memory)
```

**With JWT (resource server):**
```java
http.csrf(csrf -> csrf.disable())                          // no cookies → no CSRF risk
    .sessionManagement(s -> s.sessionCreationPolicy(STATELESS))  // servlet apps: never create a session
    .oauth2ResourceServer(o -> o.jwt(Customizer.withDefaults())); // read Bearer JWT on every request
```
Every request now brings its own proof. No server memory, so we can run 1 or 50 instances.

### How JWT helps Spring (summary list)
1. **Stateless**: Spring builds the `SecurityContext` from the token on each request, with no `HttpSession`.
2. **Scales horizontally**: any instance can verify, so no sticky sessions or shared session store.
3. **No DB call per request**: roles come from the claims, not from `UserDetailsService`.
4. **Same identity across services**: gateway → TokenRelay → downstream services all read the same `sub` and roles.
5. **Login is separated out**: the auth-server issues tokens, and the other services only verify them. Spring Authorization Server + Resource Server is exactly this split.
6. **Built-in support**: one property (`issuer-uri`) is enough. No hand-written JWT parsing filter needed (old tutorials write a custom `OncePerRequestFilter` with jjwt; modern Spring doesn't need it).

---

## 10. Quick self-test

1. Is JWT payload encrypted? → No, Base64URL; signed only.
2. How does gateway get the public key? → `issuer-uri` → discovery → `jwks_uri`, cached, picked by `kid`.
3. User logged out, token still valid 10 min — how to fix? → short TTL, revoke refresh token, `jti` denylist if critical.
4. Why RS256 not HS256? → verifiers can't mint tokens; no secret sharing.
5. Why is CSRF disabled in gateway? → Bearer header, not cookie.

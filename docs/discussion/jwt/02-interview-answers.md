# JWT — What to Say in the Interview

> Short, spoken answers. Full explanation is in [01-deep-dive.md](01-deep-dive.md).
> Pattern: **What → Why → How → Where I used it → Trade-off**

---

## Q1. What is JWT? — 30-second answer

> "JWT is a JSON Web Token. It's a compact, signed token with three parts: **header, payload, and signature**. The payload has claims like user id, roles and expiry. The server signs it, so if anyone changes it, the signature check fails.
> The main benefit is it's **stateless** — any service can verify the token with a public key, without calling a database or session store. One important point: it's only encoded, **not encrypted**, so we never put sensitive data in it."

---

## Q2. Where and why did you use it? — 2-minute answer (your project story)

> "In my microservices project I have a separate **auth-server** built on Spring Authorization Server. It issues JWT access tokens signed with an **RSA private key**, and exposes the public key on a **JWKS endpoint**.
>
> All traffic goes through a **Spring Cloud Gateway**. The gateway is an OAuth2 resource server — I just configured the `issuer-uri`, and Spring downloads the public keys and validates every token locally: signature, expiry and issuer.
>
> I wrote a **custom JWT converter** that maps `scope` to `SCOPE_` authorities and a `roles` claim to `ROLE_` authorities, so `/admin/**` requires `SCOPE_admin` or `ROLE_ADMIN`. Then the gateway uses **TokenRelay** to forward the same token to downstream services, and we store the token's `sub` in an audit table.
>
> **Why JWT:** with many services and multiple instances, sessions would need a shared Redis and a lookup on every request. With JWT, verification is just a CPU signature check, so we scale horizontally with no shared state.
>
> **Why RS256 and not HS256:** with a shared secret, any service that verifies could also create tokens. With RSA only the auth-server has the private key.
>
> **Trade-off:** JWTs can't be easily revoked, so we keep access tokens **short-lived** and use **refresh tokens** that are stored and revocable on the auth-server."

---

## Q3. "Spring Security already handles security. Why do you need JWT? How does it help Spring?"

**30-second answer:**
> "Spring Security and JWT do different jobs. Spring Security is the **framework**: it intercepts every request, authenticates it and applies the access rules. JWT is the **credential**: the proof of identity the request carries. Spring Security always needs some proof. By default that's a server **session** with a JSESSIONID cookie, which is stateful. In microservices that means sticky sessions or a shared Redis.
> With JWT, Spring stays **stateless**: it rebuilds the user from the token on every request, just by checking the signature. So JWT doesn't replace Spring Security. It's what Spring Security *reads*."

**Analogy (if they want it simple):**
> "Spring Security is the guard at the door, and JWT is the ID card. The guard still checks everyone. The difference is whether he keeps a register of who's inside, which is a session, or just checks a tamper-proof ID card, which is JWT."

**2-minute version: how Spring processes it (say the flow):**
> "When a request comes with `Authorization: Bearer <token>`, the Bearer token filter extracts it. The `JwtDecoder` fetches the auth-server's public key from the JWKS endpoint, cached by `kid`, and checks the signature, expiry and issuer. If anything is wrong, it's a **401**. Then a `JwtAuthenticationConverter` turns claims into authorities. In my project I wrote a custom one that maps `scope` to `SCOPE_` and `roles` to `ROLE_`. The result goes into the `SecurityContext`, then the URL rules run, for example `/admin/**` needs `SCOPE_admin`. If that authority is missing, it's a **403**.
> All I configured was `issuer-uri` and `oauth2ResourceServer().jwt()`. Spring did the parsing and verification. I didn't write a custom JWT filter."

**Likely cross-questions:**

| Question | Short answer |
|---|---|
| Can't Spring Security work without JWT? | Yes: with sessions, HTTP Basic or API keys. JWT is just the best fit for stateless microservices. |
| Did you write a custom JWT filter? | No. Spring's OAuth2 Resource Server has it built in. Custom `OncePerRequestFilter` + jjwt is the old way. |
| 401 vs 403? | 401 = token missing or invalid (authentication). 403 = valid token but missing role (authorization). |
| How do you get the user in a controller? | `@AuthenticationPrincipal Jwt jwt` → `jwt.getSubject()`, `jwt.getClaim("roles")`. |
| Does Spring call the auth-server on every request? | No. It fetches the public keys once, caches them, and verifies locally. It refetches only for an unknown `kid`. |
| What do you set to make it stateless? | Servlet: `SessionCreationPolicy.STATELESS`. WebFlux resource server doesn't keep a session for bearer auth. And CSRF is disabled because there are no cookies. |

---

## Follow-up questions (rapid fire)

| Question | Short answer |
|---|---|
| Structure of JWT? | `header.payload.signature`, each Base64URL. Header = alg + kid, payload = claims, signature = sign(header.payload). |
| Is it encrypted? | No — signed (JWS). Anyone can read it. Encryption is JWE, rarely needed. |
| Standard claims? | `iss, sub, aud, exp, nbf, iat, jti`. |
| How does service verify? | Gets public key from JWKS by `kid`, recomputes signature, checks `exp`, `iss`, `aud`. |
| HS256 vs RS256? | HS = one shared secret (verifier can forge). RS = private signs, public verifies — right for microservices. |
| How to logout / revoke? | Short TTL + revoke refresh token. For instant revoke: `jti` denylist in Redis till expiry. |
| Where to store on frontend? | Not localStorage (XSS). Memory or HttpOnly + Secure + SameSite cookie, or BFF keeps tokens server-side. |
| Why CSRF disabled? | Token goes in `Authorization` header; browser doesn't add it automatically, so no CSRF. (If you use cookies, enable CSRF.) |
| Key rotation? | Publish new key in JWKS with a new `kid`, start signing with it, remove old key after old tokens expire. |
| JWT vs OAuth2? | OAuth2 = protocol to get tokens. JWT = token format. OAuth2 tokens may be JWT or opaque. |
| JWT vs session — when session? | Monolith, server-rendered, need instant logout → session is simpler. |
| Access vs refresh token? | Access: JWT, short, sent to APIs. Refresh: long, opaque, only sent to auth server, revocable. |
| Known attacks? | `alg:none`, RS→HS algorithm confusion, stolen token, no expiry. Fix: pin algorithms, short exp, HTTPS, safe storage. |
| Role changed but token says ADMIN? | Token is stale until expiry — that's why access tokens are short. |
| Spring setup in one line? | `spring.security.oauth2.resourceserver.jwt.issuer-uri=...` plus `.oauth2ResourceServer(o -> o.jwt())`. |

---

## Tip: if you get stuck
Go back to the problem: *"Without JWT, every service needs to look up the session. JWT puts the user info in the token and signs it, so any service can trust it without a lookup."* Then walk through your project flow: **auth-server → gateway → TokenRelay → services.**

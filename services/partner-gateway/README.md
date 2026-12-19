# partner-gateway

Edge gateway in front of [partner-api](../partner-api): partners call this (port 8100), it forwards
to partner-api (8110). Spring Cloud Gateway 4.1 on WebFlux.

What it does, what it deliberately leaves to the API, the routes, errors, trust boundary and
measured overhead: **[partner-api/docs/gateway.md](../partner-api/docs/gateway.md)**.

```bash
mvn test                                   # 22 tests: real Netty, real JWT validation, stub backend
AUTH_ISSUER=http://localhost:8095 AUTH_JWKS_URI=http://localhost:8095/oauth2/jwks \
BACKEND_URI=http://localhost:8110 mvn spring-boot:run
```

| Package | Contents |
|---|---|
| `config` | `GatewaySettings` (`partner-gateway.*`), `Routes` |
| `security` | `EdgeSecurityConfig`: JWT checks (signature, issuer, audience, expiry), 401/503 problems |
| `filter` | `RequestIdFilter`, `ForwardedHeadersSanitizer`, `AccessLog`, `BodySizeLimit`, `EdgeRateLimits` (+ `TokenBuckets`) |
| `error` | `EdgeError` (codes), `Problems` (problem+json writer), `EdgeErrorHandler` (502/503/504/404/500) |

Ops port 8101 (not for partners): `/actuator/health`, `/actuator/prometheus`, `/actuator/gateway/routes`.

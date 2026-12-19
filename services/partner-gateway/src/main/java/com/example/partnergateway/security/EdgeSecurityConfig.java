package com.example.partnergateway.security;

import com.example.partnergateway.config.GatewaySettings;
import com.example.partnergateway.error.EdgeError;
import com.example.partnergateway.error.Problems;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.ServerAuthenticationEntryPoint;
import org.springframework.security.web.server.savedrequest.NoOpServerRequestCache;
import org.springframework.security.web.server.context.NoOpServerSecurityContextRepository;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.reactive.CorsConfigurationSource;
import org.springframework.web.cors.reactive.UrlBasedCorsConfigurationSource;

import java.time.Duration;
import java.util.List;

/**
 * Edge authentication: checks a bearer token's signature (JWKS), issuer, audience and expiry
 * before anything reaches partner-api. Scopes and data ownership are <b>not</b> checked here:
 * they belong to the API that knows its operations, and partner-api checks the token again in
 * full (zero trust: the backend never relies on "the gateway already checked").
 * <p>
 * What it buys: invalid or expired tokens and anonymous calls cost the backend nothing, and
 * the partner identity is known at the edge (per-partner flood protection, logs, metrics).
 * <p>
 * Only {@code /v1/**} and {@code /v2/**} need a token (their roots and the published OpenAPI
 * documents are public). Every other path is let through to routing, where it has no route and
 * gets 404: an anonymous probe of {@code /internal} or {@code /actuator} learns nothing.
 */
@Configuration
@EnableWebFluxSecurity
public class EdgeSecurityConfig {

    @Bean
    SecurityWebFilterChain edge(ServerHttpSecurity http, ReactiveJwtDecoder decoder, Problems problems,
                                GatewaySettings settings) {
        ServerAuthenticationEntryPoint entryPoint = (exchange, ex) -> {
            EdgeError error = classify(exchange.getRequest().getHeaders().getFirst(HttpHeaders.AUTHORIZATION), ex);
            exchange.getResponse().getHeaders().set(HttpHeaders.WWW_AUTHENTICATE, error == EdgeError.INVALID_TOKEN
                    ? "Bearer error=\"invalid_token\"" : "Bearer");
            return problems.write(exchange, error, detail(error, ex), error == EdgeError.AUTHENTICATION_UNAVAILABLE ? Duration.ofSeconds(5) : null);
        };
        return http
                .csrf(ServerHttpSecurity.CsrfSpec::disable)               // no cookies, no browser sessions
                .cors(c -> c.configurationSource(cors(settings)))         // preflights answered before auth
                .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
                .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
                .logout(ServerHttpSecurity.LogoutSpec::disable)
                .requestCache(c -> c.requestCache(NoOpServerRequestCache.getInstance()))
                .securityContextRepository(NoOpServerSecurityContextRepository.getInstance())   // stateless
                .authorizeExchange(a -> a
                        .pathMatchers(HttpMethod.GET, "/v1", "/v2", "/v3/api-docs/public-v1", "/v3/api-docs/public-v2").permitAll()
                        .pathMatchers("/v1/**", "/v2/**").authenticated()
                        .anyExchange().permitAll())                      // no route → 404 from routing
                .oauth2ResourceServer(o -> o
                        .jwt(j -> j.jwtDecoder(decoder))
                        .authenticationEntryPoint(entryPoint))
                .exceptionHandling(e -> e.authenticationEntryPoint(entryPoint))
                .build();
    }

    /**
     * CORS for the developer portal's console, on the partner API paths only. Exact origins from
     * configuration; no credentials (the token travels in {@code Authorization}, never a cookie, so
     * a page from another origin can't ride on a partner's session). The response headers
     * partners need are exposed, or browser code can't read them.
     */
    static CorsConfigurationSource cors(GatewaySettings settings) {
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        if (settings.corsOrigins().isEmpty()) {
            return source;                                                // no CORS at all
        }
        CorsConfiguration c = new CorsConfiguration();
        c.setAllowedOrigins(settings.corsOrigins());
        c.setAllowedMethods(List.of("GET", "HEAD", "POST", "PUT", "PATCH", "DELETE"));
        c.setAllowedHeaders(List.of(HttpHeaders.AUTHORIZATION, HttpHeaders.CONTENT_TYPE, HttpHeaders.ACCEPT,
                HttpHeaders.IF_MATCH, HttpHeaders.IF_NONE_MATCH, "Idempotency-Key", "X-Request-Id"));
        c.setExposedHeaders(List.of(HttpHeaders.ETAG, HttpHeaders.LOCATION, HttpHeaders.RETRY_AFTER, HttpHeaders.LINK,
                "X-Request-Id", "RateLimit-Policy", "RateLimit",
                "Deprecation", "Sunset", "Idempotent-Replayed", HttpHeaders.WWW_AUTHENTICATE));
        c.setAllowCredentials(false);
        c.setMaxAge(Duration.ofHours(1));
        source.registerCorsConfiguration("/v1/**", c);
        source.registerCorsConfiguration("/v2/**", c);
        source.registerCorsConfiguration("/v1", c);
        source.registerCorsConfiguration("/v2", c);
        return source;
    }

    /**
     * Decoder with the same rules as partner-api's coarse checks: RS256 signature from the JWKS,
     * issuer, audience, and expiry with a small clock skew.
     */
    @Bean
    ReactiveJwtDecoder jwtDecoder(GatewaySettings settings) {
        GatewaySettings.Security s = settings.security();
        NimbusReactiveJwtDecoder decoder = NimbusReactiveJwtDecoder.withJwkSetUri(s.jwkSetUri()).build();
        OAuth2TokenValidator<Jwt> audience = jwt -> jwt.getAudience() != null && jwt.getAudience().contains(s.audience())
                ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "The token is not meant for this API", null));
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(List.of(
                new JwtTimestampValidator(s.clockSkew()), new JwtIssuerValidator(s.issuer()), audience)));
        // A failure to fetch the keys arrives as a plain IllegalStateException; as a JwtException,
        // Spring Security reports it as AuthenticationServiceException (→ 503 SEC-503-001: fail
        // closed, "retry later") instead of an unexplained connection error.
        return token -> decoder.decode(token).onErrorMap(e -> !(e instanceof JwtException),
                e -> new JwtException("Unable to verify tokens: signing keys unavailable", e));
    }

    static EdgeError classify(String authorization, AuthenticationException ex) {
        if (ex instanceof AuthenticationServiceException) {
            return EdgeError.AUTHENTICATION_UNAVAILABLE;                  // JWKS unreachable: fail closed
        }
        if (authorization == null || authorization.isBlank()) {
            return EdgeError.AUTHENTICATION_REQUIRED;
        }
        return EdgeError.INVALID_TOKEN;
    }

    static String detail(EdgeError error, AuthenticationException ex) {
        return switch (error) {
            case AUTHENTICATION_REQUIRED -> "This endpoint needs a bearer token (OAuth2 client credentials)";
            case AUTHENTICATION_UNAVAILABLE -> "Tokens can't be verified right now; retry shortly";
            default -> ex instanceof InvalidBearerTokenException ? publicReason(ex.getMessage()) : "The bearer token is not valid";
        };
    }

    /** Spring's messages are fine to show (expired, wrong issuer/audience) but never include the token itself. */
    private static String publicReason(String message) {
        if (message == null) {
            return "The bearer token is not valid";
        }
        // Matched on Spring's validator messages ("Jwt expired at ...", "The iss claim is not valid");
        // a loose match on "iss" also hit "Missing dot delimiter" in a malformed token.
        String m = message.toLowerCase();
        if (m.contains("jwt expired")) return "The token has expired";
        if (m.contains("the iss claim")) return "The token was issued by an unknown issuer";
        if (m.contains("not meant for this api")) return "The token is not meant for this API (audience)";
        return "The bearer token is not valid";
    }
}

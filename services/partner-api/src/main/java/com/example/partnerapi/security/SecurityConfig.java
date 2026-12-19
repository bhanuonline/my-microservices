package com.example.partnerapi.security;

import com.example.partnerapi.config.PartnerApiProperties;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.ObjectPostProcessor;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import com.example.partnerapi.error.ProblemDetails;
import com.example.partnerapi.ratelimit.RateLimitFilter;
import com.example.partnerapi.ratelimit.RateLimiter;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;

import java.time.Duration;
import java.util.List;

/**
 * Security for the Partner API: <b>three ordered filter chains</b>, each with its own
 * authentication mechanism and failure responses.
 *
 * <pre>
 *  order │ paths                         │ authentication          │ authorization
 *  ──────┼───────────────────────────────┼─────────────────────────┼──────────────────────────────
 *    1   │ /internal/**, /actuator/prom… │ HTTP Basic (operators)  │ roles OPS / OPS_ADMIN; METRICS
 *    2   │ /v1/**                        │ OAuth2 Bearer JWT       │ scopes + partner ownership
 *    3   │ everything else               │ none                    │ allow-list (docs, health), deny rest
 * </pre>
 *
 * <p>Common to all chains:
 * <ul>
 *   <li><b>Stateless</b>: no HTTP session, no {@code JSESSIONID}; every request authenticates.</li>
 *   <li><b>CSRF off</b>: CSRF exploits ambient browser credentials (cookies). These clients send
 *       explicit {@code Authorization} headers, so there is nothing to forge.</li>
 *   <li><b>No form login, no redirects</b>: failures are 401/403 problem+json, never a login page.</li>
 *   <li><b>Security headers</b>: {@code X-Content-Type-Options}, {@code X-Frame-Options: DENY},
 *       HSTS (on HTTPS), {@code Referrer-Policy: no-referrer}, {@code Cache-Control: no-store}
 *       unless a handler sets its own; API chains add {@code Content-Security-Policy} and
 *       {@code Cross-Origin-Resource-Policy}.</li>
 *   <li><b>Deny by default</b>: an endpoint added without an explicit rule is unreachable; the
 *       {@code SecuredEndpointsTest} also fails the build for any {@code /v1} handler without
 *       {@code @PreAuthorize}.</li>
 * </ul>
 *
 * <p>Fine-grained checks live on controller methods ({@code @PreAuthorize}, enabled by
 * {@link EnableMethodSecurity}) so the required scope sits next to the code it protects and is
 * picked up for the OpenAPI document.
 */
@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    /**
     * Chain 1: operator endpoints, HTTP Basic.
     *
     * <p>Basic is acceptable here because the endpoints are internal, called by a handful of
     * operators/tools over TLS, and the passwords are BCrypt-hashed. It is <i>not</i> offered on
     * {@code /v1/**}: partner systems must use short-lived OAuth2 tokens instead of long-lived
     * passwords that would travel on every call.
     */
    @Bean
    @Order(1)
    SecurityFilterChain internalChain(HttpSecurity http, ProblemSecurityHandlers handlers,
                                      UserDetailsService operators, PasswordEncoder passwordEncoder) throws Exception {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(passwordEncoder);
        provider.setUserDetailsService(operators);
        return apiHeaders(common(http))
                .securityMatcher("/internal/**", "/actuator/prometheus")
                .authenticationManager(new ProviderManager(provider))
                .authorizeHttpRequests(auth -> auth
                        // Scraped by Prometheus with its own account: metrics reveal partner names
                        // and traffic, so they are never public, and operators don't need this role.
                        .requestMatchers("/actuator/prometheus").hasRole("METRICS")
                        .anyRequest().hasRole("OPS"))
                .httpBasic(basic -> basic
                        .realmName(ProblemSecurityHandlers.BASIC_REALM)
                        .authenticationEntryPoint(handlers.basicEntryPoint()))
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(handlers.basicEntryPoint())
                        .accessDeniedHandler(handlers.basicAccessDenied()))
                .build();
    }

    /**
     * Chain 2: the public partner API, OAuth2 resource server with JWT bearer tokens.
     *
     * <p>Scopes are enforced <b>twice</b>, on purpose:
     * <ol>
     *   <li><b>Here, per URL and method</b>, before Spring MVC runs. {@code @PreAuthorize} alone
     *       is evaluated only after the request body has been deserialised and validated, so a
     *       caller without {@code products.write} would get a 422 listing our validation rules
     *       instead of a 403. Checking in the filter means unauthorised callers learn nothing.</li>
     *   <li><b>{@code @PreAuthorize} on each handler</b>: defence in depth if a URL rule is
     *       mistyped, plus the single source the OpenAPI document reads required scopes from.</li>
     * </ol>
     * {@code GET /v1} (the discovery document) is public; any other {@code /v1} path needs at
     * least a valid token (unknown paths then 404).
     */
    @Bean
    @Order(2)
    SecurityFilterChain partnerApiChain(HttpSecurity http, ProblemSecurityHandlers handlers,
                                        JwtDecoder jwtDecoder, RateLimiter rateLimiter,
                                        ProblemDetails problems) throws Exception {
        return apiHeaders(common(http))
                // After authentication (keyed on the verified partner), before authorization.
                .addFilterAfter(new RateLimitFilter(rateLimiter, problems), BearerTokenAuthenticationFilter.class)
                // Every major version shares this chain: same tokens, scopes and rate limits.
                .securityMatcher("/v1", "/v1/**", "/v2", "/v2/**")
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.GET, "/v1", "/v2").permitAll()
                        .requestMatchers(HttpMethod.GET, "/v1/products", "/v1/products/**", "/v2/products", "/v2/products/**")
                            .hasAuthority("SCOPE_" + Scopes.PRODUCTS_READ)
                        .requestMatchers(HttpMethod.HEAD, "/v1/products", "/v1/products/**", "/v2/products", "/v2/products/**")
                            .hasAuthority("SCOPE_" + Scopes.PRODUCTS_READ)
                        .requestMatchers("/v1/products", "/v1/products/**", "/v2/products", "/v2/products/**")
                            .hasAuthority("SCOPE_" + Scopes.PRODUCTS_WRITE)
                        // Generating a report reads data, so one scope covers all report methods.
                        .requestMatchers("/v1/reports", "/v1/reports/**")
                            .hasAuthority("SCOPE_" + Scopes.REPORTS_READ)
                        .requestMatchers("/v1/webhooks", "/v1/webhooks/**")
                            .hasAuthority("SCOPE_" + Scopes.WEBHOOKS_MANAGE)
                        .requestMatchers(HttpMethod.GET, "/v1/orders", "/v1/orders/**")
                            .hasAuthority("SCOPE_" + Scopes.ORDERS_READ)
                        .requestMatchers(HttpMethod.HEAD, "/v1/orders", "/v1/orders/**")
                            .hasAuthority("SCOPE_" + Scopes.ORDERS_READ)
                        .requestMatchers("/v1/orders", "/v1/orders/**")
                            .hasAuthority("SCOPE_" + Scopes.ORDERS_WRITE)
                        .anyRequest().authenticated())
                .oauth2ResourceServer(rs -> rs
                        .jwt(jwt -> jwt.decoder(jwtDecoder).jwtAuthenticationConverter(jwtAuthenticationConverter()))
                        .authenticationEntryPoint(handlers.bearerEntryPoint())
                        .accessDeniedHandler(handlers.bearerAccessDenied())
                        // No DSL hook for the bearer filter's failure handler in Security 6.2.
                        .withObjectPostProcessor(new ObjectPostProcessor<BearerTokenAuthenticationFilter>() {
                            @Override
                            public <O extends BearerTokenAuthenticationFilter> O postProcess(O filter) {
                                filter.setAuthenticationFailureHandler(handlers.bearerFailureHandler());
                                return filter;
                            }
                        }))
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(handlers.bearerEntryPoint())
                        .accessDeniedHandler(handlers.bearerAccessDenied()))
                .build();
    }

    /**
     * Chain 3: everything else. Only documentation and health probes are reachable; any other
     * path is refused, so nothing is exposed by accident (e.g. a new actuator endpoint).
     */
    @Bean
    @Order(3)
    SecurityFilterChain fallbackChain(HttpSecurity http, ProblemSecurityHandlers handlers) throws Exception {
        return common(http)
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/actuator/health", "/actuator/health/**", "/actuator/info").permitAll()
                        .requestMatchers("/v3/api-docs", "/v3/api-docs/**", "/swagger-ui.html", "/swagger-ui/**").permitAll()
                        .requestMatchers("/error").permitAll()
                        .anyRequest().denyAll())
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(handlers.notFoundEntryPoint())
                        .accessDeniedHandler(handlers.notFoundAccessDenied()))
                .build();
    }

    /**
     * Extra headers for the JSON API chains (not the Swagger UI chain, which needs scripts).
     * An API response is never meant to be rendered: {@code default-src 'none'} turns any
     * reflected content into inert text if a browser ever does render it.
     */
    private static HttpSecurity apiHeaders(HttpSecurity http) throws Exception {
        return http.headers(h -> h
                .contentSecurityPolicy(c -> c.policyDirectives("default-src 'none'; frame-ancestors 'none'"))
                .crossOriginResourcePolicy(c -> c.policy(
                        org.springframework.security.web.header.writers.CrossOriginResourcePolicyHeaderWriter
                                .CrossOriginResourcePolicy.SAME_ORIGIN)));
    }

    /** Settings shared by every chain. */
    private static HttpSecurity common(HttpSecurity http) throws Exception {
        return http
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .anonymous(a -> a.authorities("ROLE_ANONYMOUS"))
                .headers(h -> h
                        .contentTypeOptions(c -> { })
                        .frameOptions(f -> f.deny())
                        .referrerPolicy(r -> r.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.NO_REFERRER))
                        .httpStrictTransportSecurity(hsts -> hsts.includeSubDomains(true).maxAgeInSeconds(31_536_000)));
    }

    /**
     * Verifies token signatures with the auth-server's published keys, then runs
     * {@link PartnerJwtValidators}.
     *
     * <p>Uses the JWK Set URI directly (not issuer discovery) so the service starts even when the
     * auth-server is down; keys are fetched on the first request and cached. Only RS256 is
     * accepted, which rules out {@code alg=none} and HMAC key-confusion attacks. The key fetch has
     * tight timeouts so a slow auth-server cannot tie up request threads.
     *
     * @param properties JWT settings
     * @param restBuilder Boot's RestTemplate builder
     * @return the decoder
     */
    @Bean
    JwtDecoder jwtDecoder(PartnerApiProperties properties, RestTemplateBuilder restBuilder) {
        PartnerApiProperties.Jwt jwt = properties.security().jwt();
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(jwt.jwkSetUri())
                .jwsAlgorithm(SignatureAlgorithm.RS256)
                .restOperations(restBuilder
                        .setConnectTimeout(Duration.ofSeconds(2))
                        .setReadTimeout(Duration.ofSeconds(3))
                        .build())
                .build();
        decoder.setJwtValidator(PartnerJwtValidators.create(jwt));
        return decoder;
    }

    /**
     * Maps the {@code scope} claim to {@code SCOPE_*} authorities and uses {@code client_id} as
     * the principal name, so logs and audit entries name the partner, not an opaque subject.
     *
     * @return the converter
     */
    static JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtGrantedAuthoritiesConverter scopes = new JwtGrantedAuthoritiesConverter();   // "scope" → SCOPE_x
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(scopes);
        converter.setPrincipalClaimName(PartnerJwtValidators.CLIENT_ID_CLAIM);
        return converter;
    }

    /**
     * Operator accounts for HTTP Basic, from configuration. Passwords stay hashed end to end.
     *
     * @param properties configured users
     * @return the user store
     */
    @Bean
    UserDetailsService operators(PartnerApiProperties properties) {
        List<UserDetails> users = properties.security().basicUsers().stream()
                .map(u -> User.withUsername(u.username())
                        .password(u.password())
                        .roles(u.roles().toArray(String[]::new))
                        .build())
                .toList();
        return new InMemoryUserDetailsManager(users);
    }

    /** @return delegating encoder understanding {@code {bcrypt}}, {@code {argon2}} ... prefixes */
    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    /** @return registers {@link CurrentPartnerArgumentResolver} with Spring MVC */
    @Bean
    WebMvcConfigurer currentPartnerResolver() {
        return new WebMvcConfigurer() {
            @Override
            public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
                resolvers.add(new CurrentPartnerArgumentResolver());
            }
        };
    }
}

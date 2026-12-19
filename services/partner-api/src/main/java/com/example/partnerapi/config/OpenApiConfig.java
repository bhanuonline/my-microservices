package com.example.partnerapi.config;

import com.example.partnerapi.api.dto.ApiProblem;
import com.example.partnerapi.security.CurrentPartner;
import com.example.partnerapi.security.PublicEndpoint;
import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.headers.Header;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import io.swagger.v3.oas.models.security.OAuthFlow;
import io.swagger.v3.oas.models.security.OAuthFlows;
import io.swagger.v3.oas.models.security.Scopes;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springdoc.core.customizers.OperationCustomizer;
import org.springdoc.core.models.GroupedOpenApi;
import org.springdoc.core.utils.SpringDocUtils;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.method.HandlerMethod;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * OpenAPI 3 documents, rendered by Swagger UI at {@code /swagger-ui.html}:
 * <ul>
 *   <li>{@code public-v1} at {@code /v3/api-docs/public-v1}: the partner contract;</li>
 *   <li>{@code public-v2} at {@code /v3/api-docs/public-v2}: v2 (products);</li>
 *   <li>{@code internal} at {@code /v3/api-docs/internal}: operator endpoints.</li>
 * </ul>
 *
 * <p>What this adds on top of springdoc's annotation scanning:
 * <ul>
 *   <li>API-level info: description, contact, license, conventions, authentication guide.</li>
 *   <li><b>Security schemes</b>: {@code oauth2} (client credentials, with every scope listed),
 *       {@code bearerAuth} (paste a token you obtained yourself) and {@code basicAuth}.</li>
 *   <li>An {@link OperationCustomizer} that <b>reads {@code @PreAuthorize}</b> on each handler
 *       and documents the required scope or role, adds 401/403 responses, and clears security
 *       for {@link PublicEndpoint}s. The docs therefore cannot drift from the code that
 *       enforces access.</li>
 *   <li>Reusable {@code components.responses} using the {@code Problem} schema, plus the
 *       400/406/500 responses every operation can return.</li>
 * </ul>
 */
@Configuration
public class OpenApiConfig {

    private static final String PROBLEM_JSON = "application/problem+json";
    private static final String PROBLEM_REF = "#/components/schemas/Problem";
    private static final Pattern SCOPE = Pattern.compile("SCOPE_([a-z]+\\.[a-z]+)");
    private static final Pattern ROLE = Pattern.compile("hasRole\\('([A-Z_]+)'\\)");

    static {
        // The partner id is injected from the token; it is not a client-supplied parameter.
        SpringDocUtils.getConfig().addAnnotationsToIgnore(CurrentPartner.class);
    }

    /**
     * @param properties supplies the token URL for the OAuth2 scheme
     * @return base document shared by all groups
     */
    @Bean
    public OpenAPI partnerOpenApi(PartnerApiProperties properties) {
        Components components = new Components();
        problemResponses().forEach(components::addResponses);
        components.addHeaders("ETag", new Header()
                .description("Strong entity tag of the returned representation. Send it back in If-Match / If-None-Match.")
                .schema(new StringSchema().example("\"3\"")));
        components.addHeaders("X-Request-Id", new Header()
                .description("Correlation id of this request; equals `traceId` in error bodies. Send your own to correlate.")
                .schema(new StringSchema().example("6c4f8c7e-2b1a-4e4b-9f53-9a1f0d1b2c3d")));

        components.addSecuritySchemes("oauth2", new SecurityScheme()
                .type(SecurityScheme.Type.OAUTH2)
                .description("OAuth2 client credentials. Your client must be registered for the partner-api audience.")
                .flows(new OAuthFlows().clientCredentials(new OAuthFlow()
                        .tokenUrl(properties.security().jwt().tokenUrl())
                        .scopes(new Scopes()
                                .addString(com.example.partnerapi.security.Scopes.PRODUCTS_READ, "Read your products")
                                .addString(com.example.partnerapi.security.Scopes.PRODUCTS_WRITE, "Create, update and delete your products")
                                .addString(com.example.partnerapi.security.Scopes.ORDERS_READ, "Read your orders")
                                .addString(com.example.partnerapi.security.Scopes.ORDERS_WRITE, "Place orders and change their state")
                                .addString(com.example.partnerapi.security.Scopes.REPORTS_READ, "Generate and download order reports")
                                .addString(com.example.partnerapi.security.Scopes.WEBHOOKS_MANAGE, "Manage webhook subscriptions and read deliveries")))));
        components.addSecuritySchemes("bearerAuth", new SecurityScheme()
                .type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")
                .description("Paste an access token obtained from the token endpoint."));
        components.addSecuritySchemes("basicAuth", new SecurityScheme()
                .type(SecurityScheme.Type.HTTP).scheme("basic")
                .description("Operator accounts, /internal/** only."));

        return new OpenAPI()
                .info(new Info()
                        .title("Partner API")
                        .version("v1")
                        .description("""
                                Public REST API for partner systems.

                                ## Authentication
                                OAuth2 **client credentials**. Request a token from the auth server, then send it on every call:
                                ```
                                curl -u <client_id>:<secret> -d grant_type=client_credentials \\
                                     -d scope="products.read products.write" <token-url>
                                Authorization: Bearer <access_token>
                                ```
                                Tokens are short-lived (5 min): cache one and request a new one when it expires or on a 401.
                                Each operation lists the **scope** it needs; a missing scope gives 403 `SEC-403-001`.
                                You only ever see and modify **your own** data. Other partners' resources return 404.

                                ## Conventions
                                * JSON, `camelCase` members, `null` members omitted.
                                * Timestamps are ISO-8601 UTC (`2026-12-16T10:15:30Z`).
                                * Money is `{"amount": "10.50", "currency": "INR"}` with `amount` as a **string**.
                                * Collections are wrapped: `{ "data": [], "page": {}, "links": {} }`.
                                * Unknown request members are **rejected** (400 `GEN-400-002`).

                                ## Concurrency
                                Every resource has an `ETag`. `PUT`, `PATCH` and `DELETE` **require** `If-Match`
                                (428 if missing, 412 if stale).

                                ## Errors
                                All errors are [RFC 9457](https://www.rfc-editor.org/rfc/rfc9457) `application/problem+json`
                                with a stable `errorCode`. Branch on `errorCode`, never on `detail` text.

                                ## Versions
                                **v2** (`/v2`, document `public-v2`) replaces the products endpoints. v1 products are
                                deprecated and retired on 2027-06-30; every other v1 resource is current.
                                Deprecated operations send `Deprecation`, `Sunset` and `Link` headers.
                                """)
                        .contact(new Contact().name("Partner Integration Team").email("api-support@example.com"))
                        .license(new License().name("Proprietary – partner use only")))
                .components(components);
    }

    /** @return the public, versioned partner API group */
    @Bean
    public GroupedOpenApi publicV1Api() {
        return GroupedOpenApi.builder()
                .group("public-v1")
                .displayName("Partner API v1")
                .pathsToMatch("/v1", "/v1/**")
                .addOperationCustomizer(securityFromPreAuthorize())
                .addOpenApiCustomizer(standardResponses())
                .addOpenApiCustomizer(webhookPayloadSchemas())
                .build();
    }

    /**
     * v2: its own document (and its own approved contract and SDK). Only products changed, so
     * that's all it contains; the description says where everything else lives.
     *
     * @return the v2 group
     */
    @Bean
    public GroupedOpenApi publicV2Api() {
        return GroupedOpenApi.builder()
                .group("public-v2")
                .displayName("Partner API v2")
                .pathsToMatch("/v2", "/v2/**")
                .addOperationCustomizer(securityFromPreAuthorize())
                .addOpenApiCustomizer(standardResponses())
                .addOpenApiCustomizer(api -> api.setInfo(new Info()
                        .title("Partner API")
                        .version("v2")
                        .description(V2_DESCRIPTION)
                        .contact(api.getInfo().getContact())
                        .license(api.getInfo().getLicense())))
                .build();
    }

    private static final String V2_DESCRIPTION = """
            Partner API **v2**. It contains the resources with breaking changes; everything else is unchanged \
            and stays at **v1** (orders, reports, webhooks, imports). Authentication, scopes, rate limits, \
            errors and ETags are identical in both versions.

            ## What changed from v1 (products)
            | | v1 | v2 |
            |---|---|---|
            | Money | `{"amount":"12.50","currency":"INR"}` | `{"amountMinor":1250,"currency":"INR"}` (integer minor units) |
            | Listing | `page`, `size`, `sort`, totals | `limit` + opaque `cursor`, newest first, no totals |
            | Update | `PUT` (full replace) or `PATCH` | `PATCH` (merge patch) only |

            The **same products** are visible in both versions, with the same ids and ETags. You can migrate one call at a \
            time. v1 products are deprecated and stop working on **2027-06-30**: see the migration guide.

            ## Conventions
            * JSON, `camelCase` members, `null` members omitted. Timestamps ISO-8601 UTC.
            * Unknown request members are **rejected** (400 `GEN-400-002`).
            * `PATCH` and `DELETE` **require** `If-Match` (428 if missing, 412 if stale).
            * Errors are RFC 9457 `application/problem+json` with a stable `errorCode`.
            """;

    /**
     * Drops numeric bounds from string schemas. Bean Validation's {@code @DecimalMin} on a
     * decimal carried as a string ({@code Money.amount}) makes springdoc emit
     * {@code minimum} on a {@code type: string}, which JSON Schema ignores and code generators
     * warn about. The bound stays enforced by the server and documented in {@code pattern}.
     *
     * @return the customizer
     */
    @Bean
    public org.springdoc.core.customizers.PropertyCustomizer noNumericBoundsOnStrings() {
        return (property, type) -> stripNumericBounds(property);
    }

    /**
     * Same as {@link #noNumericBoundsOnStrings()} for parameters ({@code minPrice}, {@code maxPrice}).
     *
     * @return the customizer
     */
    @Bean
    public org.springdoc.core.customizers.ParameterCustomizer noNumericBoundsOnStringParameters() {
        return (parameter, methodParameter) -> {
            if (parameter != null && parameter.getSchema() != null) {
                stripNumericBounds(parameter.getSchema());
            }
            return parameter;
        };
    }

    @SuppressWarnings("rawtypes")
    private static Schema stripNumericBounds(Schema schema) {
        if ("string".equals(schema.getType())) {
            schema.setMinimum(null);
            schema.setMaximum(null);
            schema.setExclusiveMinimum(null);
            schema.setExclusiveMaximum(null);
        }
        return schema;
    }

    /** @return operator endpoints, documented separately from the partner contract */
    @Bean
    public GroupedOpenApi internalApi() {
        return GroupedOpenApi.builder()
                .group("internal")
                .displayName("Internal operations")
                .pathsToMatch("/internal/**")
                .addOperationCustomizer(securityFromPreAuthorize())
                .addOpenApiCustomizer(standardResponses())
                .build();
    }

    /**
     * Derives each operation's security documentation from its {@code @PreAuthorize} expression.
     *
     * @return the customizer
     */
    OperationCustomizer securityFromPreAuthorize() {
        return (Operation op, HandlerMethod handler) -> {
            if (handler.hasMethodAnnotation(PublicEndpoint.class)) {
                op.setSecurity(List.of());           // explicitly no authentication
                return op;
            }
            PreAuthorize pre = handler.getMethodAnnotation(PreAuthorize.class);
            if (pre == null) {
                return op;
            }
            List<String> scopes = matches(SCOPE, pre.value());
            List<String> roles = matches(ROLE, pre.value());
            StringBuilder note = new StringBuilder();
            if (!scopes.isEmpty()) {
                op.setSecurity(List.of(
                        new SecurityRequirement().addList("oauth2", scopes),
                        new SecurityRequirement().addList("bearerAuth")));
                note.append("**Required scope:** `").append(String.join("`, `", scopes)).append('`');
            }
            if (!roles.isEmpty()) {
                op.setSecurity(List.of(new SecurityRequirement().addList("basicAuth")));
                note.append("**Required role:** `").append(String.join("`, `", roles)).append('`');
            }
            op.setDescription((op.getDescription() == null ? "" : op.getDescription() + "\n\n") + note);
            ApiResponses responses = op.getResponses();
            responses.putIfAbsent("401", ref("Unauthorized"));
            responses.putIfAbsent("403", ref("Forbidden"));
            return op;
        };
    }

    private static List<String> matches(Pattern pattern, String expression) {
        List<String> out = new ArrayList<>();
        Matcher m = pattern.matcher(expression);
        while (m.find()) {
            out.add(m.group(1));
        }
        return out;
    }

    /**
     * Adds what every operation may return so individual controllers don't need to repeat it.
     *
     * @return customizer applied to every group
     */
    OpenApiCustomizer standardResponses() {
        return openApi -> {
            // Problem + FieldViolation schemas, referenced by every error response. Added here
            // (not on the base bean) because group documents rebuild their schema map.
            ModelConverters.getInstance().readAll(ApiProblem.class)
                    .forEach(openApi.getComponents()::addSchemas);
            openApi.getPaths().forEach((url, path) -> path.readOperations().forEach(op -> {
                addStandardResponses(op);
                if (url.matches("/v[0-9]+/.*") && op.getSecurity() != null && !op.getSecurity().isEmpty()) {
                    op.getResponses().putIfAbsent("429", ref("TooManyRequests"));   // rate-limited
                }
            }));
        };
    }

    /**
     * The outbound webhook payload is not a response of any operation; publish its schema anyway
     * so partners can generate receiver models. Only in v1: webhooks are a v1 resource and their
     * payloads use v1 representations.
     *
     * @return customizer for the v1 group
     */
    OpenApiCustomizer webhookPayloadSchemas() {
        return openApi -> ModelConverters.getInstance().readAll(com.example.partnerapi.api.dto.webhook.WebhookEvent.class)
                .forEach(openApi.getComponents()::addSchemas);
    }

    private static void addStandardResponses(Operation op) {
        ApiResponses responses = op.getResponses();
        responses.putIfAbsent("400", ref("BadRequest"));
        responses.putIfAbsent("406", ref("NotAcceptable"));
        responses.putIfAbsent("500", ref("InternalError"));
        // Document X-Request-Id on every success response that has no ref.
        responses.forEach((code, r) -> {
            if (r.get$ref() == null && code.startsWith("2")) {
                r.addHeaderObject("X-Request-Id", new Header().$ref("#/components/headers/X-Request-Id"));
            }
        });
    }

    private static ApiResponse ref(String name) {
        return new ApiResponse().$ref("#/components/responses/" + name);
    }

    private static Map<String, ApiResponse> problemResponses() {
        Map<String, ApiResponse> r = new LinkedHashMap<>();
        r.put("BadRequest", problem("Malformed request, unknown/read-only field or invalid parameter (GEN-400-*)"));
        r.put("Unauthorized", problem("Missing, invalid or expired credentials (SEC-401-*). See WWW-Authenticate."));
        r.put("Forbidden", problem("Authenticated, but the token lacks the scope (SEC-403-001) or the account lacks the role (SEC-403-002)"));
        r.put("NotFound", problem("The resource does not exist, was deleted, or belongs to another partner (e.g. PRD-404-001)"));
        r.put("NotAcceptable", problem("The Accept header excludes application/json (GEN-406-001)"));
        r.put("Conflict", problem("Duplicate (PRD-409-001) or concurrent modification (GEN-409-001)"));
        r.put("PreconditionFailed", problem("If-Match does not match the current ETag; re-fetch and retry (GEN-412-001)"));
        r.put("UnsupportedMediaType", problem("Wrong Content-Type (GEN-415-001)"));
        r.put("UnprocessableEntity", problem("Field validation (GEN-422-001) or business rule (PRD-422-*) failed"));
        r.put("PreconditionRequired", problem("If-Match header is required for this operation (GEN-428-001)"));
        r.put("TooManyRequests", problem("Rate limit exceeded (GEN-429-001) or too many active jobs (JOB-429-001). "
                + "Wait Retry-After seconds. Every response carries RateLimit-Policy and RateLimit headers."));
        r.put("InternalError", problem("Unexpected error; quote traceId to support (GEN-500-001)"));
        return r;
    }

    private static ApiResponse problem(String description) {
        return new ApiResponse()
                .description(description)
                .content(new Content().addMediaType(PROBLEM_JSON,
                        new MediaType().schema(new Schema<>().$ref(PROBLEM_REF))));
    }
}

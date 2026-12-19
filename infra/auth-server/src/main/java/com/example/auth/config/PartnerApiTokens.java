package com.example.auth.config;

import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.token.JwtEncodingContext;

import java.util.List;
import java.util.Set;

/**
 * Shapes access tokens for {@code services/partner-api}.
 *
 * <p>When a client is granted any partner-api scope, its access token gets:
 * <ul>
 *   <li>{@code aud = ["partner-api"]}. The partner API rejects tokens without this audience,
 *       so a token minted for another resource (e.g. the admin API) cannot be replayed there.</li>
 *   <li>{@code client_id}: the partner identity the API scopes all data by. It must equal
 *       {@code sub}, which holds only for client_credentials tokens.</li>
 * </ul>
 * Tokens for other clients are untouched.
 */
public final class PartnerApiTokens {

    /** Audience value the partner API requires. */
    public static final String AUDIENCE = "partner-api";

    private static final Set<String> SCOPE_PREFIXES = Set.of("products.", "orders.", "webhooks.", "reports.");

    private PartnerApiTokens() {
    }

    /** @param context token being encoded; access tokens with partner-api scopes are customised */
    static void customize(JwtEncodingContext context) {
        if (!OAuth2TokenType.ACCESS_TOKEN.equals(context.getTokenType())) {
            return;
        }
        boolean forPartnerApi = context.getAuthorizedScopes().stream()
                .anyMatch(scope -> SCOPE_PREFIXES.stream().anyMatch(scope::startsWith));
        if (forPartnerApi) {
            context.getClaims().audience(List.of(AUDIENCE));
            context.getClaims().claim("client_id", context.getRegisteredClient().getClientId());
        }
    }
}

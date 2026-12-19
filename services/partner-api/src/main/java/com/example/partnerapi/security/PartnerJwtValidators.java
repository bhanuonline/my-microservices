package com.example.partnerapi.security;

import com.example.partnerapi.config.PartnerApiProperties;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;

import java.util.List;

/**
 * The checks every access token must pass <b>after</b> its signature has been verified.
 *
 * <ol>
 *   <li><b>exp / nbf</b> with a small clock-skew allowance: no expired or not-yet-valid tokens.</li>
 *   <li><b>iss</b> equals our authorization server: no tokens from another issuer, even if
 *       they happen to be signed with a trusted key.</li>
 *   <li><b>aud</b> contains {@code partner-api}: a token minted for another service
 *       (e.g. the admin API) cannot be replayed here ("confused deputy" / token substitution).</li>
 *   <li><b>client_id</b> is present and equals {@code sub}: the token was issued via
 *       {@code client_credentials} to a partner <i>system</i>, not to an end user logging in
 *       through a browser. The value becomes the partner identity used for data ownership.</li>
 * </ol>
 *
 * <p>Kept separate from {@code SecurityConfig} so tests can run the exact production chain
 * against locally signed tokens.
 */
public final class PartnerJwtValidators {

    /** Claim carrying the OAuth2 client id; added by the auth-server for partner-api tokens. */
    public static final String CLIENT_ID_CLAIM = "client_id";

    private PartnerJwtValidators() {
    }

    /**
     * @param jwt JWT settings (issuer, audience, clock skew)
     * @return composite validator; fails on the first unmet rule
     */
    public static OAuth2TokenValidator<Jwt> create(PartnerApiProperties.Jwt jwt) {
        return new DelegatingOAuth2TokenValidator<>(List.of(
                new JwtTimestampValidator(jwt.clockSkew()),
                new JwtIssuerValidator(jwt.issuer()),
                audience(jwt.audience()),
                PartnerJwtValidators::machineClient));
    }

    private static OAuth2TokenValidator<Jwt> audience(String required) {
        return token -> {
            List<String> aud = token.getAudience();
            return aud != null && aud.contains(required)
                    ? OAuth2TokenValidatorResult.success()
                    : failure("The token is not intended for this API (aud must contain '" + required + "')");
        };
    }

    private static OAuth2TokenValidatorResult machineClient(Jwt token) {
        String clientId = token.getClaimAsString(CLIENT_ID_CLAIM);
        if (clientId == null || clientId.isBlank()) {
            return failure("The token has no client_id claim");
        }
        if (!clientId.equals(token.getSubject())) {
            return failure("Only client-credentials tokens are accepted");
        }
        return OAuth2TokenValidatorResult.success();
    }

    private static OAuth2TokenValidatorResult failure(String description) {
        return OAuth2TokenValidatorResult.failure(new OAuth2Error(OAuth2ErrorCodes.INVALID_TOKEN, description, null));
    }
}

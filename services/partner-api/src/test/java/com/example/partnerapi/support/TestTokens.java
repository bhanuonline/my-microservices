package com.example.partnerapi.support;

import com.example.partnerapi.config.PartnerApiProperties;
import com.example.partnerapi.security.PartnerJwtValidators;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.List;
import java.util.function.Consumer;

/**
 * Mints <b>real RS256-signed JWTs</b> for tests, playing the role of the auth-server.
 *
 * <p>The {@link #testJwtDecoder} replaces only the key source (a local public key instead of
 * fetching the auth-server's JWKS); it runs the exact production validator chain from
 * {@link PartnerJwtValidators}. Tests therefore exercise signature verification and the
 * issuer / audience / expiry / client-type rules end to end.
 */
@TestConfiguration
public class TestTokens {

    /** Issuer the test application is configured with (application.yml default). */
    public static final String ISSUER = "http://localhost:8095";
    /** Partner that owns seeded products a01-a03. */
    public static final String ACME = "partner-acme";
    /** Partner that owns seeded products a04-a05. */
    public static final String GLOBEX = "partner-globex";

    /**
     * Magic token value: the test decoder fails as Nimbus does when the JWKS endpoint is
     * unreachable (a plain {@code JwtException}, not a "bad token" exception).
     */
    public static final String KEY_SOURCE_OUTAGE = "simulate.key-source.outage";

    private static final KeyPair TRUSTED = generate();
    private static final KeyPair UNTRUSTED = generate();

    /**
     * @param properties the application's JWT settings
     * @return decoder trusting the test key, with production validators
     */
    @Bean
    @Primary
    JwtDecoder testJwtDecoder(PartnerApiProperties properties) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey((RSAPublicKey) TRUSTED.getPublic())
                .signatureAlgorithm(SignatureAlgorithm.RS256)
                .build();
        decoder.setJwtValidator(PartnerJwtValidators.create(properties.security().jwt()));
        return token -> {
            if (KEY_SOURCE_OUTAGE.equals(token)) {
                throw new JwtException("Couldn't retrieve remote JWK set: Connection refused");
            }
            return decoder.decode(token);
        };
    }

    /**
     * A valid partner token, as the auth-server would issue for client credentials.
     *
     * @param clientId partner client id
     * @param scopes   space-separated scopes
     * @return signed JWT
     */
    public static String partner(String clientId, String scopes) {
        return sign(TRUSTED, claims -> claims.subject(clientId).claim("client_id", clientId).claim("scope", scopes));
    }

    /**
     * A partner token with custom claim changes, for negative tests.
     *
     * @param customizer applied after the valid defaults
     * @return signed JWT
     */
    public static String partnerWith(Consumer<JwtClaimsSet.Builder> customizer) {
        return sign(TRUSTED, claims -> {
            claims.subject(ACME).claim("client_id", ACME).claim("scope", "products.read products.write");
            customizer.accept(claims);
        });
    }

    /** @return an otherwise valid token signed with a key the API does not trust */
    public static String signedByUnknownKey() {
        return sign(UNTRUSTED, claims -> claims.subject(ACME).claim("client_id", ACME).claim("scope", "products.read"));
    }

    private static String sign(KeyPair keys, Consumer<JwtClaimsSet.Builder> customizer) {
        RSAKey jwk = new RSAKey.Builder((RSAPublicKey) keys.getPublic())
                .privateKey((RSAPrivateKey) keys.getPrivate())
                .keyID("test-key")
                .build();
        JwtEncoder encoder = new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(jwk)));
        Instant now = Instant.now();
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .issuer(ISSUER)
                .audience(List.of("partner-api"))
                .issuedAt(now)
                .notBefore(now)
                .expiresAt(now.plusSeconds(300));
        customizer.accept(claims);
        JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256).keyId("test-key").build();
        return encoder.encode(JwtEncoderParameters.from(header, claims.build())).getTokenValue();
    }

    private static KeyPair generate() {
        try {
            KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
            gen.initialize(2048);
            return gen.generateKeyPair();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}

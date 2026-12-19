import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * LOAD TESTS ONLY. Stands in for the authorization server: generates a throw-away RSA key,
 * writes its public JWKS (serve it and point AUTH_JWKS_URI at it) and one partner token per
 * load-test partner. The tokens are shaped exactly like auth-server's client_credentials tokens
 * (aud partner-api, client_id = sub), so the service validates them for real: no security switch.
 *
 * <pre>
 * java -cp ~/.m2/repository/com/nimbusds/nimbus-jose-jwt/9.37.3/nimbus-jose-jwt-9.37.3.jar \
 *      load/tools/MintTokens.java &lt;outDir&gt; &lt;issuer&gt; &lt;ttlMinutes&gt;
 * </pre>
 * Writes {@code jwks.json} and {@code tokens.json} ({"partner-load": "...", ...}).
 */
public class MintTokens {

    static final String SCOPES = "products.read products.write orders.read orders.write";
    /** Partners the load config gives plans to (config/application-load.yml). */
    static final String[] PARTNERS = {"partner-load", "partner-load-throttled"};

    public static void main(String[] args) throws Exception {
        if (args.length != 3) {
            System.err.println("usage: MintTokens <outDir> <issuer> <ttlMinutes>");
            System.exit(2);
        }
        Path out = Files.createDirectories(Path.of(args[0]));
        String issuer = args[1];
        long ttlMs = Long.parseLong(args[2]) * 60_000;

        RSAKey key = new RSAKeyGenerator(2048).keyID("load-test").generate();
        Files.writeString(out.resolve("jwks.json"), new JWKSet(key.toPublicJWK()).toString());

        Map<String, String> tokens = new LinkedHashMap<>();
        for (String partner : PARTNERS) {
            JWTClaimsSet claims = new JWTClaimsSet.Builder()
                    .issuer(issuer).subject(partner).audience("partner-api")
                    .claim("client_id", partner).claim("scope", SCOPES)
                    .issueTime(new Date()).expirationTime(new Date(System.currentTimeMillis() + ttlMs))
                    .build();
            SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("load-test").build(), claims);
            jwt.sign(new RSASSASigner(key));
            tokens.put(partner, jwt.serialize());
        }
        Files.writeString(out.resolve("tokens.json"), tokens.entrySet().stream()
                .map(e -> "  \"%s\": \"%s\"".formatted(e.getKey(), e.getValue()))
                .collect(Collectors.joining(",\n", "{\n", "\n}\n")));
        System.out.println("wrote " + out.resolve("jwks.json") + " and " + out.resolve("tokens.json") + " " + tokens.keySet());
    }
}

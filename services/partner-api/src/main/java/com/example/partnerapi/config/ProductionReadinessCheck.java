package com.example.partnerapi.config;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Set;

/**
 * Refuses to start under the {@code prod} profile while any development default is still in
 * effect (OWASP API8: security misconfiguration). The dev defaults keep local runs
 * zero-config; this keeps them from reaching production by accident.
 */
@Component
public class ProductionReadinessCheck implements InitializingBean {

    /** BCrypt hashes of the documented dev passwords in application.yml. */
    static final Set<String> DEV_PASSWORD_HASHES = Set.of(
            "{bcrypt}$2a$10$mLplfkVNbFyIVecN8ZNkFuXLzW8W1Yg1Cpfu/lo4wUPY.8sB7sgXi",
            "{bcrypt}$2a$10$sUJ4gZ7KLSwreOGVuEAUr.DrSaEj1DfKagj/k5jWx96oHCOcM/uB.",
            "{bcrypt}$2a$10$evliVPokkJuQK4blF5.Qoui/h05b9D/qcgdNm0UkhHT2rEnZRqmyi");

    private final Environment env;
    private final PartnerApiProperties properties;

    /**
     * @param env        active profiles and raw settings
     * @param properties typed settings
     */
    public ProductionReadinessCheck(Environment env, PartnerApiProperties properties) {
        this.env = env;
        this.properties = properties;
    }

    @Override
    public void afterPropertiesSet() {
        if (!env.acceptsProfiles(Profiles.of("prod"))) {
            return;
        }
        List<String> problems = problems(properties, env.getProperty("springdoc.swagger-ui.enabled", Boolean.class, true));
        if (!problems.isEmpty()) {
            throw new IllegalStateException("Refusing to start with the 'prod' profile:\n - " + String.join("\n - ", problems));
        }
    }

    /**
     * @param p         settings to check
     * @param swaggerUi whether the interactive Swagger UI is on
     * @return every violation (empty = ready)
     */
    static List<String> problems(PartnerApiProperties p, boolean swaggerUi) {
        List<String> out = new ArrayList<>();
        if (p.cursor().secret().startsWith("dev-only")) {
            out.add("partner-api.cursor.secret is the dev default: set CURSOR_SECRET");
        }
        String key = new String(Base64.getDecoder().decode(p.webhooks().encryptionKey()), StandardCharsets.ISO_8859_1);
        if (key.startsWith("dev-only")) {
            out.add("partner-api.webhooks.encryption-key is the dev default: set WEBHOOK_ENCRYPTION_KEY");
        }
        p.security().basicUsers().stream().filter(u -> DEV_PASSWORD_HASHES.contains(u.password()))
                .forEach(u -> out.add("operator '" + u.username() + "' uses the dev password: set its *_PASSWORD_HASH"));
        if (p.webhooks().allowPrivateTargets()) {
            out.add("partner-api.webhooks.allow-private-targets must be false (SSRF)");
        }
        if (!p.security().jwt().issuer().startsWith("https://")) {
            out.add("partner-api.security.jwt.issuer must be an https URL");
        }
        if (!p.security().jwt().jwkSetUri().startsWith("https://")) {
            out.add("partner-api.security.jwt.jwk-set-uri must be an https URL");
        }
        if (swaggerUi) {
            out.add("springdoc.swagger-ui.enabled must be false (publish the OpenAPI document via the developer portal)");
        }
        return out;
    }
}

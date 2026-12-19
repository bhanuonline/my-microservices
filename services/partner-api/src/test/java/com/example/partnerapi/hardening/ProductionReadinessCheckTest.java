package com.example.partnerapi.hardening;

import com.example.partnerapi.config.PartnerApiProperties;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The {@code prod} profile must not start with any development default. */
@SpringBootTest
class ProductionReadinessCheckTest {

    @Autowired PartnerApiProperties dev;

    @Test
    void devDefaultsAreAllReported() {
        List<String> problems = com.example.partnerapi.config.ProductionReadinessCheckAccess.problems(dev, true);
        assertThat(problems).anyMatch(p -> p.contains("CURSOR_SECRET"))
                .anyMatch(p -> p.contains("WEBHOOK_ENCRYPTION_KEY"))
                .anyMatch(p -> p.contains("operator 'ops'"))
                .anyMatch(p -> p.contains("operator 'ops-admin'"))
                .anyMatch(p -> p.contains("allow-private-targets"))
                .anyMatch(p -> p.contains("issuer must be an https URL"))
                .anyMatch(p -> p.contains("swagger-ui"));
    }

    @Test
    void productionSettingsPass() {
        var jwt = new PartnerApiProperties.Jwt("https://auth.example.com", "https://auth.example.com/oauth2/jwks",
                "partner-api", dev.security().jwt().clockSkew(), "https://auth.example.com/oauth2/token");
        var ops = new PartnerApiProperties.BasicUser("ops", "{bcrypt}$2a$10$realrealrealrealrealrealrealrealrealrealrealrealrealre", List.of("OPS"));
        var w = dev.webhooks();
        var webhooks = new PartnerApiProperties.Webhooks(w.pollerEnabled(), w.pollInterval(), w.deliveryThreads(),
                Base64.getEncoder().encodeToString("0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.US_ASCII)),
                false, w.connectTimeout(), w.requestTimeout(), w.retrySchedule(), w.disableAfterFailures(),
                w.maxPerPartner(), w.secretOverlap(), w.retention());
        var prod = new PartnerApiProperties(dev.problemBaseUri(), new PartnerApiProperties.Security(jwt, List.of(ops)),
                dev.idempotency(), new PartnerApiProperties.Cursor("a-real-secret-from-the-vault-0123456789"),
                dev.jobs(), dev.imports(), webhooks, dev.rateLimit(), dev.limits());
        assertThat(com.example.partnerapi.config.ProductionReadinessCheckAccess.problems(prod, false)).isEmpty();
    }
}

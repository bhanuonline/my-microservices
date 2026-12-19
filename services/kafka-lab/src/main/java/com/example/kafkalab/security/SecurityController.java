package com.example.kafkalab.security;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.ScramMechanism;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.acl.AclOperation;
import org.apache.kafka.common.resource.ResourceType;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.http.HttpStatus;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Phase 10 endpoints — security. ACL/user endpoints need the secured broker (kafka-secure-compose.yml +
 * profile 'secure'); against the plain broker they return 409 "no authorizer".
 *
 * <pre>
 * GET    /kafka/security/config                  the app's own client security (no secrets)
 * GET    /kafka/security/acls?principal=User:alice
 * POST   /kafka/security/acls/producer           {principal, topic, prefixed}
 * POST   /kafka/security/acls/consumer           {principal, topic, group, prefixed}
 * POST   /kafka/security/acls/transactional      {principal, topic, transactionalIdPrefix}
 * POST   /kafka/security/acls/deny               {principal, resourceType, name, operation, prefixed}
 * DELETE /kafka/security/acls?principal=User:alice
 * GET    /kafka/security/users                   SCRAM users (names + mechanisms only)
 * PUT    /kafka/security/users/{name}            {password, mechanism}
 * DELETE /kafka/security/users/{name}?mechanism=SCRAM_SHA_512
 * POST   /kafka/security/probe                   {username, password, mechanism, topic} → authn + authz result
 * </pre>
 * LAB ONLY: these endpoints accept passwords and change cluster security — in a real system they would sit
 * behind strong authentication (or not exist: use GitOps for ACLs, e.g. Strimzi KafkaUser / Terraform / JulieOps).
 */
@RestController
@RequestMapping("/kafka/security")
public class SecurityController {

    private final AclAdminService acls;
    private final KafkaSecurityProperties security;
    private final KafkaAdmin kafkaAdmin;

    public SecurityController(AclAdminService acls, KafkaSecurityProperties security, KafkaAdmin kafkaAdmin) {
        this.acls = acls;
        this.security = security;
        this.kafkaAdmin = kafkaAdmin;
    }

    @GetMapping("/config")
    public Map<String, Object> config() {
        return security.describe();
    }

    @GetMapping("/acls")
    public List<AclAdminService.AclView> list(@RequestParam(required = false) String principal) {
        return acls.list(principal);
    }

    @PostMapping("/acls/producer")
    @ResponseStatus(HttpStatus.CREATED)
    public List<AclAdminService.AclView> producer(@RequestBody Grant g) {
        return acls.grantProducer(required(g.principal(), "principal"), required(g.topic(), "topic"), g.prefixed());
    }

    @PostMapping("/acls/consumer")
    @ResponseStatus(HttpStatus.CREATED)
    public List<AclAdminService.AclView> consumer(@RequestBody Grant g) {
        return acls.grantConsumer(required(g.principal(), "principal"), required(g.topic(), "topic"),
                required(g.group(), "group"), g.prefixed());
    }

    @PostMapping("/acls/transactional")
    @ResponseStatus(HttpStatus.CREATED)
    public List<AclAdminService.AclView> transactional(@RequestBody Grant g) {
        return acls.grantTransactional(required(g.principal(), "principal"), required(g.topic(), "topic"),
                required(g.transactionalIdPrefix(), "transactionalIdPrefix"));
    }

    @PostMapping("/acls/deny")
    @ResponseStatus(HttpStatus.CREATED)
    public List<AclAdminService.AclView> deny(@RequestBody Deny d) {
        return acls.deny(required(d.principal(), "principal"),
                ResourceType.fromString(required(d.resourceType(), "resourceType")), required(d.name(), "name"),
                d.prefixed(), AclOperation.fromString(required(d.operation(), "operation")));
    }

    @DeleteMapping("/acls")
    public Map<String, Integer> revoke(@RequestParam String principal) {
        return Map.of("deleted", acls.revokeAll(principal));
    }

    @GetMapping("/users")
    public Map<String, List<String>> users() {
        return acls.scramUsers();
    }

    @PutMapping("/users/{name}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void upsertUser(@PathVariable String name, @RequestBody UserRequest req) {
        acls.upsertScramUser(name, req.password(), mechanism(req.mechanism()));
    }

    @DeleteMapping("/users/{name}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteUser(@PathVariable String name, @RequestParam(defaultValue = "SCRAM_SHA_512") String mechanism) {
        acls.deleteScramUser(name, mechanism(mechanism));
    }

    /**
     * Connects as another user and reports what happens — the quickest way to SEE authentication vs
     * authorization failures: SaslAuthenticationException (who are you?) vs TopicAuthorizationException
     * (you may not).
     */
    @PostMapping("/probe")
    public Map<String, Object> probe(@RequestBody Probe p) {
        Map<String, Object> cfg = new HashMap<>(kafkaAdmin.getConfigurationProperties());
        cfg.putAll(security.clientConfigs());                       // SSL settings of this app, if any
        String protocol = security.enabled() ? security.protocol() : "SASL_PLAINTEXT";
        cfg.putAll(SecureClientConfigs.sasl(protocol, p.mechanism() == null ? "SCRAM-SHA-512" : p.mechanism(),
                p.username(), p.password()));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("username", p.username());
        Map<String, Object> adminCfg = new HashMap<>(cfg);
        adminCfg.put(AdminClientConfig.DEFAULT_API_TIMEOUT_MS_CONFIG, 8_000);
        adminCfg.put(AdminClientConfig.REQUEST_TIMEOUT_MS_CONFIG, 5_000);
        try (Admin admin = Admin.create(adminCfg)) {
            admin.describeCluster().clusterId().get(8, TimeUnit.SECONDS);
            out.put("authentication", "OK");
        } catch (Exception e) {
            out.put("authentication", cause(e));
            return out;
        }
        if (p.topic() != null) {
            Map<String, Object> prodCfg = new HashMap<>(cfg);
            prodCfg.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
            prodCfg.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
            prodCfg.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, false);   // isolate the TOPIC permission
            prodCfg.put(ProducerConfig.MAX_BLOCK_MS_CONFIG, 8_000);
            prodCfg.put(ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG, 8_000);
            prodCfg.put(ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG, 5_000);
            try (KafkaProducer<String, String> producer = new KafkaProducer<>(prodCfg)) {
                producer.send(new ProducerRecord<>(p.topic(), "probe", "probe")).get(10, TimeUnit.SECONDS);
                out.put("produce", "OK");
            } catch (Exception e) {
                out.put("produce", cause(e));
            }
        }
        return out;
    }

    private static String cause(Exception e) {
        Throwable t = e;
        while (t.getCause() != null && t != t.getCause()) {
            t = t.getCause();
        }
        return t.getClass().getSimpleName() + ": " + t.getMessage();
    }

    private static ScramMechanism mechanism(String s) {
        String m = s == null ? "SCRAM_SHA_512" : s.replace('-', '_').toUpperCase();
        return ScramMechanism.valueOf(m);
    }

    /** Missing fields → 400 (IllegalArgumentException), instead of a NullPointerException deep in the Admin client → 500. */
    private static String required(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value;
    }

    public record Grant(String principal, String topic, String group, String transactionalIdPrefix, boolean prefixed) {
    }

    public record Deny(String principal, String resourceType, String name, String operation, boolean prefixed) {
    }

    public record UserRequest(String password, String mechanism) {
    }

    /** toString without the password. */
    public record Probe(String username, String password, String mechanism, String topic) {
        @Override
        public String toString() {
            return "Probe[username=" + username + ", mechanism=" + mechanism + ", topic=" + topic + "]";
        }
    }
}

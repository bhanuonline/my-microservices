package com.example.kafkalab.security;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.ScramCredentialInfo;
import org.apache.kafka.clients.admin.ScramMechanism;
import org.apache.kafka.clients.admin.UserScramCredentialDeletion;
import org.apache.kafka.clients.admin.UserScramCredentialUpsertion;
import org.apache.kafka.clients.admin.UserScramCredentialsDescription;
import org.apache.kafka.common.KafkaFuture;
import org.apache.kafka.common.acl.AccessControlEntry;
import org.apache.kafka.common.acl.AccessControlEntryFilter;
import org.apache.kafka.common.acl.AclBinding;
import org.apache.kafka.common.acl.AclBindingFilter;
import org.apache.kafka.common.acl.AclOperation;
import org.apache.kafka.common.acl.AclPermissionType;
import org.apache.kafka.common.errors.AuthenticationException;
import org.apache.kafka.common.errors.AuthorizationException;
import org.apache.kafka.common.errors.ResourceNotFoundException;
import org.apache.kafka.common.errors.SecurityDisabledException;
import org.apache.kafka.common.resource.PatternType;
import org.apache.kafka.common.resource.ResourcePattern;
import org.apache.kafka.common.resource.ResourcePatternFilter;
import org.apache.kafka.common.resource.ResourceType;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * ACLs and SCRAM users through the Admin API ({@code kafka-acls.sh} / {@code kafka-configs.sh --entity-type users}).
 *
 * <p>An ACL = principal + ALLOW|DENY + operation + resource pattern (+ host).
 * <pre>
 * principal  User:alice            (from SASL username, or the client cert DN with mTLS)
 * resource   TOPIC | GROUP | TRANSACTIONAL_ID | CLUSTER | DELEGATION_TOKEN
 * pattern    LITERAL (exact name, or "*") | PREFIXED ("lab.team-a.")
 * operation  READ WRITE CREATE DELETE ALTER DESCRIBE DESCRIBE_CONFIGS ALTER_CONFIGS IDEMPOTENT_WRITE ALL …
 * </pre>
 * Evaluation: any matching DENY wins; otherwise any matching ALLOW; otherwise denied
 * (unless the broker sets {@code allow.everyone.if.no.acl.found=true}). Super users skip ACLs.
 */
@Service
public class AclAdminService {

    private final Admin admin;

    public AclAdminService(Admin opsAdmin) {
        this.admin = opsAdmin;
    }

    /** Producer: WRITE + DESCRIBE on the topic(s). (Idempotent producers no longer need cluster IDEMPOTENT_WRITE since 3.0 — WRITE on a topic implies it.) */
    public List<AclView> grantProducer(String principal, String topic, boolean prefixed) {
        PatternType pt = prefixed ? PatternType.PREFIXED : PatternType.LITERAL;
        return create(List.of(
                allow(principal, ResourceType.TOPIC, topic, pt, AclOperation.WRITE),
                allow(principal, ResourceType.TOPIC, topic, pt, AclOperation.DESCRIBE)));
    }

    /** Consumer: READ + DESCRIBE on the topic AND READ on the consumer group (offset commits, joining). */
    public List<AclView> grantConsumer(String principal, String topic, String group, boolean prefixed) {
        PatternType pt = prefixed ? PatternType.PREFIXED : PatternType.LITERAL;
        return create(List.of(
                allow(principal, ResourceType.TOPIC, topic, pt, AclOperation.READ),
                allow(principal, ResourceType.TOPIC, topic, pt, AclOperation.DESCRIBE),
                allow(principal, ResourceType.GROUP, group, pt, AclOperation.READ)));
    }

    /** Transactional producer: producer ACLs + WRITE/DESCRIBE on its transactional.id (prefix). */
    public List<AclView> grantTransactional(String principal, String topic, String transactionalIdPrefix) {
        List<AclView> out = new ArrayList<>(grantProducer(principal, topic, false));
        out.addAll(create(List.of(
                allow(principal, ResourceType.TRANSACTIONAL_ID, transactionalIdPrefix, PatternType.PREFIXED, AclOperation.WRITE),
                allow(principal, ResourceType.TRANSACTIONAL_ID, transactionalIdPrefix, PatternType.PREFIXED, AclOperation.DESCRIBE))));
        return out;
    }

    public List<AclView> deny(String principal, ResourceType type, String name, boolean prefixed, AclOperation op) {
        return create(List.of(new AclBinding(
                new ResourcePattern(type, name, prefixed ? PatternType.PREFIXED : PatternType.LITERAL),
                new AccessControlEntry(principal, "*", op, AclPermissionType.DENY))));
    }

    /** principal == null → every ACL in the cluster. */
    public List<AclView> list(String principal) {
        AclBindingFilter filter = new AclBindingFilter(ResourcePatternFilter.ANY,
                new AccessControlEntryFilter(principal, null, AclOperation.ANY, AclPermissionType.ANY));
        return call(admin.describeAcls(filter).values()).stream().map(AclView::of)
                .sorted(Comparator.comparing(AclView::principal).thenComparing(AclView::resource)
                        .thenComparing(AclView::operation))
                .toList();
    }

    public int revokeAll(String principal) {
        AclBindingFilter filter = new AclBindingFilter(ResourcePatternFilter.ANY,
                new AccessControlEntryFilter(principal, null, AclOperation.ANY, AclPermissionType.ANY));
        return call(admin.deleteAcls(List.of(filter)).all()).size();
    }

    // ── SCRAM users (stored in the cluster metadata; KRaft supports this since 3.5) ──
    public void upsertScramUser(String user, String password, ScramMechanism mechanism) {
        call(admin.alterUserScramCredentials(List.of(new UserScramCredentialUpsertion(
                user, new ScramCredentialInfo(mechanism, 8192), password))).all());
    }

    public void deleteScramUser(String user, ScramMechanism mechanism) {
        call(admin.alterUserScramCredentials(List.of(new UserScramCredentialDeletion(user, mechanism))).all());
    }

    /** Only user names + mechanisms + iterations come back — never the credentials. */
    public Map<String, List<String>> scramUsers() {
        Map<String, UserScramCredentialsDescription> all = call(admin.describeUserScramCredentials().all());
        Map<String, List<String>> out = new java.util.TreeMap<>();
        all.forEach((user, d) -> out.put(user, d.credentialInfos().stream()
                .map(i -> i.mechanism() + " (" + i.iterations() + " iterations)").toList()));
        return out;
    }

    // ── helpers ─────────────────────────────────────────────────────────
    private static AclBinding allow(String principal, ResourceType type, String name, PatternType pt, AclOperation op) {
        return new AclBinding(new ResourcePattern(type, name, pt),
                new AccessControlEntry(principal, "*", op, AclPermissionType.ALLOW));
    }

    private List<AclView> create(List<AclBinding> bindings) {
        bindings.forEach(b -> {
            if (!b.entry().principal().startsWith("User:")) {
                throw new IllegalArgumentException("principal must look like User:<name>");
            }
        });
        call(admin.createAcls(bindings).all());
        return bindings.stream().map(AclView::of).toList();
    }

    private static <T> T call(KafkaFuture<T> f) {
        try {
            return f.get(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "interrupted");
        } catch (ExecutionException e) {
            Throwable t = e.getCause();
            if (t instanceof SecurityDisabledException) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "This broker has no authorizer configured "
                        + "(ACLs disabled) — start kafka-secure-compose.yml and run with profile 'secure'. " + t.getMessage());
            }
            if (t instanceof AuthorizationException) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, t.getClass().getSimpleName() + ": " + t.getMessage());
            }
            if (t instanceof AuthenticationException) {
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, t.getClass().getSimpleName() + ": " + t.getMessage());
            }
            if (t instanceof ResourceNotFoundException) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, t.getMessage());
            }
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, t.getClass().getSimpleName() + ": " + t.getMessage());
        } catch (java.util.concurrent.TimeoutException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "admin call timed out");
        }
    }

    public record AclView(String principal, String permission, String operation, String resource, String pattern, String host) {
        static AclView of(AclBinding b) {
            return new AclView(b.entry().principal(), b.entry().permissionType().toString(),
                    b.entry().operation().toString(), b.pattern().resourceType() + ":" + b.pattern().name(),
                    b.pattern().patternType().toString(), b.entry().host());
        }
    }
}

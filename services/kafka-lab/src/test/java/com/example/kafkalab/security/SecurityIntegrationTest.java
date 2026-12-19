package com.example.kafkalab.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import org.apache.kafka.clients.CommonClientConfigs;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.admin.ScramMechanism;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.acl.AccessControlEntry;
import org.apache.kafka.common.acl.AclBinding;
import org.apache.kafka.common.acl.AclOperation;
import org.apache.kafka.common.acl.AclPermissionType;
import org.apache.kafka.common.errors.GroupAuthorizationException;
import org.apache.kafka.common.errors.SaslAuthenticationException;
import org.apache.kafka.common.errors.TopicAuthorizationException;
import org.apache.kafka.common.resource.PatternType;
import org.apache.kafka.common.resource.ResourcePattern;
import org.apache.kafka.common.resource.ResourceType;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import kafka.testkit.KafkaClusterTestKit;
import kafka.testkit.TestKitNodes;

/**
 * A REAL secured broker, in-JVM, no Docker: KRaft + SASL/PLAIN + SASL/SCRAM-SHA-512 + StandardAuthorizer.
 *
 * <pre>
 * users (PLAIN, defined in the broker JAAS): admin (super user), alice, bob
 * users (SCRAM, created at runtime via Admin API): carol
 * allow.everyone.if.no.acl.found=false → no ACL = denied
 * </pre>
 * No Spring context: the broker is not compatible with the rest of the app's (PLAINTEXT) configuration;
 * this test drives {@link AclAdminService} and {@link SecureClientConfigs} directly.
 *
 * <p>Uses Kafka's {@link KafkaClusterTestKit} directly instead of Spring's EmbeddedKafkaKraftBroker: the test
 * kit FORCES {@code listener.security.protocol.map=EXTERNAL:PLAINTEXT,…} over the shared config props; only
 * the per-node {@code propertyOverrides()} are applied after it.
 */
class SecurityIntegrationTest {

    private static final Duration WAIT = Duration.ofSeconds(20);
    private static KafkaClusterTestKit cluster;
    private static Admin admin;
    private static AclAdminService acls;

    @BeforeAll
    static void startSecuredBroker() throws Exception {
        TestKitNodes nodes = new TestKitNodes.Builder()
                .setCombined(true).setNumBrokerNodes(1).setNumControllerNodes(1).build();
        // test kit listeners: EXTERNAL (clients) + CONTROLLER. Secure the client listener only.
        nodes.brokerNodes().get(0).propertyOverrides()
                .put("listener.security.protocol.map", "EXTERNAL:SASL_PLAINTEXT,CONTROLLER:PLAINTEXT");
        Map<String, String> props = Map.of(
                "sasl.enabled.mechanisms", "PLAIN,SCRAM-SHA-512",
                "sasl.mechanism.inter.broker.protocol", "PLAIN",
                // PLAIN users are defined in the JAAS config (user_<name>="<password>"); username/password = the
                // broker's own identity when it connects as a client (inter-broker).
                "listener.name.external.plain.sasl.jaas.config",
                "org.apache.kafka.common.security.plain.PlainLoginModule required "
                        + "username=\"admin\" password=\"admin-secret\" "
                        + "user_admin=\"admin-secret\" user_alice=\"alice-secret\" user_bob=\"bob-secret\";",
                "listener.name.external.scram-sha-512.sasl.jaas.config",
                "org.apache.kafka.common.security.scram.ScramLoginModule required;",
                "authorizer.class.name", "org.apache.kafka.metadata.authorizer.StandardAuthorizer",
                // ANONYMOUS = the broker → controller connection on the PLAINTEXT controller listener
                "super.users", "User:admin;User:ANONYMOUS",
                "allow.everyone.if.no.acl.found", "false",
                "offsets.topic.replication.factor", "1",
                "group.initial.rebalance.delay.ms", "0");
        KafkaClusterTestKit.Builder builder = new KafkaClusterTestKit.Builder(nodes);
        props.forEach(builder::setConfigProp);
        cluster = builder.build();
        cluster.format();
        cluster.startup();
        cluster.waitForReadyBrokers();
        admin = Admin.create(cfg("admin", "admin-secret", "PLAIN"));
        acls = new AclAdminService(admin);
    }

    @AfterAll
    static void stop() throws Exception {
        if (admin != null) {
            admin.close(Duration.ofSeconds(5));
        }
        if (cluster != null) {
            cluster.close();
        }
    }

    // ── authentication ──────────────────────────────────────────────────
    @Test
    void wrongPasswordOrUnknownUserFailsAuthentication() {
        for (Map<String, Object> bad : List.of(cfg("alice", "WRONG", "PLAIN"), cfg("mallory", "x", "PLAIN"))) {
            try (Admin a = Admin.create(bad)) {
                assertThatThrownBy(() -> a.describeCluster().clusterId().get(10, TimeUnit.SECONDS))
                        .isInstanceOf(ExecutionException.class)
                        .hasCauseInstanceOf(SaslAuthenticationException.class);
            }
        }
    }

    @Test
    void scramUserIsManagedAtRuntimeThroughTheAdminApi() {
        acls.upsertScramUser("carol", "carol-secret", ScramMechanism.SCRAM_SHA_512);
        assertThat(acls.scramUsers()).containsKey("carol");
        await().atMost(WAIT).ignoreExceptions().untilAsserted(() -> {
            try (Admin carol = Admin.create(cfg("carol", "carol-secret", "SCRAM-SHA-512"))) {
                assertThat(carol.describeCluster().clusterId().get(5, TimeUnit.SECONDS)).isNotBlank();
            }
        });
        // PLAIN credentials don't work for a SCRAM-only user and vice versa
        try (Admin wrongMech = Admin.create(cfg("carol", "carol-secret", "PLAIN"))) {
            assertThatThrownBy(() -> wrongMech.describeCluster().clusterId().get(10, TimeUnit.SECONDS))
                    .hasCauseInstanceOf(SaslAuthenticationException.class);
        }

        acls.deleteScramUser("carol", ScramMechanism.SCRAM_SHA_512);
        await().atMost(WAIT).untilAsserted(() -> {
            try (Admin carol = Admin.create(cfg("carol", "carol-secret", "SCRAM-SHA-512"))) {
                assertThatThrownBy(() -> carol.describeCluster().clusterId().get(5, TimeUnit.SECONDS))
                        .hasCauseInstanceOf(SaslAuthenticationException.class);
            }
        });
    }

    // ── authorization ───────────────────────────────────────────────────
    @Test
    void authenticatedButNoAclMeansDenied_superUserIsNot() throws Exception {
        String topic = topic("no-acl");
        assertThat(produce("alice", "alice-secret", topic)).isInstanceOf(TopicAuthorizationException.class);
        assertThat(produce("admin", "admin-secret", topic)).isNull();          // super user skips ACLs
    }

    @Test
    void producerAcl_thenConsumerNeedsTopicAndGroupAcls() throws Exception {
        String topic = topic("orders");
        String group = "bob-group-" + UUID.randomUUID().toString().substring(0, 6);

        acls.grantProducer("User:alice", topic, false);
        await().atMost(WAIT).untilAsserted(() -> assertThat(produce("alice", "alice-secret", topic)).isNull());

        // topic READ only → the group is still forbidden (joining + committing offsets is a GROUP operation)
        admin.createAcls(List.of(
                new AclBinding(new ResourcePattern(ResourceType.TOPIC, topic, PatternType.LITERAL),
                        new AccessControlEntry("User:bob", "*", AclOperation.READ, AclPermissionType.ALLOW)),
                new AclBinding(new ResourcePattern(ResourceType.TOPIC, topic, PatternType.LITERAL),
                        new AccessControlEntry("User:bob", "*", AclOperation.DESCRIBE, AclPermissionType.ALLOW))))
                .all().get();
        await().atMost(WAIT).untilAsserted(() ->
                assertThat(consume("bob", "bob-secret", topic, group)).isInstanceOf(GroupAuthorizationException.class));

        acls.grantConsumer("User:bob", topic, group, false);
        await().atMost(WAIT).untilAsserted(() -> assertThat(consume("bob", "bob-secret", topic, group)).isEqualTo("ok"));
        // bob can read but not write
        assertThat(produce("bob", "bob-secret", topic)).isInstanceOf(TopicAuthorizationException.class);
    }

    @Test
    void prefixedAclCoversEveryTopicWithThePrefix() throws Exception {
        String prefix = "lab.sec.team-" + UUID.randomUUID().toString().substring(0, 4) + ".";
        String mine = createTopic(prefix + "events");
        String other = topic("other-team");
        acls.grantProducer("User:alice", prefix, true);
        await().atMost(WAIT).untilAsserted(() -> assertThat(produce("alice", "alice-secret", mine)).isNull());
        assertThat(produce("alice", "alice-secret", other)).isInstanceOf(TopicAuthorizationException.class);
    }

    @Test
    void denyWinsOverAllow() throws Exception {
        String prefix = "lab.sec.deny-" + UUID.randomUUID().toString().substring(0, 4) + ".";
        String open = createTopic(prefix + "open");
        String secret = createTopic(prefix + "secret");
        acls.grantProducer("User:alice", prefix, true);
        acls.deny("User:alice", ResourceType.TOPIC, secret, false, AclOperation.WRITE);
        await().atMost(WAIT).untilAsserted(() -> {
            assertThat(produce("alice", "alice-secret", open)).isNull();
            assertThat(produce("alice", "alice-secret", secret)).isInstanceOf(TopicAuthorizationException.class);
        });
    }

    @Test
    void listAndRevokeAcls() {
        String topic = "lab.sec.list-" + UUID.randomUUID().toString().substring(0, 4);
        acls.grantConsumer("User:dave", topic, "dave-group", false);
        await().atMost(WAIT).untilAsserted(() -> assertThat(acls.list("User:dave")).hasSize(3)
                .extracting(AclAdminService.AclView::operation).containsExactlyInAnyOrder("READ", "DESCRIBE", "READ"));
        assertThat(acls.revokeAll("User:dave")).isEqualTo(3);
        await().atMost(WAIT).untilAsserted(() -> assertThat(acls.list("User:dave")).isEmpty());
    }

    // ── helpers ─────────────────────────────────────────────────────────
    private static Map<String, Object> cfg(String user, String password, String mechanism) {
        Map<String, Object> m = new HashMap<>(SecureClientConfigs.sasl("SASL_PLAINTEXT", mechanism, user, password));
        m.put(CommonClientConfigs.BOOTSTRAP_SERVERS_CONFIG, cluster.clientProperties().getProperty(CommonClientConfigs.BOOTSTRAP_SERVERS_CONFIG));
        m.put(CommonClientConfigs.REQUEST_TIMEOUT_MS_CONFIG, 5_000);
        m.put(CommonClientConfigs.DEFAULT_API_TIMEOUT_MS_CONFIG, 10_000);
        return m;
    }

    private static String topic(String name) throws Exception {
        return createTopic("lab.sec." + name + "-" + UUID.randomUUID().toString().substring(0, 6));
    }

    private static String createTopic(String name) throws Exception {
        admin.createTopics(List.of(new NewTopic(name, 1, (short) 1))).all().get();
        return name;
    }

    /** @return null on success, otherwise the root cause */
    private static Throwable produce(String user, String password, String topic) {
        Map<String, Object> c = cfg(user, password, "PLAIN");
        c.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        c.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        // Non-idempotent: otherwise InitProducerId could fail first with a CLUSTER authorization error
        c.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, false);
        c.put(ProducerConfig.MAX_BLOCK_MS_CONFIG, 5_000);
        c.put(ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG, 6_000);
        c.put(ProducerConfig.LINGER_MS_CONFIG, 0);
        try (KafkaProducer<String, String> p = new KafkaProducer<>(c)) {
            p.send(new ProducerRecord<>(topic, "k", "v")).get(10, TimeUnit.SECONDS);
            return null;
        } catch (Exception e) {
            return root(e);
        }
    }

    /** @return "ok" when a record was read, otherwise the exception (as its root cause) */
    private static Object consume(String user, String password, String topic, String group) {
        Map<String, Object> c = cfg(user, password, "PLAIN");
        c.put(ConsumerConfig.GROUP_ID_CONFIG, group);
        c.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        c.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        c.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(c)) {
            consumer.subscribe(List.of(topic));
            long deadline = System.currentTimeMillis() + 10_000;
            while (System.currentTimeMillis() < deadline) {
                ConsumerRecords<String, String> records = consumer.poll(Duration.ofMillis(500));
                if (!records.isEmpty()) {
                    return "ok";
                }
            }
            return "no records";
        } catch (Exception e) {
            return root(e);
        }
    }

    private static Throwable root(Throwable t) {
        while (t.getCause() != null && t.getCause() != t) {
            t = t.getCause();
        }
        return t;
    }
}

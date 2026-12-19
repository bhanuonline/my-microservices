package com.example.kafkalab.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.apache.kafka.clients.CommonClientConfigs;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.errors.SslAuthenticationException;
import org.apache.kafka.common.errors.TopicAuthorizationException;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import kafka.testkit.KafkaClusterTestKit;
import kafka.testkit.TestKitNodes;

/**
 * TLS with client certificates (mTLS) — encryption + identity from the certificate, no SASL.
 *
 * <p>Certificates come from {@code kafka-secure/gen-certs.sh} (the same script you use for the Docker broker),
 * run into a temp dir. {@code ssl.principal.mapping.rules} turns {@code CN=kafka-lab} into {@code User:kafka-lab}.
 */
class TlsIntegrationTest {

    private static final String PASS = "changeit";
    private static Path certs;
    private static KafkaClusterTestKit cluster;
    private static Admin admin;
    private static AclAdminService acls;

    @BeforeAll
    static void startTlsBroker() throws Exception {
        File script = new File("../../kafka-secure/gen-certs.sh");
        Assumptions.assumeTrue(script.exists() && new File("/bin/bash").exists(), "needs bash + gen-certs.sh");
        certs = Files.createTempDirectory("kafka-lab-certs");
        Process p = new ProcessBuilder("/bin/bash", script.getAbsolutePath(), certs.toString())
                .redirectErrorStream(true).start();
        p.getInputStream().transferTo(java.io.OutputStream.nullOutputStream());
        assertThat(p.waitFor(60, TimeUnit.SECONDS)).isTrue();
        assertThat(p.exitValue()).as("gen-certs.sh exit code").isZero();

        TestKitNodes nodes = new TestKitNodes.Builder()
                .setCombined(true).setNumBrokerNodes(1).setNumControllerNodes(1).build();
        nodes.brokerNodes().get(0).propertyOverrides()
                .put("listener.security.protocol.map", "EXTERNAL:SSL,CONTROLLER:PLAINTEXT");
        String l = "listener.name.external.";
        Map<String, String> props = new HashMap<>();
        props.put(l + "ssl.keystore.location", cert("broker.keystore.p12"));
        props.put(l + "ssl.keystore.password", PASS);
        props.put(l + "ssl.key.password", PASS);
        props.put(l + "ssl.keystore.type", "PKCS12");
        props.put(l + "ssl.truststore.location", cert("truststore.p12"));
        props.put(l + "ssl.truststore.password", PASS);
        props.put(l + "ssl.truststore.type", "PKCS12");
        props.put(l + "ssl.client.auth", "required");                     // ← mutual TLS
        props.put("ssl.principal.mapping.rules", "RULE:^CN=(.*?)$/$1/,DEFAULT");
        props.put("authorizer.class.name", "org.apache.kafka.metadata.authorizer.StandardAuthorizer");
        props.put("super.users", "User:my-kafka-secure;User:ANONYMOUS");   // broker cert CN = admin here
        props.put("allow.everyone.if.no.acl.found", "false");
        props.put("offsets.topic.replication.factor", "1");
        KafkaClusterTestKit.Builder builder = new KafkaClusterTestKit.Builder(nodes);
        props.forEach(builder::setConfigProp);
        cluster = builder.build();
        cluster.format();
        cluster.startup();
        cluster.waitForReadyBrokers();

        admin = Admin.create(tls("broker.keystore.p12", true));             // identity = CN=my-kafka-secure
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

    @Test
    void clientCertificateIsTheIdentity_aclsApplyToTheMappedPrincipal() throws Exception {
        String topic = "lab.tls.orders";
        admin.createTopics(List.of(new NewTopic(topic, 1, (short) 1))).all().get();

        assertThat(produce(tls("client.keystore.p12", true), topic)).isInstanceOf(TopicAuthorizationException.class);
        acls.grantProducer("User:kafka-lab", topic, false);                 // CN=kafka-lab → User:kafka-lab
        await().atMost(Duration.ofSeconds(20)).untilAsserted(() ->
                assertThat(produce(tls("client.keystore.p12", true), topic)).isNull());
    }

    @Test
    void noClientCertificateIsRejected_whenClientAuthIsRequired() {
        Map<String, Object> noCert = tls(null, true);
        try (Admin a = Admin.create(noCert)) {
            assertThatThrownBy(() -> a.describeCluster().clusterId().get(10, TimeUnit.SECONDS))
                    .hasCauseInstanceOf(SslAuthenticationException.class);
        }
    }

    @Test
    void untrustedBrokerCertificateIsRejected_withoutTheLabTruststore() {
        Map<String, Object> noTrust = tls("client.keystore.p12", false);    // JDK default CAs only
        try (Admin a = Admin.create(noTrust)) {
            assertThatThrownBy(() -> a.describeCluster().clusterId().get(10, TimeUnit.SECONDS))
                    .hasCauseInstanceOf(SslAuthenticationException.class);
        }
    }

    // ── helpers ─────────────────────────────────────────────────────────
    private static Map<String, Object> tls(String keystore, boolean trustLabCa) {
        Map<String, Object> m = new HashMap<>(SecureClientConfigs.ssl(
                trustLabCa ? cert("truststore.p12") : null, trustLabCa ? PASS : null,
                keystore == null ? null : cert(keystore), keystore == null ? null : PASS, null));
        m.put(CommonClientConfigs.SECURITY_PROTOCOL_CONFIG, "SSL");
        m.put(CommonClientConfigs.BOOTSTRAP_SERVERS_CONFIG,
                cluster.clientProperties().getProperty(CommonClientConfigs.BOOTSTRAP_SERVERS_CONFIG));
        m.put(CommonClientConfigs.REQUEST_TIMEOUT_MS_CONFIG, 5_000);
        m.put(CommonClientConfigs.DEFAULT_API_TIMEOUT_MS_CONFIG, 10_000);
        return m;
    }

    private static Throwable produce(Map<String, Object> cfg, String topic) {
        Map<String, Object> c = new HashMap<>(cfg);
        c.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        c.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        c.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, false);
        c.put(ProducerConfig.MAX_BLOCK_MS_CONFIG, 5_000);
        c.put(ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG, 6_000);
        c.put(ProducerConfig.LINGER_MS_CONFIG, 0);
        try (KafkaProducer<String, String> p = new KafkaProducer<>(c)) {
            p.send(new ProducerRecord<>(topic, "k", "v")).get(10, TimeUnit.SECONDS);
            return null;
        } catch (Exception e) {
            Throwable t = e;
            while (t.getCause() != null && t.getCause() != t) {
                t = t.getCause();
            }
            return t;
        }
    }

    private static String cert(String file) {
        return certs.resolve(file).toString();
    }
}

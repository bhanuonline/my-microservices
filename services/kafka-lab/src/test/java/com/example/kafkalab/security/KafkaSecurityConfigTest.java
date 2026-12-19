package com.example.kafkalab.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.Map;

import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.mock.env.MockEnvironment;

/** Client-side security settings, no broker. */
class KafkaSecurityConfigTest {

    @Test
    void disabledMeansNoExtraConfig() {
        assertThat(props(false, "SASL_PLAINTEXT", "PLAIN").clientConfigs()).isEmpty();
    }

    @Test
    void saslScramBuildsTheScramLoginModule() {
        Map<String, Object> cfg = props(true, "SASL_PLAINTEXT", "SCRAM-SHA-512").clientConfigs();
        assertThat(cfg).containsEntry("security.protocol", "SASL_PLAINTEXT")
                .containsEntry("sasl.mechanism", "SCRAM-SHA-512");
        assertThat((String) cfg.get("sasl.jaas.config"))
                .startsWith("org.apache.kafka.common.security.scram.ScramLoginModule required")
                .contains("username=\"kafka-lab\"", "password=\"s3cr\\\"et\"")   // quote escaped
                .endsWith(";");
    }

    @Test
    void saslSslAddsTruststoreAndHostnameVerification() {
        KafkaSecurityProperties p = new KafkaSecurityProperties(true, "SASL_SSL", "PLAIN", "u", "p",
                "/certs/truststore.p12", "ts-pass", null, null, null);
        Map<String, Object> cfg = p.clientConfigs();
        assertThat((String) cfg.get("sasl.jaas.config")).contains("PlainLoginModule");
        assertThat(cfg).containsEntry("ssl.truststore.location", "/certs/truststore.p12")
                .containsEntry("ssl.endpoint.identification.algorithm", "https")
                .doesNotContainKey("ssl.keystore.location");                           // no mTLS
    }

    @Test
    void secretsNeverAppearInToStringOrDescribe() {
        KafkaSecurityProperties p = props(true, "SASL_PLAINTEXT", "PLAIN");
        assertThat(p.toString()).doesNotContain("s3cr");
        assertThat(p.describe().toString()).doesNotContain("s3cr").contains("kafka-lab");
    }

    @Test
    void postProcessorAddsSecurityToEveryProducerFactory() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("kafka-lab.security.enabled", "true")
                .withProperty("kafka-lab.security.mechanism", "PLAIN")
                .withProperty("kafka-lab.security.username", "app")
                .withProperty("kafka-lab.security.password", "pw");
        KafkaSecurityPostProcessor bpp = new KafkaSecurityPostProcessor();
        bpp.setEnvironment(env);

        Map<String, Object> base = new HashMap<>();
        base.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, "localhost:9094");
        base.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        base.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        DefaultKafkaProducerFactory<String, String> pf = new DefaultKafkaProducerFactory<>(base);
        bpp.postProcessBeforeInitialization(pf, "pf");

        assertThat(pf.getConfigurationProperties())
                .containsEntry("security.protocol", "SASL_PLAINTEXT")   // @DefaultValue
                .containsEntry("sasl.mechanism", "PLAIN")
                .containsKey("sasl.jaas.config");
    }

    private static KafkaSecurityProperties props(boolean enabled, String protocol, String mechanism) {
        return new KafkaSecurityProperties(enabled, protocol, mechanism, "kafka-lab", "s3cr\"et",
                null, null, null, null, null);
    }
}

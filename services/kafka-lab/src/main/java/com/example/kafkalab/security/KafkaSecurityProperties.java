package com.example.kafkalab.security;

import java.util.HashMap;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code kafka-lab.security.*} — off by default (the plain kafka-compose.yml broker). Profile {@code secure}
 * (application-secure.yml) turns it on for kafka-secure-compose.yml.
 *
 * <p>With Spring Boot's AUTO-CONFIGURED factories you would simply set {@code spring.kafka.security.protocol}
 * and {@code spring.kafka.properties.sasl.*}; this lab builds every factory by hand, so
 * {@link KafkaSecurityPostProcessor} applies {@link #clientConfigs()} to all of them.
 */
@ConfigurationProperties("kafka-lab.security")
public record KafkaSecurityProperties(
        boolean enabled,
        @DefaultValue("SASL_PLAINTEXT") String protocol,
        @DefaultValue("SCRAM-SHA-512") String mechanism,
        String username,
        String password,
        String truststoreLocation,
        String truststorePassword,
        String keystoreLocation,
        String keystorePassword,
        String keyPassword) {

    /** Empty when disabled → callers can always {@code putAll}. */
    public Map<String, Object> clientConfigs() {
        if (!enabled) {
            return Map.of();
        }
        Map<String, Object> cfg = new HashMap<>();
        if (protocol.startsWith("SASL")) {
            cfg.putAll(SecureClientConfigs.sasl(protocol, mechanism, username, password));
        } else {
            cfg.put("security.protocol", protocol);
        }
        if (protocol.endsWith("SSL")) {
            cfg.putAll(SecureClientConfigs.ssl(truststoreLocation, truststorePassword, keystoreLocation,
                    keystorePassword, keyPassword));
        }
        return cfg;
    }

    /** Safe to log / return over REST: no secrets. */
    public Map<String, Object> describe() {
        Map<String, Object> m = new HashMap<>();
        m.put("enabled", enabled);
        m.put("protocol", enabled ? protocol : "PLAINTEXT");
        m.put("mechanism", enabled && protocol.startsWith("SASL") ? mechanism : null);
        m.put("username", enabled ? username : null);
        m.put("truststore", truststoreLocation);
        m.put("mTLS", keystoreLocation != null);
        return m;
    }

    /** Records print every component — never let a password reach a log line. */
    @Override
    public String toString() {
        return "KafkaSecurityProperties" + describe();
    }
}

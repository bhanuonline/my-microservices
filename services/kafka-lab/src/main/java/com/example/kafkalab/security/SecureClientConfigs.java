package com.example.kafkalab.security;

import java.util.HashMap;
import java.util.Map;

import org.apache.kafka.clients.CommonClientConfigs;
import org.apache.kafka.common.config.SaslConfigs;
import org.apache.kafka.common.config.SslConfigs;

/**
 * Builds the client-side security settings. The SAME map works for producer, consumer, admin and
 * Kafka Streams — security settings are common client configs.
 *
 * <pre>
 * security.protocol   PLAINTEXT | SSL | SASL_PLAINTEXT | SASL_SSL
 *                     (who are you? SASL. Is the wire encrypted? SSL/TLS. SSL alone + client cert = mTLS auth.)
 * sasl.mechanism      PLAIN | SCRAM-SHA-256 | SCRAM-SHA-512 | OAUTHBEARER | GSSAPI (Kerberos)
 * sasl.jaas.config    the login module + credentials (inline — no JAAS file needed since Kafka 0.10.2)
 * ssl.truststore.*    which CA to trust for the BROKER's certificate (encryption + server identity)
 * ssl.keystore.*      the CLIENT's own certificate (only for mTLS)
 * </pre>
 */
public final class SecureClientConfigs {

    private SecureClientConfigs() {
    }

    public static Map<String, Object> sasl(String protocol, String mechanism, String username, String password) {
        Map<String, Object> cfg = new HashMap<>();
        cfg.put(CommonClientConfigs.SECURITY_PROTOCOL_CONFIG, protocol);
        cfg.put(SaslConfigs.SASL_MECHANISM, mechanism);
        cfg.put(SaslConfigs.SASL_JAAS_CONFIG, jaas(mechanism, username, password));
        // kafka-clients 3.6 SASL is broken on JDK 23+ (Subject.getSubject) — see the handler's javadoc
        cfg.put(SaslConfigs.SASL_CLIENT_CALLBACK_HANDLER_CLASS, JdkCompatibleSaslClientCallbackHandler.class.getName());
        return cfg;
    }

    /**
     * PLAIN: username/password checked against the broker's config (or a callback) — only safe over TLS,
     * the password crosses the wire. SCRAM: salted challenge-response, password never sent, credentials
     * stored in the cluster metadata (manageable at runtime via Admin API / kafka-configs).
     */
    static String jaas(String mechanism, String username, String password) {
        String module = mechanism.startsWith("SCRAM")
                ? "org.apache.kafka.common.security.scram.ScramLoginModule"
                : "org.apache.kafka.common.security.plain.PlainLoginModule";
        return module + " required username=\"" + escape(username) + "\" password=\"" + escape(password) + "\";";
    }

    public static Map<String, Object> ssl(String truststoreLocation, String truststorePassword,
                                          String keystoreLocation, String keystorePassword, String keyPassword) {
        Map<String, Object> cfg = new HashMap<>();
        if (truststoreLocation != null) {
            cfg.put(SslConfigs.SSL_TRUSTSTORE_LOCATION_CONFIG, truststoreLocation);
            cfg.put(SslConfigs.SSL_TRUSTSTORE_PASSWORD_CONFIG, truststorePassword);
            cfg.put(SslConfigs.SSL_TRUSTSTORE_TYPE_CONFIG, "PKCS12");
        }
        if (keystoreLocation != null) {                       // mTLS: client presents its own certificate
            cfg.put(SslConfigs.SSL_KEYSTORE_LOCATION_CONFIG, keystoreLocation);
            cfg.put(SslConfigs.SSL_KEYSTORE_PASSWORD_CONFIG, keystorePassword);
            cfg.put(SslConfigs.SSL_KEY_PASSWORD_CONFIG, keyPassword != null ? keyPassword : keystorePassword);
            cfg.put(SslConfigs.SSL_KEYSTORE_TYPE_CONFIG, "PKCS12");
        }
        // Default "https" = verify the broker hostname against its certificate SAN. Never set it to "" in
        // production: that allows man-in-the-middle with any cert signed by the trusted CA.
        cfg.put(SslConfigs.SSL_ENDPOINT_IDENTIFICATION_ALGORITHM_CONFIG, "https");
        return cfg;
    }

    private static String escape(String s) {
        return s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}

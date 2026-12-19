package com.example.kafkalab.security;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;

import javax.security.auth.Subject;
import javax.security.auth.callback.Callback;
import javax.security.auth.callback.NameCallback;
import javax.security.auth.callback.PasswordCallback;
import javax.security.auth.callback.UnsupportedCallbackException;
import javax.security.auth.login.AppConfigurationEntry;
import javax.security.sasl.AuthorizeCallback;
import javax.security.sasl.RealmCallback;

import org.apache.kafka.common.config.SaslConfigs;
import org.apache.kafka.common.security.auth.AuthenticateCallbackHandler;
import org.apache.kafka.common.security.auth.SaslExtensions;
import org.apache.kafka.common.security.auth.SaslExtensionsCallback;
import org.apache.kafka.common.security.scram.ScramExtensionsCallback;
import org.apache.kafka.common.security.scram.internals.ScramMechanism;

/**
 * Drop-in replacement for Kafka's {@code SaslClientCallbackHandler} (PLAIN / SCRAM) that also works on
 * JDK 23+ — set via {@code sasl.client.callback.handler.class}.
 *
 * <p><b>Why it exists (found in this phase):</b> kafka-clients ≤ 3.8 read the login Subject with
 * {@code Subject.getSubject(AccessController.getContext())}. Since JDK 23 that throws
 * {@code UnsupportedOperationException: getSubject is not supported} (Security Manager removal, JEP 411/486),
 * so EVERY SASL connection fails with "Failed to configure SaslClientAuthenticator". On JDK 23 the escape hatch
 * was {@code -Djava.security.manager=allow}; JDK 24+ refuses to start with it. The real fix is
 * kafka-clients 3.9.1+/4.x (uses {@code Subject.current()}); this project is pinned to Kafka 3.6 by the
 * Spring Boot 3.2 BOM, so this handler does the same thing: {@code Subject.current()} (JDK 18+) via
 * reflection, falling back to {@code getSubject} on JDK 17.
 *
 * <p>Logic otherwise identical to Kafka 3.6's handler.
 */
public class JdkCompatibleSaslClientCallbackHandler implements AuthenticateCallbackHandler {

    private static final Method SUBJECT_CURRENT = findSubjectCurrent();

    private String mechanism;

    @Override
    public void configure(Map<String, ?> configs, String saslMechanism, List<AppConfigurationEntry> jaasConfigEntries) {
        this.mechanism = saslMechanism;
    }

    @Override
    public void handle(Callback[] callbacks) throws UnsupportedCallbackException {
        Subject subject = currentSubject();
        for (Callback callback : callbacks) {
            if (callback instanceof NameCallback nc) {
                if (subject != null && !subject.getPublicCredentials(String.class).isEmpty()) {
                    nc.setName(subject.getPublicCredentials(String.class).iterator().next());
                } else {
                    nc.setName(nc.getDefaultName());
                }
            } else if (callback instanceof PasswordCallback pc) {
                if (subject != null && !subject.getPrivateCredentials(String.class).isEmpty()) {
                    pc.setPassword(subject.getPrivateCredentials(String.class).iterator().next().toCharArray());
                } else {
                    throw new UnsupportedCallbackException(callback, "Could not login: no password in the login Subject");
                }
            } else if (callback instanceof RealmCallback rc) {
                rc.setText(rc.getDefaultText());
            } else if (callback instanceof AuthorizeCallback ac) {
                String authId = ac.getAuthenticationID();
                String authzId = ac.getAuthorizationID();
                ac.setAuthorized(authId.equals(authzId));
                if (ac.isAuthorized()) {
                    ac.setAuthorizedID(authzId);
                }
            } else if (callback instanceof ScramExtensionsCallback sec) {
                if (ScramMechanism.isScram(mechanism) && subject != null && !subject.getPublicCredentials(Map.class).isEmpty()) {
                    @SuppressWarnings("unchecked")
                    Map<String, String> extensions = (Map<String, String>) subject.getPublicCredentials(Map.class).iterator().next();
                    sec.extensions(extensions);
                }
            } else if (callback instanceof SaslExtensionsCallback sec) {
                if (!SaslConfigs.GSSAPI_MECHANISM.equals(mechanism) && subject != null
                        && !subject.getPublicCredentials(SaslExtensions.class).isEmpty()) {
                    sec.extensions(subject.getPublicCredentials(SaslExtensions.class).iterator().next());
                }
            } else {
                throw new UnsupportedCallbackException(callback, "Unrecognized SASL ClientCallback");
            }
        }
    }

    @Override
    public void close() {
    }

    @SuppressWarnings("removal")
    static Subject currentSubject() {
        if (SUBJECT_CURRENT != null) {
            try {
                return (Subject) SUBJECT_CURRENT.invoke(null);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("Subject.current() failed", e);
            }
        }
        return Subject.getSubject(java.security.AccessController.getContext());   // JDK 17
    }

    private static Method findSubjectCurrent() {
        try {
            return Subject.class.getMethod("current");
        } catch (NoSuchMethodException e) {
            return null;
        }
    }
}

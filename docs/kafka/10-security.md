# Phase 10: Security (SASL, TLS, ACLs)

Code: `services/kafka-lab/src/main/java/com/example/kafkalab/security/`

| File | What it shows |
|------|---------------|
| `KafkaSecurityProperties.java` | `kafka-lab.security.*`: off by default; profile `secure` turns it on. `toString` and `describe()` never contain secrets |
| `SecureClientConfigs.java` | Client settings for SASL (PLAIN/SCRAM JAAS) and TLS (truststore, keystore for mTLS, hostname verification) |
| `KafkaSecurityPostProcessor.java` | Applies those settings to **every** producer and consumer factory (beans and inline ones). KafkaAdmin, Streams and the raw benchmark producer add them explicitly |
| `JdkCompatibleSaslClientCallbackHandler.java` | Workaround that makes **SASL work on JDK 23+** with kafka-clients 3.6 (see §6) |
| `AclAdminService.java` | ACLs (producer, consumer, transactional, deny, list, revoke) and SCRAM users through the Admin API |
| `SecurityController.java` | `/kafka/security/**`, including `/probe`: connect as another user and see the auth result |

Infrastructure (repo root):

| File | |
|---|---|
| `kafka-secure-compose.yml` | KRaft broker on `localhost:9094`: SASL_PLAINTEXT (PLAIN + SCRAM-SHA-512), `StandardAuthorizer`, `allow.everyone.if.no.acl.found=false`; Kafka UI as admin on `:8086` |
| `kafka-secure/init-acls.sh` | Creates the SCRAM user `kafka-lab` and its **least-privilege** prefixed ACLs |
| `kafka-secure/admin.properties` | CLI client config for the super user |
| `kafka-secure/gen-certs.sh` | Lab PKI with keytool: CA, broker certificate (SANs), client certificate (mTLS), truststore. Output in `kafka-secure/certs/` (gitignored) |
| `services/kafka-lab/src/main/resources/application-secure.yml` | Profile `secure`: bootstrap `localhost:9094`, SCRAM user `kafka-lab` |

Tests: no Docker needed, real secured brokers in the JVM.

| Test | Broker | Scenarios |
|---|---|---|
| `SecurityIntegrationTest` (7) | KRaft, SASL_PLAINTEXT, PLAIN + SCRAM, StandardAuthorizer | wrong password or unknown user → `SaslAuthenticationException`; SCRAM user created, used and deleted at runtime; no ACL → `TopicAuthorizationException`, super user OK; producer ACL; consumer needs topic **and** group ACL (`GroupAuthorizationException`); prefixed ACL; DENY wins over ALLOW; list and revoke |
| `TlsIntegrationTest` (3) | KRaft, SSL with `ssl.client.auth=required`, certificates from `gen-certs.sh` | client certificate → principal `User:kafka-lab` via `ssl.principal.mapping.rules`, ACL applies; no client certificate → rejected; untrusted broker CA → rejected |
| `KafkaSecurityConfigTest` (5) | none | JAAS strings, escaping, SASL_SSL settings, secrets masked, the post-processor adds settings to factories |
| `SecurityEndpointsTest` (3) | default embedded (no authorizer) | `/config` without secrets; ACL calls → 409 "no authorizer"; probe fails authentication |

At the end of Phase 10 the whole suite had 84 tests, and they passed on 2 runs in a row (current total: [12-cheatsheet.md](12-cheatsheet.md#test-suite)).

---

## 1. The three layers

| Layer | Question | Kafka feature |
|---|---|---|
| **Encryption** | Can anyone on the network read it? | TLS (`SSL`, `SASL_SSL`) |
| **Authentication** | Who are you? | SASL (PLAIN, SCRAM, OAUTHBEARER, GSSAPI/Kerberos) **or** mTLS client certificates |
| **Authorization** | What are you allowed to do? | ACLs (`StandardAuthorizer` in KRaft, `AclAuthorizer` with ZooKeeper), or RBAC in Confluent |

`security.protocol` combines the first two: `PLAINTEXT` (none), `SSL` (TLS, optionally with mTLS identity), `SASL_PLAINTEXT` (identity without encryption, so lab only), `SASL_SSL` (the usual production choice).

Each **listener** has its own protocol. A typical setup is internal SASL_SSL, external SASL_SSL with a different mechanism, and the controller on its own listener. Clients only ever connect to the *advertised* listener.

## 2. Authentication mechanisms

| Mechanism | Credentials live in | Password on the wire? | Change at runtime | Use |
|---|---|---|---|---|
| **PLAIN** | Broker JAAS config (`user_x="pw"`) or a custom callback | **Yes**, so only use it with TLS | No (restart), unless a custom callback | Simple setups; Confluent Cloud API keys |
| **SCRAM-SHA-256/512** | Cluster metadata (salted hash) | No (challenge-response) | **Yes**: `kafka-configs --entity-type users` / `Admin.alterUserScramCredentials` | Self-managed clusters |
| **OAUTHBEARER** | An external identity provider (JWT) | Token | IdP | Enterprise SSO, short-lived tokens |
| **GSSAPI** (Kerberos) | KDC / Active Directory | Ticket | KDC | Hadoop / AD environments |
| **mTLS** | Client certificate signed by a trusted CA | No | Issue or revoke certificates | Service-to-service, zero-trust |

Client side for all SASL mechanisms (what `SecureClientConfigs.sasl` builds):

```properties
security.protocol=SASL_SSL
sasl.mechanism=SCRAM-SHA-512
sasl.jaas.config=org.apache.kafka.common.security.scram.ScramLoginModule required username="kafka-lab" password="…";
ssl.truststore.location=/certs/truststore.p12       # trust the broker's CA
ssl.truststore.password=…
```

The **principal** used in ACLs is `User:<sasl username>`. With mTLS it's `User:<certificate DN>`, which `ssl.principal.mapping.rules` can shorten. Tested: `RULE:^CN=(.*?)$/$1/` turns `CN=kafka-lab` into `User:kafka-lab`.

## 3. ACLs

```
principal  User:alice
permission ALLOW | DENY
operation  READ WRITE CREATE DELETE ALTER DESCRIBE DESCRIBE_CONFIGS ALTER_CONFIGS IDEMPOTENT_WRITE ALL
resource   TOPIC | GROUP | TRANSACTIONAL_ID | CLUSTER | DELEGATION_TOKEN
pattern    LITERAL ("orders" or "*") | PREFIXED ("lab.team-a.")
host       "*" or an IP
```

**Evaluation**: a matching DENY → denied (**DENY wins**, tested). Otherwise a matching ALLOW → allowed. Otherwise denied, unless `allow.everyone.if.no.acl.found=true`. **Super users** (`super.users`) skip ACLs entirely; tested: admin writes with no ACLs.

What each kind of client needs:

| Client | ACLs |
|---|---|
| Producer | TOPIC: WRITE, DESCRIBE. Idempotent producers no longer need CLUSTER IDEMPOTENT_WRITE since Kafka 3.0 (WRITE on any topic implies it) |
| Transactional producer | + TRANSACTIONAL_ID: WRITE, DESCRIBE |
| Consumer | TOPIC: READ, DESCRIBE **and** GROUP: READ. Tested: topic READ alone gives `GroupAuthorizationException` |
| Kafka Streams | Its topics + CREATE/ALL on `<application.id>-*` internal topics + GROUP `<application.id>` (+ TRANSACTIONAL_ID with EOS) |
| Topic creation | TOPIC: CREATE (or CLUSTER: CREATE) |
| Admin tools | CLUSTER: DESCRIBE / ALTER / DESCRIBE_CONFIGS … |

**Prefixed ACLs** follow naming conventions. One ACL on `lab.team-a.` covers every topic of that team (tested). This is the main reason topic naming conventions matter.

The lab's application user gets (`kafka-secure/init-acls.sh`):

```
TOPIC  lab.*, kafka-lab*        ALL     (own topics + Streams internal topics)
GROUP  lab-*, kafka-lab*        ALL
TRANSACTIONAL_ID kafka-lab*     ALL     (Phase 6, Streams EOS)
CLUSTER  DESCRIBE, DESCRIBE_CONFIGS, ALTER   ← ALTER only because Phase 10 manages ACLs/users (lab compromise)
```

In production, manage ACLs as code (GitOps): Strimzi `KafkaUser`, Terraform providers, JulieOps, or Confluent for Kubernetes. Applications should never grant themselves rights.

## 4. Configuring the Spring app

* With Spring Boot's **auto-configured** factories, setting `spring.kafka.security.protocol` and `spring.kafka.properties.sasl.mechanism` / `sasl.jaas.config` / `ssl.*` reaches every client.
* This lab builds every factory by hand (to show each setting), so `KafkaSecurityPostProcessor` calls `updateConfigs(...)` on all of them. Raw clients that copy `stringConsumerFactory`'s config inherit the settings automatically. `KafkaAdmin`, Kafka Streams and the benchmark producer add them explicitly.
* The post-processor binds `kafka-lab.security` with `Binder` instead of injecting the `@ConfigurationProperties` bean. A BeanPostProcessor is created before the binding post-processor is fully in place, so an injected properties bean could be created **unbound**, with every field null.
* **Secrets**: the password comes from `${KAFKA_LAB_PASSWORD}`; in production use a secret store (Vault, Kubernetes Secret, AWS Secrets Manager). The properties record overrides `toString()`, because records print every component, including the password. `GET /kafka/security/config` returns only non-secret fields (tested).

## 5. TLS

```bash
kafka-secure/gen-certs.sh                       # → kafka-secure/certs/{ca,broker.keystore,client.keystore,truststore}.p12
```

* **Truststore** = which CAs I trust. Clients need the broker's CA; brokers need the clients' CA for mTLS.
* **Keystore** = my own key and certificate. Every broker has one; clients only need one for mTLS.
* **Hostname verification**: `ssl.endpoint.identification.algorithm=https` (the default) checks the broker's certificate **SAN** against the host the client connected to. `gen-certs.sh` adds `localhost`, `my-kafka-secure` and `127.0.0.1`. Never turn it off (`""`) in production: any certificate from the trusted CA would then be accepted, which allows man-in-the-middle attacks.
* `ssl.client.auth=required` on a listener = **mTLS**: the client certificate is the identity (tested). `requested` = optional.
* Costs: CPU for encryption, and **no zero-copy** (`sendfile`), because data must be encrypted in user space. Measure with Phase 2's benchmark.
* Certificate rotation: brokers can reload keystores dynamically (`kafka-configs --alter` on `listener.name.x.ssl.keystore.location`). Clients pick up new keystores on reconnect.

Adding TLS to `kafka-secure-compose.yml` (not enabled by default, so the compose file works without certs): mount `kafka-secure/certs` to `/etc/kafka/secrets`, change `EXTERNAL` to `SASL_SSL`, and add `KAFKA_LISTENER_NAME_EXTERNAL_SSL_KEYSTORE_LOCATION`, `…_KEYSTORE_PASSWORD`, `…_KEY_PASSWORD`, `…_TRUSTSTORE_LOCATION`, `…_TRUSTSTORE_PASSWORD`. Then set `protocol: SASL_SSL` and `truststore-location` in `application-secure.yml`. The broker side of this is what `TlsIntegrationTest` configures, with listener-prefixed `ssl.*` settings.

## 6. Problem found: SASL is broken on JDK 23+ with kafka-clients ≤ 3.8

The first test run failed every SASL connection:

```
SaslAuthenticationException: Failed to configure SaslClientAuthenticator
Caused by: UnsupportedOperationException: getSubject is not supported
    at javax.security.auth.Subject.getSubject(Subject.java:277)
    at org.apache.kafka.common.security.authenticator.SaslClientCallbackHandler.handle(...)
```

* Kafka 3.6's client callback handler calls `Subject.getSubject(AccessController.getContext())`. With the Security Manager removed (JEP 411/486), JDK 23+ throws instead. Maven here runs on **JDK 27**, so the app's `secure` profile is affected too, not just the tests.
* The JDK 23 workaround `-Djava.security.manager=allow` no longer starts on JDK 24+ ("Enabling a Security Manager is not supported").
* The proper fix is **kafka-clients 3.9.1+ / 4.x**, which use `Subject.current()`. This project is pinned to Kafka 3.6 by the Spring Boot 3.2 BOM.
* **Lab fix**: `JdkCompatibleSaslClientCallbackHandler` is the same logic as Kafka's handler, but uses `Subject.current()` (JDK 18+) with a fallback to `getSubject` on JDK 17. `SecureClientConfigs` registers it through `sasl.client.callback.handler.class`. When the Kafka version is upgraded, delete the handler.
* Lesson: a JDK upgrade can break *authentication only*. PLAINTEXT tests stay green, so run at least one SASL test in CI on the target JDK.

## 7. Embedded secured broker (how the tests do it)

Spring's `EmbeddedKafkaKraftBroker` can't do SASL or SSL: Kafka's `KafkaClusterTestKit` **overwrites** `listener.security.protocol.map` with `EXTERNAL:PLAINTEXT` after applying shared properties. Only per-node `propertyOverrides()` are applied after that. So the security tests build the test kit directly:

```java
TestKitNodes nodes = new TestKitNodes.Builder().setCombined(true).setNumBrokerNodes(1).setNumControllerNodes(1).build();
nodes.brokerNodes().get(0).propertyOverrides().put("listener.security.protocol.map", "EXTERNAL:SASL_PLAINTEXT,CONTROLLER:PLAINTEXT");
KafkaClusterTestKit.Builder b = new KafkaClusterTestKit.Builder(nodes);
props.forEach(b::setConfigProp);           // sasl.enabled.mechanisms, listener.name.external.*.sasl.jaas.config, authorizer, super.users …
```

`User:ANONYMOUS` must be a super user, because the broker talks to the controller over the PLAINTEXT controller listener, and the authorizer also governs those requests.

---

## Running it

```bash
docker compose -f kafka-secure-compose.yml up -d            # broker :9094, init job, Kafka UI :8086
docker logs my-kafka-secure-init                            # SCRAM user + ACLs
cd services/kafka-lab && mvn spring-boot:run -Dspring-boot.run.profiles=secure

S=http://localhost:8120/kafka/security
curl $S/config
curl "$S/acls?principal=User:kafka-lab"
# alice exists (PLAIN) but has no ACLs:
curl -X POST -H 'Content-Type: application/json' $S/probe \
     -d '{"username":"alice","password":"alice-secret","mechanism":"PLAIN","topic":"lab.basic.messages"}'
#   → authentication OK, produce TopicAuthorizationException
curl -X POST -H 'Content-Type: application/json' $S/acls/producer -d '{"principal":"User:alice","topic":"lab.basic.messages"}'
#   → probe again: produce OK
curl -X POST -H 'Content-Type: application/json' $S/probe \
     -d '{"username":"alice","password":"WRONG","mechanism":"PLAIN"}'          # → SaslAuthenticationException
curl -X PUT -H 'Content-Type: application/json' $S/users/carol -d '{"password":"carol-secret","mechanism":"SCRAM-SHA-512"}'
curl $S/users
curl -X POST -H 'Content-Type: application/json' $S/acls/deny \
     -d '{"principal":"User:alice","resourceType":"TOPIC","name":"lab.basic.messages","operation":"WRITE"}'   # deny wins
curl -X DELETE "$S/acls?principal=User:alice"

# CLI equivalents: reuse the init service (it has the network + /scripts/admin.properties mounted)
docker compose -f kafka-secure-compose.yml run --rm --entrypoint kafka-acls kafka-secure-init \
  --bootstrap-server my-kafka-secure:29094 --command-config /scripts/admin.properties --list
```

Against the default `kafka-compose.yml` broker, the ACL endpoints return **409** "no authorizer configured" (`SecurityDisabledException`), and `/config` shows `PLAINTEXT`.

**Not verified here:** Docker isn't running, so `kafka-secure-compose.yml`, `init-acls.sh` and the `secure` profile end to end haven't run yet. The broker settings and ACL logic they rely on are the ones the in-JVM tests use.

---

## Interview answers

**Q: How do you secure a Kafka cluster?**
Three layers. Encryption with TLS on every listener (`SASL_SSL`). Authentication with SASL/SCRAM or OAUTHBEARER, or mTLS for services. Authorization with ACLs and `allow.everyone.if.no.acl.found=false`, least privilege, and prefixed ACLs that follow topic naming conventions. Add a separate controller listener, broker-to-broker security, encryption at rest (disk), secrets in a vault, ACLs managed as code, and audit logs.

**Q: SASL/PLAIN vs SCRAM vs mTLS?**
PLAIN sends the password, so only use it inside TLS, and users are static unless you plug in a callback. SCRAM uses challenge-response with salted hashes stored in the cluster, and users can be managed at runtime. mTLS uses the certificate as the identity: strong, with no passwords, but it needs certificate issuing and rotation. OAUTHBEARER integrates an identity provider and gives short-lived tokens.

**Q: What ACLs does a consumer need?**
READ (and DESCRIBE) on the topic, and READ on the consumer group. Without the group ACL it fails with `GroupAuthorizationException`, even though it may read the topic. Transactional producers also need WRITE on their `transactional.id`. Kafka Streams needs rights on its internal `<application.id>-*` topics and its group.

**Q: How are ACLs evaluated?**
DENY beats ALLOW. Without a matching ALLOW the request is denied, unless `allow.everyone.if.no.acl.found=true`. Super users bypass everything. Resources can be LITERAL or PREFIXED, with `*` as a wildcard name.

**Q: What does hostname verification do and why keep it?**
The client checks that the broker certificate's SAN matches the host it connected to. Without it, anyone holding any certificate from the trusted CA can pretend to be the broker (man-in-the-middle). Put every advertised hostname in the SAN.

**Q: Something that broke unexpectedly?**
Upgrading the JDK to 23+ broke every SASL connection of kafka-clients ≤ 3.8 (`Subject.getSubject` throws), while PLAINTEXT tests stayed green. The fix: upgrade the clients, or as a stop-gap a custom `sasl.client.callback.handler.class` that uses `Subject.current()`. Lesson: test the security path on the target JDK.

## Rapid fire

| Q | A |
|---|---|
| Protocol for production | `SASL_SSL` (or `SSL` with mTLS) |
| Mechanism with the password on the wire | PLAIN |
| Where SCRAM credentials live | Cluster metadata (KRaft) / ZooKeeper |
| Manage SCRAM users | `kafka-configs --entity-type users` / `Admin.alterUserScramCredentials` |
| JAAS without a file | `sasl.jaas.config` (client) / `listener.name.<l>.<mech>.sasl.jaas.config` (broker) |
| KRaft authorizer class | `org.apache.kafka.metadata.authorizer.StandardAuthorizer` |
| Default when no ACL matches | Deny (with `allow.everyone.if.no.acl.found=false`) |
| DENY vs ALLOW | DENY wins |
| Skip all ACLs | `super.users` |
| Consumer group ACL | GROUP READ |
| Transactional producer extra ACL | TRANSACTIONAL_ID WRITE |
| Idempotent producer cluster ACL since 3.0 | Not needed (WRITE on a topic implies it) |
| One ACL for many topics | PREFIXED pattern |
| mTLS listener setting | `ssl.client.auth=required` |
| mTLS principal | `User:<DN>`, shortened by `ssl.principal.mapping.rules` |
| Hostname verification setting | `ssl.endpoint.identification.algorithm=https` (default) |
| Why TLS costs more on brokers | No zero-copy `sendfile` + encryption CPU |
| Authn failure exception | `SaslAuthenticationException` / `SslAuthenticationException` |
| Authz failure exceptions | `TopicAuthorizationException`, `GroupAuthorizationException`, `ClusterAuthorizationException`, `TransactionalIdAuthorizationException` |
| ACL API on a broker without authorizer | `SecurityDisabledException` |

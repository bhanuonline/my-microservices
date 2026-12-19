#!/usr/bin/env bash
# Creates the kafka-lab application user (SCRAM-SHA-512) and its LEAST-PRIVILEGE ACLs.
# Runs inside the cp-kafka image (kafka-secure-compose.yml → kafka-secure-init). Idempotent.
set -euo pipefail

B=my-kafka-secure:29094
CFG=/scripts/admin.properties
APP_USER=kafka-lab
APP_PASSWORD="${KAFKA_LAB_PASSWORD:-kafka-lab-secret}"

echo "waiting for the broker ..."
until kafka-broker-api-versions --bootstrap-server "$B" --command-config "$CFG" >/dev/null 2>&1; do sleep 2; done

echo "SCRAM credentials for $APP_USER"
kafka-configs --bootstrap-server "$B" --command-config "$CFG" --alter \
  --entity-type users --entity-name "$APP_USER" \
  --add-config "SCRAM-SHA-512=[iterations=8192,password=${APP_PASSWORD}]"

acl() { kafka-acls --bootstrap-server "$B" --command-config "$CFG" --add --allow-principal "User:$APP_USER" "$@" >/dev/null; }

echo "ACLs for User:$APP_USER"
# Topics: everything the lab owns (lab.*) + Kafka Streams internal topics (<application.id>-*)
acl --operation All --topic lab.          --resource-pattern-type prefixed
acl --operation All --topic kafka-lab     --resource-pattern-type prefixed
# Consumer groups: lab-* listeners, kafka-lab-* (basic, producer, streams app id, reply containers)
acl --operation All --group lab-          --resource-pattern-type prefixed
acl --operation All --group kafka-lab     --resource-pattern-type prefixed
# Transactions (Phase 6 transactionIdPrefix kafka-lab-tx-, Streams EOS ids)
acl --operation All --transactional-id kafka-lab --resource-pattern-type prefixed
# Cluster: Describe (metadata, groups list, ACL list), DescribeConfigs (Phase 9 broker configs),
# Alter (Phase 10 creates ACLs + SCRAM users — a LAB compromise: a real app never manages security)
acl --operation Describe --operation DescribeConfigs --operation Alter --cluster

kafka-acls --bootstrap-server "$B" --command-config "$CFG" --list --principal "User:$APP_USER"
echo "done"

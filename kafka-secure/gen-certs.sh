#!/usr/bin/env bash
# kafka-lab Phase 10: a throw-away PKI for TLS experiments (keytool only — ships with every JDK).
#
#   ca.p12 / ca.crt              lab certificate authority
#   broker.keystore.p12          broker key + cert (SAN: localhost, my-kafka-secure, 127.0.0.1) signed by the CA
#   client.keystore.p12          client key + cert (CN=kafka-lab) for mutual TLS → principal "User:CN=kafka-lab"
#   truststore.p12               just the CA cert — clients AND brokers trust anything the CA signed
#
# Usage: kafka-secure/gen-certs.sh [out-dir]   (default kafka-secure/certs; password: $CERT_PASSWORD or changeit)
# LAB ONLY: self-signed CA, 1-year validity, password on the command line.
set -euo pipefail

OUT="${1:-$(dirname "$0")/certs}"
PASS="${CERT_PASSWORD:-changeit}"
KEYTOOL="${KEYTOOL:-keytool}"
DAYS=365

mkdir -p "$OUT"
cd "$OUT"
rm -f ./*.p12 ./*.crt ./*.csr

kt() { "$KEYTOOL" "$@" -storepass "$PASS" 2>/dev/null; }

echo "1/4 CA"
kt -genkeypair -alias ca -dname "CN=kafka-lab-ca" -keyalg RSA -keysize 2048 -validity $DAYS \
   -ext bc:c -keystore ca.p12 -storetype PKCS12
kt -exportcert -alias ca -keystore ca.p12 -rfc -file ca.crt

echo "2/4 broker certificate (SAN must contain every host name clients use → hostname verification)"
kt -genkeypair -alias broker -dname "CN=my-kafka-secure" -keyalg RSA -keysize 2048 -validity $DAYS \
   -keystore broker.keystore.p12 -storetype PKCS12
kt -certreq -alias broker -keystore broker.keystore.p12 -file broker.csr
kt -gencert -alias ca -keystore ca.p12 -infile broker.csr -outfile broker.crt -rfc -validity $DAYS \
   -ext "SAN=dns:localhost,dns:my-kafka-secure,ip:127.0.0.1" -ext "EKU=serverAuth,clientAuth"
kt -importcert -alias ca -file ca.crt -keystore broker.keystore.p12 -noprompt
kt -importcert -alias broker -file broker.crt -keystore broker.keystore.p12 -noprompt

echo "3/4 client certificate (mTLS)"
kt -genkeypair -alias client -dname "CN=kafka-lab" -keyalg RSA -keysize 2048 -validity $DAYS \
   -keystore client.keystore.p12 -storetype PKCS12
kt -certreq -alias client -keystore client.keystore.p12 -file client.csr
kt -gencert -alias ca -keystore ca.p12 -infile client.csr -outfile client.crt -rfc -validity $DAYS \
   -ext "EKU=clientAuth"
kt -importcert -alias ca -file ca.crt -keystore client.keystore.p12 -noprompt
kt -importcert -alias client -file client.crt -keystore client.keystore.p12 -noprompt

echo "4/4 truststore"
kt -importcert -alias ca -file ca.crt -keystore truststore.p12 -storetype PKCS12 -noprompt

rm -f ./*.csr
echo "done → $(pwd)"
ls -1 ./*.p12 ./*.crt

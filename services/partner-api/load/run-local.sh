#!/usr/bin/env bash
# Runs a k6 scenario against a locally started partner-api with real JWT validation.
#
#   ./run-local.sh smoke
#   ./run-local.sh smoke races ratelimit        # several scenarios, one service start
#   RATE=100 DURATION=5m ./run-local.sh load
#   GATEWAY=1 ./run-local.sh smoke races        # through partner-gateway (:8100) instead of direct
#
# Steps: build the jar (if missing) → mint a throw-away signing key + partner tokens → serve the
# JWKS on :8199 → start the service on :8110 with config/application-load.yml → run k6 →
# stop what it started. Needs Java 17+, Python 3 (JWKS server) and k6.
set -euo pipefail
cd "$(dirname "$0")"
SCENARIOS=("${@:-smoke}")
SERVICE_DIR=..
RUN=.run
# nimbus-jose-jwt is a dependency of the service, so any Maven build of it leaves a copy in ~/.m2.
NIMBUS="${NIMBUS_JAR:-$(ls "$HOME"/.m2/repository/com/nimbusds/nimbus-jose-jwt/*/nimbus-jose-jwt-*.jar 2>/dev/null | grep -v sources | sort -V | tail -1)}"
[[ -f "$NIMBUS" ]] || { echo "nimbus-jose-jwt jar not found: build the service once (mvn package) or set NIMBUS_JAR"; exit 1; }

JAR=$(ls "$SERVICE_DIR"/target/partner-api-*.jar 2>/dev/null | grep -v original | head -1 || true)
if [[ -z "$JAR" ]]; then
  (cd "$SERVICE_DIR" && mvn -q -DskipTests package)
  JAR=$(ls "$SERVICE_DIR"/target/partner-api-*.jar | grep -v original | head -1)
fi

java -cp "$NIMBUS" tools/MintTokens.java "$RUN" http://localhost:8199 "${TOKEN_TTL_MINUTES:-120}"
mkdir -p "$RUN/www/oauth2" && cp "$RUN/jwks.json" "$RUN/www/oauth2/jwks"

pids=()
cleanup() { for p in "${pids[@]}"; do kill "$p" 2>/dev/null || true; done; }
trap cleanup EXIT

python3 -m http.server 8199 --bind 127.0.0.1 --directory "$RUN/www" >"$RUN/jwks.log" 2>&1 &
pids+=($!)

AUTH_ISSUER=http://localhost:8199 AUTH_JWKS_URI=http://localhost:8199/oauth2/jwks \
  java ${JAVA_OPTS:--Xmx1g} -jar "$JAR" --spring.config.additional-location=config/application-load.yml \
  >"$RUN/app.log" 2>&1 &
pids+=($!)

TARGET=http://localhost:8110
if [[ "${GATEWAY:-0}" == "1" ]]; then
  GW_DIR=../../partner-gateway
  GW_JAR=$(ls "$GW_DIR"/target/partner-gateway-*.jar 2>/dev/null | grep -v original | head -1 || true)
  if [[ -z "$GW_JAR" ]]; then
    (cd "$GW_DIR" && mvn -q -DskipTests package)
    GW_JAR=$(ls "$GW_DIR"/target/partner-gateway-*.jar | grep -v original | head -1)
  fi
  AUTH_ISSUER=http://localhost:8199 AUTH_JWKS_URI=http://localhost:8199/oauth2/jwks BACKEND_URI=http://localhost:8110 \
    java ${GATEWAY_JAVA_OPTS:--Xmx512m} -jar "$GW_JAR" --spring.config.additional-location=config/gateway-load.yml \
    >"$RUN/gateway.log" 2>&1 &
  pids+=($!)
  TARGET=http://localhost:8100
fi

echo -n "waiting for $TARGET"
for _ in $(seq 1 60); do
  curl -fs http://localhost:8110/v2 >/dev/null 2>&1 && curl -fs "$TARGET/v2" >/dev/null 2>&1 && break
  echo -n .; sleep 1
done
echo
curl -fs "$TARGET/v2" >/dev/null || { echo "not reachable; see $RUN/app.log and $RUN/gateway.log"; exit 1; }

mkdir -p results
status=0
for scenario in "${SCENARIOS[@]}"; do
  echo "=== $scenario"
  k6 run -q -e BASE_URL="$TARGET" -e SCENARIO="$scenario" -e RATE="${RATE:-50}" -e DURATION="${DURATION:-2m}" partner-api.js || status=1
done
exit $status

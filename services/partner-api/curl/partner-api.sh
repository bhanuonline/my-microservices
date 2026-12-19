#!/usr/bin/env bash
# Partner API: end-to-end curl walkthrough.
#
# Every step prints the exact curl command it runs (token masked), then the status and the
# interesting headers / body, and checks the status code. Copy any printed command into a
# terminal, or into Postman (Import → Raw text).
#
# Usage:
#   ./partner-api.sh                 # all sections
#   ./partner-api.sh products orders # only these sections
#
# Sections: auth discovery products v2 imports orders reports webhooks ratelimit errors internal
#
# Settings (environment variables):
#   BASE          API base URL                     (default http://localhost:8110)
#   AUTH          auth-server URL                  (default http://localhost:8095)
#   CLIENT_ID     / CLIENT_SECRET                  (default partner-acme / acme-secret)
#   TOKEN         use this access token instead of calling the auth-server
#   WEBHOOK_URL   webhook target (public https, or http://127.0.0.1:… when the API runs with
#                 --partner-api.webhooks.allow-private-targets=true)
#
# Needs: curl, jq.
set -uo pipefail

BASE=${BASE:-http://localhost:8110}
AUTH=${AUTH:-http://localhost:8095}
CLIENT_ID=${CLIENT_ID:-partner-acme}
CLIENT_SECRET=${CLIENT_SECRET:-acme-secret}
SCOPE="products.read products.write orders.read orders.write reports.read webhooks.manage"
WEBHOOK_URL=${WEBHOOK_URL:-https://webhook.site/REPLACE-WITH-YOUR-ID}
ORDER_PRODUCT=${ORDER_PRODUCT:-0b6c1d3e-6f4a-4c43-9d8e-2a1f6f0b1a03}   # seeded ACME product
HERE="$(cd "$(dirname "$0")" && pwd)"
TMP="$(mktemp -d)"; trap 'rm -rf "$TMP"' EXIT
BODY="$TMP/body"; HDRS="$TMP/headers"
PASS=0; FAIL=0

for tool in curl jq; do command -v $tool >/dev/null || { echo "missing: $tool"; exit 1; }; done

# ---------------------------------------------------------------- helpers

bold() { printf '\n\033[1m%s\033[0m\n' "$*"; }
step() { printf '\n\033[36m▶ %s\033[0m\n' "$*"; }

# api METHOD PATH [extra curl args…]: bearer call; body in $BODY, headers in $HDRS, status in $STATUS.
api() { call "$1" "$2" -H "Authorization: Bearer $TOKEN" "${@:3}"; }

# call METHOD URL-or-PATH [extra curl args…]: no implicit auth.
call() {
  local method=$1 url=$2; shift 2
  [[ $url == /* ]] && url="$BASE$url"
  printf '  \033[2mcurl -X %s "%s"' "$method" "$url"
  local a
  for a in "$@"; do printf " %q" "${a//$TOKEN_SAFE/\$TOKEN}"; done   # bash 3.2-safe; token masked
  printf '\033[0m\n'
  STATUS=$(curl -s -X "$method" "$url" -D "$HDRS" -o "$BODY" -w '%{http_code}' "$@")
}

# expect CODE…: check the status against any of the given codes.
expect() {
  for c in "$@"; do
    if [[ $STATUS == "$c" ]]; then printf '  \033[32m✓ %s\033[0m\n' "$STATUS"; PASS=$((PASS + 1)); return 0; fi
  done
  printf '  \033[31m✗ got %s, expected %s\033[0m\n' "$STATUS" "$*"; FAIL=$((FAIL + 1))
  head -c 600 "$BODY"; echo
  return 1
}

hdr()  { grep -i "^$1:" "$HDRS" | head -1 | cut -d' ' -f2- | tr -d '\r'; }
show() { jq -C "${1:-.}" "$BODY" 2>/dev/null | head -${2:-25} || head -c 600 "$BODY"; }
uuid() { uuidgen 2>/dev/null | tr 'A-Z' 'a-z' || cat /proc/sys/kernel/random/uuid; }
iso()  { date -u -r "$1" +%Y-%m-%dT%H:%M:%SZ 2>/dev/null || date -u -d "@$1" +%Y-%m-%dT%H:%M:%SZ; }
NOW=$(date +%s); FROM=$(iso $((NOW - 86400))); TO=$(iso $((NOW + 60)))

want() { [[ $# -eq 0 ]] && return 0; for s in "${SECTIONS[@]}"; do [[ $s == "$1" ]] && return 0; done; return 1; }
SECTIONS=("$@")
section() { if [[ ${#SECTIONS[@]} -eq 0 ]]; then return 0; fi; want "$1"; }

# ---------------------------------------------------------------- 0. auth

TOKEN=${TOKEN:-}
TOKEN_SAFE="__no_token__"
if [[ -z $TOKEN ]]; then
  bold "0. Auth: OAuth2 client credentials"
  step "Get an access token"
  call POST "$AUTH/oauth2/token" -u "$CLIENT_ID:$CLIENT_SECRET" -d grant_type=client_credentials --data-urlencode "scope=$SCOPE"
  expect 200 || { echo "Auth-server not reachable? Set TOKEN=… to skip this step."; exit 1; }
  TOKEN=$(jq -r .access_token "$BODY"); show '{token_type, expires_in, scope}'
fi
TOKEN_SAFE=$TOKEN

# ---------------------------------------------------------------- 1. discovery

if section discovery; then
  bold "1. Discovery & health (no token)"
  step "API root";        call GET /v1;                       expect 200 && show '.links' 12
  step "Liveness probe";  call GET /actuator/health/liveness; expect 200 && show
fi

# ---------------------------------------------------------------- 2. products

if section products; then
  bold "2. Products"
  step "Search: filter + sort + page + sparse fields"
  api GET "/v1/products?status=ACTIVE&sort=-price,name&size=3&fields=name,price"
  expect 200 && show '{page, names: [.data[].name]}'

  step "Create → 201 + Location + ETag"
  SKU="CURL-$NOW"
  api POST /v1/products -H "Content-Type: application/json" -H "X-Request-Id: curl-demo-$NOW" \
      -d "{\"sku\":\"$SKU\",\"name\":\"Curl Laptop\",\"category\":\"ELECTRONICS\",\"price\":{\"amount\":\"54999.00\",\"currency\":\"INR\"},\"stockQuantity\":25,\"status\":\"ACTIVE\"}"
  expect 201; PRODUCT=$(jq -r .id "$BODY"); ETAG=$(hdr ETag)
  echo "  Location: $(hdr Location)   ETag: $ETAG"

  step "Conditional GET with If-None-Match → 304"
  api GET "/v1/products/$PRODUCT" -H "If-None-Match: $ETAG"; expect 304

  step "Merge patch with If-Match → 200, new ETag"
  api PATCH "/v1/products/$PRODUCT" -H "Content-Type: application/merge-patch+json" -H "If-Match: $ETAG" \
      -d '{"price":{"amount":"49999.00"},"stockQuantity":30}'
  OLD_ETAG=$ETAG; ETAG=$(hdr ETag)
  expect 200 && { show '{price, stockQuantity}'; echo "  ETag: $OLD_ETAG → $ETAG"; }

  step "Same patch with the old ETag → 412"
  api PATCH "/v1/products/$PRODUCT" -H "Content-Type: application/merge-patch+json" -H "If-Match: $OLD_ETAG" -d '{"stockQuantity":1}'
  expect 412 && show '{errorCode, detail}'

  step "No If-Match → 428"
  api PATCH "/v1/products/$PRODUCT" -H "Content-Type: application/merge-patch+json" -d '{"stockQuantity":1}'; expect 428

  step "Validation → 422 listing every field"
  api POST /v1/products -H "Content-Type: application/json" \
      -d '{"sku":"bad sku","name":"","category":"x","price":{"amount":"1.999","currency":"INR"},"stockQuantity":-1}'
  expect 422 && show '{errorCode, errors}' 30

  step "Unknown field (mass assignment) → 400"
  api POST /v1/products -H "Content-Type: application/json" \
      -d '{"id":"hack","sku":"X-1","name":"n","category":"TOOLS","price":{"amount":"1.00","currency":"INR"},"stockQuantity":1}'
  expect 400 && show '{errorCode, detail}'

  step "Soft delete → 204, then 404"
  api DELETE "/v1/products/$PRODUCT" -H "If-Match: $ETAG"; expect 204
  api GET "/v1/products/$PRODUCT"; expect 404
fi

# ---------------------------------------------------------------- 3. imports

if section v2; then
  bold "2b. Products v2 (money in minor units, cursor paging, PATCH only)"
  step "v1 products are deprecated: Deprecation / Sunset / Link headers"
  api GET "/v1/products?size=1"
  expect 200 && { echo "  Deprecation: $(hdr Deprecation)"; echo "  Sunset:      $(hdr Sunset)"; }

  step "Create in v2 → price as integer minor units"
  SKU2="CURL2-$NOW"
  api POST /v2/products -H "Content-Type: application/json" \
      -d "{\"sku\":\"$SKU2\",\"name\":\"Curl Tablet\",\"category\":\"ELECTRONICS\",\"price\":{\"amountMinor\":2999900,\"currency\":\"INR\"},\"stockQuantity\":12,\"status\":\"ACTIVE\"}"
  expect 201; P2=$(jq -r .id "$BODY"); E2=$(hdr ETag)
  show '{id, price}'

  step "Same product through v1: decimal string, same ETag"
  api GET "/v1/products/$P2"
  expect 200 && { show '{price}'; echo "  v1 ETag: $(hdr ETag)   v2 ETag: $E2"; }

  step "List v2 with a cursor (no page numbers, no totals)"
  api GET "/v2/products?limit=2"
  expect 200 && show '{page, ids: [.data[].id]}'
  NEXT=$(jq -r '.page.nextCursor // empty' "$BODY")
  if [[ -n "$NEXT" ]]; then
    step "Next page"
    api GET "/v2/products?limit=2&cursor=$NEXT"; expect 200 && show '{page, ids: [.data[].id]}'
  fi

  step "Merge patch in v2 terms: amountMinor only, currency kept"
  api PATCH "/v2/products/$P2" -H "Content-Type: application/merge-patch+json" -H "If-Match: $E2" -d '{"price":{"amountMinor":2799900}}'
  expect 200 && show '{price}'; E2=$(hdr ETag)

  step "The v1 money shape is unknown in v2 → 400 at price.amount"
  api PATCH "/v2/products/$P2" -H "Content-Type: application/merge-patch+json" -H "If-Match: $E2" -d '{"price":{"amount":"10.00"}}'
  expect 400 && show '{errorCode, errors}'

  step "No PUT in v2 → 405"
  api PUT "/v2/products/$P2" -H "Content-Type: application/json" -H "If-Match: $E2" -d '{}'; expect 405

  step "Delete in v2 → gone in v1 too"
  api DELETE "/v2/products/$P2" -H "If-Match: $E2"; expect 204
  api GET "/v1/products/$P2"; expect 404
fi

if section imports; then
  bold "3. Product import (async CSV)"
  step "Upload CSV → 202 + Location"
  api POST /v1/products/imports -F "file=@$HERE/../postman/products-import.csv;type=text/csv"
  expect 202; IMPORT=$(jq -r .id "$BODY"); echo "  Location: $(hdr Location)   Retry-After: $(hdr Retry-After)"
  step "Poll until finished"
  for _ in $(seq 20); do
    api GET "/v1/products/imports/$IMPORT" >/dev/null; [[ $(jq -r .status "$BODY") =~ SUCCEEDED|FAILED ]] && break; sleep 1
  done
  expect 200 && show '{status, result}' 30
fi

# ---------------------------------------------------------------- 4. orders

if section orders; then
  bold "4. Orders"
  KEY=$(uuid)
  ORDER_BODY="{\"externalReference\":\"PO-$NOW\",\"shippingAddress\":{\"recipient\":\"Asha Verma\",\"line1\":\"221B MG Road\",\"city\":\"Bengaluru\",\"postalCode\":\"560001\",\"country\":\"IN\"},\"items\":[{\"productId\":\"$ORDER_PRODUCT\",\"quantity\":1}]}"

  step "Place order with Idempotency-Key → 201"
  api POST /v1/orders -H "Content-Type: application/json" -H "Idempotency-Key: $KEY" -d "$ORDER_BODY"
  expect 201; ORDER=$(jq -r .id "$BODY"); show '{id, status, total}'

  step "Retry with the same key → replay (no second order)"
  api POST /v1/orders -H "Content-Type: application/json" -H "Idempotency-Key: $KEY" -d "$ORDER_BODY"
  expect 201; echo "  Idempotent-Replayed: $(hdr Idempotent-Replayed)   same id: $([[ $(jq -r .id "$BODY") == "$ORDER" ]] && echo yes || echo NO)"

  step "Same key, different body → 422"
  api POST /v1/orders -H "Content-Type: application/json" -H "Idempotency-Key: $KEY" -d "${ORDER_BODY/\"quantity\":1/\"quantity\":2}"
  expect 422 && show '{errorCode, detail}'

  step "List (cursor paging, newest first)"
  api GET "/v1/orders?limit=2"; expect 200 && show '{page, ids: [.data[].id]}'
  CURSOR=$(jq -r '.page.nextCursor // empty' "$BODY")
  if [[ -n $CURSOR ]]; then
    step "Next page"; api GET "/v1/orders?limit=2" -G --data-urlencode "cursor=$CURSOR"; expect 200 && show '[.data[].id]'
  fi

  step "Ship → SHIPPED"
  api POST "/v1/orders/$ORDER/ship" -H "Content-Type: application/json" -d '{"carrier":"BlueDart","trackingNumber":"BD123456789IN"}'
  expect 200 && show '.status'
  step "Cancel after shipping → 409"
  api POST "/v1/orders/$ORDER/cancel" -H "Content-Type: application/json" -d '{"reason":"Too late"}'; expect 409 && show '{errorCode, detail}'
  step "Deliver → DELIVERED"
  api POST "/v1/orders/$ORDER/deliver"; expect 200 && show '.status'

  step "Batch: one good, one impossible → 207"
  LINE="{\"shippingAddress\":{\"recipient\":\"A\",\"line1\":\"B\",\"city\":\"C\",\"postalCode\":\"560001\",\"country\":\"IN\"},\"items\":[{\"productId\":\"$ORDER_PRODUCT\",\"quantity\":QTY}]}"
  api POST /v1/orders/batch -H "Content-Type: application/json" -H "Idempotency-Key: $(uuid)" \
      -d "{\"orders\":[${LINE/QTY/1},${LINE/QTY/100000}]}"
  expect 207 && show '[.results[]? // .[]? | {status, errorCode: .error.errorCode}]' 20

  step "Streaming export (NDJSON)"
  api GET /v1/orders/export -G --data-urlencode "createdFrom=$FROM" --data-urlencode "createdTo=$TO" -H "Accept: application/x-ndjson"
  expect 200 && echo "  $(wc -l < "$BODY" | tr -d ' ') orders streamed"
fi

# ---------------------------------------------------------------- 5. reports

if section reports; then
  bold "5. Reports (async job + download)"
  step "Request → 202"
  api POST /v1/reports -H "Content-Type: application/json" -d "{\"createdFrom\":\"$FROM\",\"createdTo\":\"$TO\"}"
  expect 202; REPORT=$(jq -r .id "$BODY")
  step "Poll until SUCCEEDED"
  for _ in $(seq 20); do api GET "/v1/reports/$REPORT" >/dev/null; [[ $(jq -r .status "$BODY") == SUCCEEDED ]] && break; sleep 1; done
  expect 200 && show '{status, progress}'
  step "Download (Repr-Digest)"
  api GET "/v1/reports/$REPORT/file" -H "Accept: text/csv"
  expect 200 && { echo "  Repr-Digest: $(hdr Repr-Digest)"; head -3 "$BODY"; }
  step "Resume: first 64 bytes → 206"
  api GET "/v1/reports/$REPORT/file" -H "Accept: text/csv" -H "Range: bytes=0-63"
  expect 206 && echo "  Content-Range: $(hdr Content-Range)"
  step "Delete → 204"
  api DELETE "/v1/reports/$REPORT"; expect 204
fi

# ---------------------------------------------------------------- 6. webhooks

if section webhooks; then
  bold "6. Webhooks"
  step "Register → 201 (secret shown once)"
  api POST /v1/webhooks -H "Content-Type: application/json" \
      -d "{\"url\":\"$WEBHOOK_URL\",\"events\":[\"order.placed\",\"order.shipped\",\"job.completed\"],\"description\":\"curl demo\"}"
  if expect 201; then
    HOOK=$(jq -r .id "$BODY"); HOOK_ETAG=$(hdr ETag); show '{id, status, events, secret}'
    step "Ping → 202"
    api POST "/v1/webhooks/$HOOK/ping"; expect 202; DELIVERY=$(jq -r .id "$BODY")
    sleep 3
    step "Delivery log"
    api GET "/v1/webhooks/$HOOK/deliveries"; expect 200 && show '[.data[] | {eventType, status, attemptCount, lastStatusCode, lastError}]'
    step "Redeliver → 202"
    api POST "/v1/webhooks/$HOOK/deliveries/$DELIVERY/redeliver"; expect 202 409
    step "Rotate secret"
    api POST "/v1/webhooks/$HOOK/rotate-secret"; expect 200 && show '{secret, previousSecretExpiresAt}'; HOOK_ETAG=$(hdr ETag)
    step "Pause (merge patch)"
    api PATCH "/v1/webhooks/$HOOK" -H "Content-Type: application/merge-patch+json" -H "If-Match: $HOOK_ETAG" -d '{"enabled":false}'
    expect 200 && show '{status, disabledReason}'; HOOK_ETAG=$(hdr ETag)
    step "Delete → 204"
    api DELETE "/v1/webhooks/$HOOK" -H "If-Match: $HOOK_ETAG"; expect 204
  else
    echo "  (Set WEBHOOK_URL to a reachable public https URL, or run the API with allow-private-targets for local URLs.)"
  fi
fi

# ---------------------------------------------------------------- 7. rate limits

if section ratelimit; then
  bold "7. Rate limits"
  step "Budget headers on every response"
  api GET "/v1/orders?limit=1"; expect 200
  echo "  RateLimit-Policy: $(hdr RateLimit-Policy)"; echo "  RateLimit:        $(hdr RateLimit)"
fi

# ---------------------------------------------------------------- 8. errors

if section errors; then
  bold "8. Errors & security"
  step "No token → 401";             call GET /v1/products; expect 401 && echo "  WWW-Authenticate: $(hdr WWW-Authenticate)"
  step "Bad token → 401";            call GET /v1/products -H "Authorization: Bearer not.a.jwt"; expect 401 && show '{errorCode, detail}'
  step "Unknown route → 404";        api GET /v1/nope; expect 404
  step "Accept: application/xml → 406"; api GET /v1/products -H "Accept: application/xml"; expect 406
  step "Content-Type: text/plain → 415"; api POST /v1/products -H "Content-Type: text/plain" -d hello; expect 415
  step "Broken JSON → 400";          api POST /v1/products -H "Content-Type: application/json" -d '{"sku":'; expect 400 && show '{errorCode, detail}'
fi

# ---------------------------------------------------------------- 9. internal

if section internal; then
  bold "9. Internal (HTTP Basic, operators)"
  step "Stats as ops → 200";       call GET /internal/v1/stats -u ops:ops-password; expect 200 && show
  step "Wrong password → 401";     call GET /internal/v1/stats -u ops:wrong; expect 401
fi

bold "Done: $PASS passed, $FAIL failed"
[[ $FAIL -eq 0 ]]

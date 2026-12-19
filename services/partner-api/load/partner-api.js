// k6 load tests for the Partner API. See docs/load-testing.md.
//
//   cd services/partner-api/load
//   k6 run -e SCENARIO=load -e RATE=50 -e DURATION=2m partner-api.js
//
// Scenarios: smoke | load | stress | spike | soak | ratelimit | races (lib/scenarios.js).
import http from 'k6/http';
import { check, fail } from 'k6';
import { Counter } from 'k6/metrics';
import { BASE_URL, PRODUCTS, RUN_ID, SCENARIO, THROTTLED_TOKEN } from './lib/config.js';
import * as api from './lib/api.js';
import { SCENARIOS, TREND_STATS } from './lib/scenarios.js';
import { summarize } from './lib/summary.js';
import { uuidv4 } from './lib/uuid.js';

const chosen = SCENARIOS[SCENARIO];
if (!chosen) throw new Error(`unknown SCENARIO ${SCENARIO}; one of ${Object.keys(SCENARIOS).join(', ')}`);

export const options = {
  scenarios: chosen.scenarios,
  thresholds: chosen.thresholds,
  summaryTrendStats: TREND_STATS,
  setupTimeout: '120s',
  discardResponseBodies: false,
};

const conflicts = new Counter('patch_conflicts');            // 412s seen by read-modify-write (expected, informative)
const rlAllowed = new Counter('rl_allowed');
const rlLimited = new Counter('rl_limited');
const doubleOrders = new Counter('race_double_orders');
const lostUpdates = new Counter('race_lost_updates');

/** Creates the products (and a few orders) the run works on; all owned by partner-load. */
export function setup() {
  const root = http.get(`${BASE_URL}/v2`);
  if (root.status !== 200) fail(`API not reachable at ${BASE_URL} (GET /v2 → ${root.status})`);
  const products = [];
  for (let i = 0; i < PRODUCTS; i++) {
    const id = api.createProduct(`LOAD-${RUN_ID}-${i}`.toUpperCase().replace(/[^A-Z0-9-]/g, "-").slice(0, 40));   // SKU rule: [A-Z0-9-]
    if (id) products.push(id);
  }
  if (products.length === 0) fail('setup could not create any product (token? rate limit plan?)');
  const orders = [];
  for (let i = 0; i < 5; i++) {
    const id = api.placeOrder(products[i % products.length]);
    if (id) orders.push(id);
  }
  return { products, orders };
}

const pick = (a) => a[Math.floor(Math.random() * a.length)];
const etags = {};                                              // per-VU cache → conditional GETs, like a real client

/**
 * The traffic mix of a typical partner integration (weights sum to 100):
 * 50 read product (half of them conditional) · 15 list (2 pages) · 10 update (read + PATCH) ·
 * 10 place order · 10 read order · 5 deprecated v1 read.
 */
export function mixed(data) {
  const r = Math.random() * 100;
  if (r < 50) {
    const id = pick(data.products);
    const res = api.getProduct(id, Math.random() < 0.5 ? etags[id] : undefined);
    if (res.status === 200) etags[id] = res.headers.Etag;
  } else if (r < 65) {
    api.listProducts(2);
  } else if (r < 75) {
    api.patchProduct(pick(data.products), () => conflicts.add(1));
  } else if (r < 85) {
    api.placeOrder(pick(data.products));
  } else if (r < 95) {
    api.getOrder(pick(data.orders));
  } else {
    api.getProductV1(pick(data.products));
  }
}

/** Smoke: each operation once per iteration. */
export function everyOp(data) {
  const id = pick(data.products);
  const first = api.getProduct(id);
  check(api.getProduct(id, first.headers.Etag), { 'conditional GET is 304': (r) => r.status === 304 });
  api.listProducts(2);
  api.patchProduct(id, () => conflicts.add(1));
  const order = api.placeOrder(id);
  if (order) api.getOrder(order);
  api.getProductV1(id);
}

/** Rate limit: a throttled partner; 429s are expected and must be well-formed. */
export function rateLimited() {
  const res = http.get(`${BASE_URL}/v2/products?limit=1`, {
    headers: api.headers(THROTTLED_TOKEN), tags: { op: 'rateLimited', name: 'rateLimited' },
    responseCallback: http.expectedStatuses(200, 429),
  });
  if (res.status === 200) rlAllowed.add(1);
  if (res.status === 429) rlLimited.add(1);
  check(res, {
    'ratelimit: 200 or 429 only': (r) => r.status === 200 || r.status === 429,
    'ratelimit: policy header on every response': (r) => !!r.headers['Ratelimit-Policy'],
    'ratelimit: 429 has Retry-After': (r) => r.status !== 429 || Number(r.headers['Retry-After']) >= 1,
    'ratelimit: 429 is a GEN-429-001 problem': (r) => r.status !== 429 || r.json('errorCode') === 'GEN-429-001',
  });
}

/** Races: parallel requests that must not double-apply. */
export function races(data) {
  // 1. Ten simultaneous POSTs with the same Idempotency-Key and body → exactly one order.
  const key = uuidv4();
  // Orders change stock (and so the product's version): use the last product, which the PATCH
  // half never touches, or the patch race would see legitimate extra 412s.
  const body = api.orderBody(data.products[data.products.length - 1], `RACE-${key.slice(0, 8)}`);
  const h = api.headers(undefined, { 'Content-Type': 'application/json', 'Idempotency-Key': key });
  const posts = http.batch(Array.from({ length: 10 }, () => ['POST', `${BASE_URL}/v1/orders`, body, {
    headers: h, tags: { op: 'raceOrder', name: 'raceOrder' }, responseCallback: http.expectedStatuses(201, 409) }]));
  const created = posts.filter((r) => r.status === 201);
  const ids = new Set(created.map((r) => r.json('id')));
  const fresh = created.filter((r) => r.headers['Idempotent-Replayed'] !== 'true');
  if (ids.size > 1 || fresh.length > 1) doubleOrders.add(1);
  check(posts, {
    'race order: one order id across all 201s': () => ids.size === 1,
    'race order: at most one non-replayed 201': () => fresh.length <= 1,
    'race order: others are replays or GEN-409-003': (rs) => rs.every((r) => r.status === 201
      || (r.status === 409 && r.json('errorCode') === 'GEN-409-003')),
  });

  // 2. Ten simultaneous PATCHes with the same If-Match → exactly one 200, nine 412.
  const id = data.products[(__VU - 1) % (data.products.length - 1)];   // one product per VU, never the order product
  const etag = api.getProduct(id).headers.Etag;
  const patches = http.batch(Array.from({ length: 10 }, (_, i) => ['PATCH', `${BASE_URL}/v2/products/${id}`,
    JSON.stringify({ stockQuantity: 100000 + __VU * 10000 + __ITER * 10 + i }), {   // never a no-op (an unchanged value would legitimately succeed)
      headers: api.headers(undefined, { 'Content-Type': 'application/merge-patch+json', 'If-Match': etag }),
      tags: { op: 'racePatch', name: 'racePatch' }, responseCallback: http.expectedStatuses(200, 412) }]));
  const won = patches.filter((r) => r.status === 200).length;
  if (won > 1) lostUpdates.add(1);
  check(patches, {
    'race patch: exactly one write wins': () => won === 1,
    'race patch: the rest are 412 GEN-412-001': (rs) => rs.every((r) => r.status === 200
      || (r.status === 412 && r.json('errorCode') === 'GEN-412-001')),
  });
}

export function handleSummary(data) {
  return summarize(data, SCENARIO, RUN_ID);
}

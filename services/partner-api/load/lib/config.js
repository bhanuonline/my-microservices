// Run settings, all overridable with -e NAME=value (or environment variables).
export const BASE_URL = (__ENV.BASE_URL || 'http://localhost:8110').replace(/\/+$/, '');
export const SCENARIO = __ENV.SCENARIO || 'smoke';
export const RATE = Number(__ENV.RATE || 50);                 // load: requests started per second
export const DURATION = __ENV.DURATION || '2m';
export const PRODUCTS = Number(__ENV.PRODUCTS || 50);         // test products created in setup()
export const RUN_ID = __ENV.RUN_ID || `${Date.now()}`;

// Tokens come from tools/MintTokens.java (or a real auth server): {"partner-load": "...", ...}.
// TOKENS_FILE must be absolute: k6 resolves open() relative to this file, not the working directory.
const tokens = JSON.parse(open(__ENV.TOKENS_FILE || '../.run/tokens.json'));
export const TOKEN = tokens['partner-load'];
export const THROTTLED_TOKEN = tokens['partner-load-throttled'];
if (!TOKEN) throw new Error('tokens file has no partner-load token');

/**
 * Service level objectives, as k6 thresholds: a run that breaks one exits non-zero.
 * Latency budgets are per operation (tag `op`), because one global p95 hides a slow write
 * behind many fast reads.
 */
export const SLO = {
  getProduct: { p95: 150, p99: 400 },
  listProducts: { p95: 300, p99: 800 },
  patchProduct: { p95: 300, p99: 800 },
  placeOrder: { p95: 500, p99: 1200 },
  getOrder: { p95: 150, p99: 400 },
  getProductV1: { p95: 150, p99: 400 },
};

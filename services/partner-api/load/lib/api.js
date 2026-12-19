// One function per API call. Each request is tagged with `op` (latency SLOs and the summary are
// per operation) and sends X-Request-Id so a slow request can be found in the service's logs.
import http from 'k6/http';
import { check } from 'k6';
import { uuidv4 } from './uuid.js';
import { BASE_URL, TOKEN } from './config.js';

const OK = http.expectedStatuses({ min: 200, max: 299 });

/** @returns headers for one request */
export function headers(token = TOKEN, extra = {}) {
  return {
    Authorization: `Bearer ${token}`,
    Accept: 'application/json',
    'User-Agent': 'k6-partner-api-load',
    'X-Request-Id': uuidv4(),
    ...extra,
  };
}

/**
 * @param op        operation name (tag)
 * @param expected  statuses that are not failures for this call (default 2xx)
 */
function params(op, h, expected = OK) {
  return { headers: h, tags: { op, name: op }, responseCallback: expected };
}

export function createProduct(sku) {
  const res = http.post(`${BASE_URL}/v2/products`, JSON.stringify({
    sku, name: `Load ${sku}`, category: 'LOAD_TEST',
    price: { amountMinor: 49900, currency: 'INR' }, stockQuantity: 1000000, status: 'ACTIVE',
  }), params('createProduct', headers(TOKEN, { 'Content-Type': 'application/json' })));
  check(res, { 'createProduct 201': (r) => r.status === 201 });
  return res.status === 201 ? res.json('id') : undefined;
}

/** GET a v2 product; with an ETag it is conditional and 304 counts as success. */
export function getProduct(id, etag) {
  const extra = etag ? { 'If-None-Match': etag } : {};
  const res = http.get(`${BASE_URL}/v2/products/${id}`,
    params('getProduct', headers(TOKEN, extra), http.expectedStatuses({ min: 200, max: 299 }, 304)));
  check(res, {
    'getProduct 200/304': (r) => r.status === 200 || r.status === 304,
    'getProduct has ETag': (r) => !!r.headers.Etag,
  });
  return res;
}

/** The deprecated v1 read: measured separately (and counted by the service's deprecation metric). */
export function getProductV1(id) {
  const res = http.get(`${BASE_URL}/v1/products/${id}`, params('getProductV1', headers()));
  check(res, {
    'getProductV1 200': (r) => r.status === 200,
    'getProductV1 deprecated': (r) => !!r.headers.Deprecation,
  });
  return res;
}

/** Lists active products, following the cursor for `pages` pages. */
export function listProducts(pages = 2) {
  let cursor;
  for (let i = 0; i < pages; i++) {
    const q = `limit=20&status=ACTIVE&category=LOAD_TEST${cursor ? `&cursor=${encodeURIComponent(cursor)}` : ''}`;
    const res = http.get(`${BASE_URL}/v2/products?${q}`, params('listProducts', headers()));
    check(res, { 'listProducts 200': (r) => r.status === 200 });
    if (res.status !== 200) return;
    cursor = res.json('page.nextCursor');
    if (!cursor) return;
  }
}

/**
 * Read-modify-write with optimistic locking: GET for the ETag, PATCH with If-Match. A 412 means
 * another writer won; like a real client we re-read and try once more.
 * @returns final PATCH status
 */
export function patchProduct(id, onConflict) {
  for (let attempt = 0; attempt < 2; attempt++) {
    const current = getProduct(id);
    if (current.status !== 200) return current.status;
    const res = http.patch(`${BASE_URL}/v2/products/${id}`,
      JSON.stringify({ stockQuantity: 900000 + Math.floor(Math.random() * 100000) }),
      params('patchProduct', headers(TOKEN, { 'Content-Type': 'application/merge-patch+json', 'If-Match': current.headers.Etag }),
        http.expectedStatuses({ min: 200, max: 299 }, 412)));
    if (res.status === 412) {
      onConflict && onConflict();
      continue;
    }
    check(res, { 'patchProduct 200': (r) => r.status === 200 });
    return res.status;
  }
  return 412;
}

export function orderBody(productId, ref) {
  return JSON.stringify({
    externalReference: ref,
    shippingAddress: { recipient: 'Load Test', line1: '1 Test Road', city: 'Bengaluru', postalCode: '560001', country: 'IN' },
    items: [{ productId, quantity: 1 }],
  });
}

/** Places an order with a fresh Idempotency-Key. @returns order id or undefined */
export function placeOrder(productId) {
  const res = http.post(`${BASE_URL}/v1/orders`, orderBody(productId, `LOAD-${uuidv4().slice(0, 8)}`),
    params('placeOrder', headers(TOKEN, { 'Content-Type': 'application/json', 'Idempotency-Key': uuidv4() })));
  check(res, { 'placeOrder 201': (r) => r.status === 201 });
  return res.status === 201 ? res.json('id') : undefined;
}

export function getOrder(id) {
  const res = http.get(`${BASE_URL}/v1/orders/${id}`, params('getOrder', headers()));
  check(res, { 'getOrder 200': (r) => r.status === 200 });
  return res;
}

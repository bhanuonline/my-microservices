import { test, beforeEach, afterEach } from 'node:test';
import assert from 'node:assert/strict';
import { PartnerApi, ProblemError, PartnerApiError, NO_RETRY } from '../dist/index.js';
import { safeToRepeat, backoffMs } from '../dist/http.js';
import { stubServer } from './stub.mjs';

const ID = '0b6c1d3e-6f4a-4c43-9d8e-2a1f6f0b1a03';
const PRODUCT = { id: ID, sku: 'BK-1', name: 'Book', price: { amountMinor: 349900, currency: 'INR' }, stockQuantity: 5, status: 'ACTIVE', category: 'BOOKS' };

let stub, sdk, sleeps, notices, fetches;

beforeEach(async () => {
  stub = await stubServer();
  sleeps = [];
  notices = [];
  fetches = 0;
  let token;
  sdk = new PartnerApi({
    baseUrl: stub.url + '/',
    tokens: { token: async () => (token ??= `t${++fetches}`), invalidate: () => { token = undefined; } },
    onDeprecation: (n) => notices.push(n),
    sleep: async (ms) => { sleeps.push(ms); },
  });
});
afterEach(() => stub.close());

test('get returns the product and ETag, and sends auth, user agent and request id', async () => {
  stub.reply(200, PRODUCT, { ETag: '"4"' });
  const p = await sdk.products.get(ID);
  assert.equal(p.etag, '"4"');
  assert.equal(p.value.price.amountMinor, 349900);
  const r = stub.requests[0];
  assert.equal(r.path, `/v2/products/${ID}`);
  assert.equal(r.headers.authorization, 'Bearer t1');
  assert.match(r.headers['user-agent'], /^partner-api-ts-sdk\//);
  assert.ok(r.headers['x-request-id']);
});

test('a problem becomes a typed ProblemError', async () => {
  stub.reply(422, { status: 422, errorCode: 'GEN-422-001', title: 'Validation failed', detail: '1 field is invalid',
    traceId: 'abc123', errors: [{ field: 'price.amountMinor', message: 'must be >= 0' }] });
  await assert.rejects(sdk.products.create({ sku: 'X', name: 'X', category: 'X', price: { amountMinor: -1, currency: 'INR' } }), (e) => {
    assert.ok(e instanceof ProblemError);
    assert.equal(e.status, 422);
    assert.ok(e.is('GEN-422-001'));
    assert.equal(e.traceId, 'abc123');
    assert.deepEqual(e.errors, [{ field: 'price.amountMinor', message: 'must be >= 0' }]);
    assert.match(e.message, /traceId abc123/);
    return true;
  });
});

test('reads are retried honouring Retry-After, with one request id', async () => {
  stub.reply(503, { errorCode: 'GEN-503-001' }, { 'Retry-After': '2' })
      .reply(429, { errorCode: 'GEN-429-001' }, { 'Retry-After': '1' })
      .reply(200, PRODUCT, { ETag: '"4"' });
  await sdk.products.get(ID);
  assert.deepEqual(sleeps, [2000, 1000]);
  assert.equal(new Set(stub.requests.map((r) => r.headers['x-request-id'])).size, 1);
});

test('retries stop at maxAttempts and surface the problem', async () => {
  stub.reply(503, {}).reply(503, {}).reply(503, { errorCode: 'GEN-503-001' }, { 'Retry-After': '7' });
  await assert.rejects(sdk.products.get(ID), (e) => e instanceof ProblemError && e.retryAfterSeconds === 7);
  assert.equal(stub.requests.length, 3);
});

test('a plain POST is never retried', async () => {
  stub.reply(503, {}).reply(201, PRODUCT);
  await assert.rejects(sdk.products.create({ sku: 'X', name: 'X', category: 'X', price: { amountMinor: 1, currency: 'INR' } }), ProblemError);
  assert.equal(stub.requests.length, 1);
});

test('placing an order reuses its Idempotency-Key across retries', async () => {
  stub.reply(502, null).reply(201, { id: '5c1e2f3a-0000-4000-8000-000000000001', status: 'PLACED' }, { ETag: '"0"' });
  const o = await sdk.orders.place({ externalReference: 'PO-1',
    shippingAddress: { recipient: 'A', line1: 'B', city: 'C', postalCode: '560001', country: 'IN' },
    items: [{ productId: ID, quantity: 1 }] });
  assert.equal(o.etag, '"0"');
  const [a, b] = stub.requests.map((r) => r.headers['idempotency-key']);
  assert.ok(a);
  assert.equal(a, b);
});

test('a 401 fetches a new token once; a second 401 is returned', async () => {
  stub.reply(401, { errorCode: 'AUTH-401-001' }).reply(200, PRODUCT);
  await sdk.products.get(ID);
  assert.deepEqual(stub.requests.map((r) => r.headers.authorization), ['Bearer t1', 'Bearer t2']);

  stub.reply(401, { errorCode: 'AUTH-401-001' }).reply(401, { errorCode: 'AUTH-401-001' });
  await assert.rejects(sdk.products.get(ID), (e) => e.is('AUTH-401-001'));
  assert.equal(stub.requests.length, 4);
});

test('merge patch sends only what was set, and an explicit null to clear', async () => {
  stub.reply(200, PRODUCT, { ETag: '"5"' });
  const u = await sdk.products.update(ID, '"4"', { price: { amountMinor: 119900 }, description: null });
  assert.equal(u.etag, '"5"');
  const r = stub.requests[0];
  assert.equal(r.method, 'PATCH');
  assert.match(r.headers['content-type'], /^application\/merge-patch\+json/);
  assert.equal(r.headers['if-match'], '"4"');
  assert.deepEqual(JSON.parse(r.body), { price: { amountMinor: 119900 }, description: null });
});

test('a conditional PATCH is retried (a duplicate would fail with 412)', async () => {
  stub.reply(503, null).reply(200, PRODUCT, { ETag: '"5"' });
  await sdk.products.update(ID, '"4"', { stockQuantity: 3 });
  assert.equal(stub.requests.length, 2);
});

test('getIfChanged is undefined on 304', async () => {
  stub.reply(304, null, { ETag: '"4"' }).reply(200, PRODUCT, { ETag: '"5"' });
  assert.equal(await sdk.products.getIfChanged(ID, '"4"'), undefined);
  assert.equal(stub.requests[0].headers['if-none-match'], '"4"');
  assert.equal((await sdk.products.getIfChanged(ID, '"4"')).etag, '"5"');
});

test('list iterates across pages lazily', async () => {
  stub.reply(200, { data: [PRODUCT], page: { limit: 1, hasMore: true, nextCursor: 'c2' } })
      .reply(200, { data: [{ ...PRODUCT, sku: 'BK-2' }], page: { limit: 1, hasMore: false } });
  const it = sdk.products.list({ status: ['ACTIVE'], pageSize: 1 });
  assert.equal(stub.requests.length, 0);
  const skus = [];
  for await (const p of it) skus.push(p.sku);
  assert.deepEqual(skus, ['BK-1', 'BK-2']);
  assert.equal(stub.requests[0].query.get('limit'), '1');
  assert.equal(stub.requests[0].query.get('status'), 'ACTIVE');
  assert.equal(stub.requests[0].query.has('cursor'), false);
  assert.equal(stub.requests[1].query.get('cursor'), 'c2');
});

test('deprecation is announced once per endpoint', async () => {
  const h = { Deprecation: '@1797552000', Sunset: 'Wed, 30 Jun 2027 00:00:00 GMT',
    Link: '<https://developer.example.com/migrations/products-v2>; rel="deprecation"' };
  stub.reply(200, { id: '5c1e2f3a-0000-4000-8000-000000000001', status: 'PLACED' }, h)
      .reply(200, { id: '5c1e2f3a-0000-4000-8000-000000000002', status: 'PLACED' }, h);
  await sdk.orders.get('5c1e2f3a-0000-4000-8000-000000000001');
  await sdk.orders.get('5c1e2f3a-0000-4000-8000-000000000002');
  assert.deepEqual(notices, [{ method: 'GET', path: '/v1/orders/{id}', deprecation: '@1797552000',
    sunset: 'Wed, 30 Jun 2027 00:00:00 GMT', link: 'https://developer.example.com/migrations/products-v2' }]);
});

test('transport failures become PartnerApiError after retries', async () => {
  const dead = new PartnerApi({ baseUrl: 'http://127.0.0.1:1', tokens: { token: async () => 't' }, retry: NO_RETRY });
  await assert.rejects(dead.products.get(ID), (e) => e instanceof PartnerApiError && /Transport error/.test(e.message));
});

test('safeToRepeat and backoff rules', () => {
  const h = (o = {}) => new Headers(o);
  assert.equal(safeToRepeat('GET', h()), true);
  assert.equal(safeToRepeat('DELETE', h()), true);
  assert.equal(safeToRepeat('POST', h()), false);
  assert.equal(safeToRepeat('POST', h({ 'Idempotency-Key': 'k' })), true);
  assert.equal(safeToRepeat('PATCH', h()), false);
  assert.equal(safeToRepeat('PATCH', h({ 'If-Match': '"1"' })), true);
  const policy = { maxAttempts: 5, baseDelayMs: 100, maxDelayMs: 300 };
  for (let a = 1; a <= 4; a++) assert.ok(backoffMs(policy, a, null) <= Math.min(300, 100 * 2 ** (a - 1)));
  assert.equal(backoffMs(policy, 1, null, () => 0.999999), 100);
  assert.equal(backoffMs(policy, 1, '3600'), 300);
});

test('constructor requires baseUrl and tokens', () => {
  assert.throws(() => new PartnerApi({ tokens: { token: async () => 't' } }), /baseUrl/);
  assert.throws(() => new PartnerApi({ baseUrl: 'http://x' }), /token provider/);
});

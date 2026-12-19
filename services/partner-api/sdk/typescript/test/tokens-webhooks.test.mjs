import { test } from 'node:test';
import assert from 'node:assert/strict';
import { clientCredentials, verifyWebhook, InvalidSignatureError, PartnerApiError } from '../dist/index.js';
import { stubServer } from './stub.mjs';

test('client credentials: Basic auth form-encoded, cached until 30 s before expiry, shared in flight', async () => {
  const auth = await stubServer();
  try {
    auth.reply(200, { access_token: 'A', expires_in: 300 }).reply(200, { access_token: 'B', expires_in: 300 });
    let now = 0;
    const p = clientCredentials({ tokenUrl: auth.url + '/oauth2/token', clientId: 'acme client', clientSecret: 's3cr:t',
      scope: 'products.read orders.write', now: () => now });
    assert.deepEqual(await Promise.all([p.token(), p.token()]), ['A', 'A']);
    assert.equal(auth.requests.length, 1);                       // one request for concurrent callers
    now = 269_000;
    assert.equal(await p.token(), 'A');
    now = 270_000;
    assert.equal(await p.token(), 'B');
    const r = auth.requests[0];
    assert.equal(r.body, 'grant_type=client_credentials&scope=products.read+orders.write');
    assert.equal(Buffer.from(r.headers.authorization.slice(6), 'base64').toString(), 'acme+client:s3cr%3At');
  } finally {
    await auth.close();
  }
});

test('client credentials: invalidate refetches; a rejected request is reported', async () => {
  const auth = await stubServer();
  try {
    auth.reply(200, { access_token: 'A' }).reply(200, { access_token: 'B' }).reply(401, { error: 'invalid_client' });
    const p = clientCredentials({ tokenUrl: auth.url, clientId: 'c', clientSecret: 's' });
    assert.equal(await p.token(), 'A');
    p.invalidate();
    assert.equal(await p.token(), 'B');
    p.invalidate();
    await assert.rejects(p.token(), (e) => e instanceof PartnerApiError && /401/.test(e.message) && /invalid_client/.test(e.message));
  } finally {
    await auth.close();
  }
});

// Standard Webhooks reference vector; the service's WebhookSignature.sign produces this signature.
const SECRET = 'whsec_MfKQ9r8GKYqrTwjUPD8ILPZIo2LaLaSw';
const H = { 'webhook-id': 'msg_p5jXN8AQM9LWM0D4loKWxJek', 'webhook-timestamp': '1614265330',
  'webhook-signature': 'v1,g0hM9SsE+OTPJTGt/tmIKtSyZlE3uFJELVlNIOLJ1OE=' };
const BODY = '{"test": 2432232314}';
const NOW = 1614265330;

test('webhook: accepts the reference vector and any of several signatures', () => {
  verifyWebhook(SECRET, H, BODY, 300, NOW);
  verifyWebhook(SECRET, { ...H, 'webhook-signature': 'v1,AAAA v2,zzz ' + H['webhook-signature'] }, BODY, 300, NOW);
});

test('webhook: rejects tampering, staleness, malformed and missing headers', () => {
  const bad = (h, body = BODY, now = NOW, re = /./) =>
    assert.throws(() => verifyWebhook(SECRET, h, body, 300, now), (e) => e instanceof InvalidSignatureError && re.test(e.message));
  bad(H, BODY.replace('2432', '2433'));
  bad({ ...H, 'webhook-id': 'other' });
  bad({ ...H, 'webhook-signature': 'v1,not-base64!' });
  bad(H, BODY, NOW + 301, /tolerance/);
  bad(H, BODY, NOW - 301, /tolerance/);
  bad({ ...H, 'webhook-timestamp': 'soon' }, BODY, NOW, /Malformed/);
  bad({ ...H, 'webhook-id': undefined }, BODY, NOW, /Missing/);
});

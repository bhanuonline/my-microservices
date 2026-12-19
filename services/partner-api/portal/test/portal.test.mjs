// Checks the built site (run `node build.mjs` first; `npm test` does both).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { existsSync, readFileSync, readdirSync, statSync } from 'node:fs';
import { dirname, join, relative } from 'node:path';
import { fileURLToPath } from 'node:url';
import * as oa from '../lib/openapi.mjs';
import { md } from '../lib/html.mjs';
import { errorCodes } from '../lib/catalogue.mjs';

const here = dirname(fileURLToPath(import.meta.url));
const dist = join(here, '..', 'dist');
const repo = join(here, '..', '..');

const walk = (d) => readdirSync(d).flatMap((f) => (statSync(join(d, f)).isDirectory() ? walk(join(d, f)) : [join(d, f)]));
const pages = walk(dist).filter((f) => f.endsWith('.html'));
const html = Object.fromEntries(pages.map((p) => [relative(dist, p), readFileSync(p, 'utf8')]));
const ids = (s) => new Set([...s.matchAll(/\sid="([^"]+)"/g)].map((m) => m[1]));

test('every operation of every contract has its own section in the reference', () => {
  for (const v of ['v1', 'v2']) {
    const spec = oa.load(join(repo, `contract/public-${v}.json`));
    const page = html[`reference/${v}.html`];
    const anchors = ids(page);
    const ops = oa.operations(spec);
    assert.ok(ops.length > 0);
    for (const op of ops) assert.ok(anchors.has(`op-${op.id}`), `${v} ${op.method} ${op.path} missing`);
    for (const name of Object.keys(spec.components.schemas)) assert.ok(anchors.has(`schema-${name}`), `${v} schema ${name} missing`);
  }
});

test('every internal link and anchor resolves', () => {
  const opsFile = JSON.parse(readFileSync(join(dist, 'assets/operations.json'), 'utf8'));
  const consoleOps = new Set(Object.entries(opsFile.versions).flatMap(([v, ops]) => ops.map((o) => `${v}/${o.id}`)));
  const broken = [];
  for (const [page, s] of Object.entries(html)) {
    for (const [, href] of s.matchAll(/\shref="([^"]+)"/g)) {
      if (/^(https?:|mailto:|data:)/.test(href)) continue;
      const [file, hash] = href.split('#');
      const target = file ? join(dirname(page), file.replace(/&amp;/g, '&')) : page;
      if (!existsSync(join(dist, target))) { broken.push(`${page} → ${href}`); continue; }
      if (hash && target === 'console.html' && hash.includes('/')) {   // #v1/placeOrder selects an operation
        if (!consoleOps.has(hash)) broken.push(`${page} → ${href} (no such operation)`);
        continue;
      }
      if (hash && target.endsWith('.html') && !ids(html[target] ?? '').has(hash)) broken.push(`${page} → ${href} (no anchor)`);
    }
  }
  assert.deepEqual(broken, []);
});

test('pages run only our own scripts: CSP set, no inline or third-party script or style', () => {
  for (const [page, s] of Object.entries(html)) {
    assert.match(s, /http-equiv="Content-Security-Policy" content="default-src &#39;self&#39;; script-src &#39;self&#39;/, page);
    const scripts = [...s.matchAll(/<script\b([^>]*)>([\s\S]*?)<\/script>/g)];
    for (const [, attrs, body] of scripts) {
      assert.equal(body.trim(), '', `${page}: inline script`);
      assert.doesNotMatch(attrs, /src="(https?:)?\/\//, `${page}: third-party script`);
    }
    assert.doesNotMatch(s, /<style\b|\sstyle="|\son[a-z]+="/i, `${page}: inline style or event handler`);
  }
});

test('raw HTML in markdown is shown as text, never rendered', () => {
  const out = md('Hello <script>alert(1)</script> <img src=x onerror=alert(1)>\n\n<iframe src="https://evil"></iframe>');
  assert.doesNotMatch(out, /<script|<img|<iframe/);
  assert.match(out, /&lt;script&gt;/);
});

test('links to internal (unpublished) docs become plain text, not dead links', () => {
  const warnings = [];
  const out = md('See [design](security.md) and [guide](partner-guide.md#x).', {
    page: 'guide/errors.html', source: 'docs/error-catalogue.md',
    links: { 'docs/partner-guide.md': 'guide/getting-started.html' }, warn: (w) => warnings.push(w),
  });
  assert.match(out, /<a href="getting-started.html#x">guide<\/a>/);
  assert.doesNotMatch(out, /security\.md/);
  assert.equal(warnings.length, 1);
});

test('search covers every operation and every error code', () => {
  const index = JSON.parse(readFileSync(join(dist, 'search-index.json'), 'utf8'));
  const titles = new Set(index.map((e) => e.title));
  for (const v of ['v1', 'v2']) {
    for (const op of oa.operations(oa.load(join(repo, `contract/public-${v}.json`)))) assert.ok(titles.has(`${op.method} ${op.path}`));
  }
  for (const c of errorCodes(join(repo, 'docs/error-catalogue.md'))) assert.ok(titles.has(c.code), c.code);
  for (const e of index) assert.ok(existsSync(join(dist, e.url.split('#')[0])), e.url);
});

test('every error code has an anchor the reference can link to', () => {
  const anchors = ids(html['guide/errors.html']);
  for (const c of errorCodes(join(repo, 'docs/error-catalogue.md'))) assert.ok(anchors.has(c.code.toLowerCase()), c.code);
});

test('curl examples include the headers the API insists on', () => {
  const v1 = oa.load(join(repo, 'contract/public-v1.json'));
  const v2 = oa.load(join(repo, 'contract/public-v2.json'));
  const place = oa.operations(v1).find((o) => o.id === 'placeOrder');
  assert.match(oa.curl(v1, place, 'https://api.test'), /Idempotency-Key: \$\(uuidgen\)/);
  assert.match(oa.curl(v1, place, 'https://api.test'), /-d '\{/);
  const patch = oa.operations(v2).find((o) => o.id === 'updateProduct');
  const c = oa.curl(v2, patch, 'https://api.test');
  assert.match(c, /If-Match: "<etag>"/);
  assert.match(c, /Content-Type: application\/merge-patch\+json/);
  assert.match(c, /Authorization: Bearer \$TOKEN/);
  const root = oa.operations(v2).find((o) => o.id === 'getApiRoot');
  assert.doesNotMatch(oa.curl(v2, root, 'https://api.test'), /Authorization/);
});

test('deprecated operations are flagged', () => {
  const v1 = oa.load(join(repo, 'contract/public-v1.json'));
  const deprecated = oa.operations(v1).filter((o) => o.deprecated);
  assert.ok(deprecated.length > 0);
  for (const op of deprecated) {
    assert.match(html['reference/v1.html'], new RegExp(`id="op-${op.id}"[\\s\\S]{0,1200}badge dep`), op.id);
  }
});

test('the console only knows operations from the contracts', () => {
  const ops = JSON.parse(readFileSync(join(dist, 'assets/operations.json'), 'utf8'));
  for (const v of ['v1', 'v2']) {
    const expected = oa.operations(oa.load(join(repo, `contract/public-${v}.json`))).map((o) => o.id).sort();
    assert.deepEqual(ops.versions[v].map((o) => o.id).sort(), expected);
  }
});

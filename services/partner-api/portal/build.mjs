// Builds the developer portal into dist/ from:
//   ../contract/public-v1.json, public-v2.json   (approved contracts → API reference, console)
//   ../docs/*.md, ../sdk/README.md               (partner-facing guides)
//   ../contract/CHANGELOG.md                     (changelog)
//
//   node build.mjs                    # PORTAL_API_BASE=https://api.example.com node build.mjs
//
// The site is static: no server code, no third-party scripts. A contract change shows up here
// only once it is approved, like the SDKs.
import { cpSync, mkdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import * as oa from './lib/openapi.mjs';
import { codesFor, errorCodes } from './lib/catalogue.mjs';
import { esc, inlineMd, md, rel, slug } from './lib/html.mjs';
import { page } from './lib/layout.mjs';

const here = dirname(fileURLToPath(import.meta.url));
const repo = join(here, '..');                      // services/partner-api
const out = join(here, 'dist');
const config = {
  apiBase: (process.env.PORTAL_API_BASE || 'http://localhost:8100').replace(/\/+$/, ''),
  builtFrom: 'contract/public-v1.json, contract/public-v2.json',
};

// Partner-facing docs → site pages. Links between them are rewritten; links to anything not
// listed (internal design docs) are rendered as plain text and reported.
const GUIDES = [
  { source: 'docs/partner-guide.md', page: 'guide/getting-started.html', title: 'Getting started' },
  { source: 'docs/error-catalogue.md', page: 'guide/errors.html', title: 'Errors' },
  { source: 'docs/migrations/products-v2.md', page: 'guide/migrating-products-v2.html', title: 'Migrating products to v2' },
  { source: 'sdk/README.md', page: 'guide/sdks.html', title: 'SDKs' },
  { source: 'contract/CHANGELOG.md', page: 'changelog.html', title: 'Changelog' },
];
const LINKS = Object.fromEntries(GUIDES.map((g) => [g.source, g.page]));
const warnings = [];
const warn = (w) => { if (!warnings.includes(w)) warnings.push(w); };

const codes = errorCodes(join(repo, 'docs/error-catalogue.md'));
const versions = ['v2', 'v1'].map((v) => {
  const spec = oa.load(join(repo, `contract/public-${v}.json`));
  const ops = oa.operations(spec);
  return { v, spec, ops, tags: oa.tags(spec, ops) };
});

rmSync(out, { recursive: true, force: true });
const files = {};
const write = (p, content) => { files[p] = content; };
const search = [];

// ------------------------------------------------------------------------------------ guides

for (const g of GUIDES) {
  const headings = [];
  let html = md(readFileSync(join(repo, g.source), 'utf8'), { page: g.page, source: g.source, links: LINKS, warn, headings });
  if (g.page === 'guide/errors.html') {
    // Anchor every code (errors.html#gen-412-001) so the reference and search can link to it.
    html = html.replace(/<tr>\s*<td>([A-Z]{3}-\d{3}-\d{3})<\/td>/g, (_, c) => `<tr id="${c.toLowerCase()}">\n<td><a href="#${c.toLowerCase()}">${c}</a></td>`);
  }
  write(g.page, page({ path: g.page, title: g.title, body: `<article class="prose">${html}</article>`,
    toc: headings.filter((h) => h.depth === 2 || h.depth === 3), config }));
  for (const h of headings.filter((x) => x.depth <= 3)) {
    search.push({ kind: 'guide', title: h.text, context: g.title, url: `${g.page}#${h.id}` });
  }
}
for (const c of codes) {
  search.push({ kind: 'error', title: c.code, context: `${c.status} · ${c.when.replace(/[`*]/g, '')}`, url: `guide/errors.html#${c.code.toLowerCase()}` });
}

// ------------------------------------------------------------------------------------ reference

function fieldTable(spec, rows, pagePath) {
  if (!rows.length) return '';
  return `<table class="fields"><thead><tr><th>Field</th><th>Type</th><th>Description</th></tr></thead><tbody>${rows.map((r) => `
<tr><td><code>${esc(r.name)}</code>${r.required ? ' <span class="req">required</span>' : ''}${r.readOnly ? ' <span class="ro">read-only</span>' : ''}${r.nullable ? ' <span class="nl">nullable</span>' : ''}</td>
<td>${typeLink(r.type, pagePath)}</td>
<td>${inlineMd(r.description)}${r.constraints.length ? `<div class="cons">${inlineMd(r.constraints.join(' · '))}</div>` : ''}</td></tr>`).join('')}</tbody></table>`;
}

let schemaNames = new Set();
function typeLink(type, pagePath) {
  return esc(type).replace(/\b([A-Z][A-Za-z0-9]+)\b/g, (m) => (schemaNames.has(m) ? `<a href="#schema-${m}">${m}</a>` : m));
}

function operationHtml(ver, op) {
  const { spec, v } = ver;
  const p = `reference/${v}.html`;
  const domains = oa.DOMAINS_BY_TAG[op.tag] ?? [];
  const params = op.parameters.length ? `<h4>Parameters</h4><table class="fields"><thead><tr><th>Name</th><th>In</th><th>Type</th><th>Description</th></tr></thead><tbody>${op.parameters.map((x) => `
<tr><td><code>${esc(x.name)}</code>${x.required ? ' <span class="req">required</span>' : ''}</td><td>${esc(x.in)}</td><td>${typeLink(oa.typeLabel(spec, x.schema), p)}</td>
<td>${inlineMd(x.description ?? '')}${oa.constraints(spec, x.schema).length ? `<div class="cons">${inlineMd(oa.constraints(spec, x.schema).join(' · '))}</div>` : ''}</td></tr>`).join('')}</tbody></table>` : '';
  const body = op.body ? `<h4>Request body <code>${esc(op.body.mediaType)}</code>${op.body.required ? ' <span class="req">required</span>' : ''}</h4>
${oa.refName(op.body.schema) ? `<p>Schema: <a href="#schema-${esc(oa.refName(op.body.schema))}">${esc(oa.refName(op.body.schema))}</a></p>` : ''}
${fieldTable(spec, oa.fields(spec, op.body.schema), p)}
${op.body.mediaType?.includes('json') ? `<pre class="json"><code>${esc(JSON.stringify(oa.requestExample(spec, op), null, 2))}</code></pre>` : ''}` : '';
  const responses = `<h4>Responses</h4><table class="responses"><tbody>${op.responses.map((r) => {
    const list = Number(r.code) >= 400 ? codesFor(codes, r.code, domains) : [];
    const schema = oa.refName(r.schema) ?? (r.schema ? oa.typeLabel(spec, r.schema) : '');
    return `<tr class="s${r.code[0]}"><td><code>${esc(r.code)}</code></td><td>${inlineMd(r.description)}
${schema && Number(r.code) < 400 ? ` → ${typeLink(schema, p)}` : ''}
${r.headers.length ? `<div class="cons">Headers: ${r.headers.map((h) => `<code>${esc(h)}</code>`).join(' ')}</div>` : ''}
${list.length ? `<div class="codes">${list.map((c) => `<a href="${esc(rel(p, 'guide/errors.html'))}#${c.code.toLowerCase()}" title="${esc(c.when.replace(/[`*]/g, ''))}">${c.code}</a>`).join(' ')}</div>` : ''}</td></tr>`;
  }).join('')}</tbody></table>`;
  const auth = op.public ? '<span class="badge public">no token needed</span>'
    : op.scopes.map((s) => `<span class="badge scope" title="OAuth2 scope">${esc(s)}</span>`).join(' ');
  return `<article class="op${op.deprecated ? ' deprecated' : ''}" id="op-${esc(op.id)}">
<h3><span class="method m-${op.method.toLowerCase()}">${op.method}</span> <code class="path">${esc(op.path)}</code>
<a class="anchor" href="#op-${esc(op.id)}" aria-label="Link to ${esc(op.summary)}">#</a></h3>
<p class="summary">${esc(op.summary)} ${op.deprecated ? `<span class="badge dep">deprecated</span>` : ''} ${auth}</p>
${op.deprecated ? `<p class="note">Deprecated: responses carry <code>Deprecation</code> and <code>Sunset</code> headers; after the sunset date this endpoint answers <code>410 GEN-410-001</code>. See <a href="${esc(rel(p, 'guide/migrating-products-v2.html'))}">migrating to v2</a>.</p>` : ''}
<div class="prose">${md(oa.descriptionWithoutScope(op.description))}</div>
${params}${body}${responses}
<details class="curl" open><summary>curl</summary><pre><code>${esc(oa.curl(spec, op, config.apiBase))}</code></pre></details>
<p><a class="try" href="${esc(rel(p, 'console.html'))}#${v}/${esc(op.id)}">Try it →</a></p>
</article>`;
}

for (const ver of versions) {
  const p = `reference/${ver.v}.html`;
  schemaNames = new Set(Object.keys(ver.spec.components?.schemas ?? {}));
  const toc = [];
  let body = `<h1>API reference ${ver.v}</h1><div class="prose">${md(ver.spec.info?.description ?? '', { page: p, warn })}</div>`;
  for (const t of ver.tags) {
    const id = `tag-${slug(t.name)}`;
    toc.push({ depth: 2, text: t.name, id });
    body += `<section><h2 id="${id}">${esc(t.name)}</h2><div class="prose">${md(t.description, { page: p })}</div>`;
    for (const op of ver.ops.filter((o) => o.tag === t.name)) {
      toc.push({ depth: 3, text: `${op.method} ${op.path}`, id: `op-${op.id}` });
      body += operationHtml(ver, op);
      search.push({ kind: 'operation', title: `${op.method} ${op.path}`, context: `${ver.v} · ${op.summary}${op.deprecated ? ' (deprecated)' : ''}`, url: `${p}#op-${op.id}` });
    }
    body += '</section>';
  }
  body += '<section><h2 id="schemas">Schemas</h2>';
  toc.push({ depth: 2, text: 'Schemas', id: 'schemas' });
  for (const [name, schema] of Object.entries(ver.spec.components?.schemas ?? {})) {
    const s = oa.resolve(ver.spec, schema);
    body += `<article class="schema" id="schema-${esc(name)}"><h3><code>${esc(name)}</code></h3>
<div class="prose">${md(s.description ?? '')}</div>${fieldTable(ver.spec, oa.fields(ver.spec, { $ref: `#/components/schemas/${name}` }), p)}
${s.enum ? `<p class="cons">One of: ${s.enum.map((e) => `<code>${esc(e)}</code>`).join(' ')}</p>` : ''}</article>`;
    search.push({ kind: 'schema', title: name, context: `${ver.v} schema`, url: `${p}#schema-${name}` });
  }
  body += '</section>';
  write(p, page({ path: p, title: `API reference ${ver.v}`, body, toc: toc.filter((t) => t.depth === 2), config }));
}

// ------------------------------------------------------------------------------------ home

const v1 = versions.find((x) => x.v === 'v1');
const v2 = versions.find((x) => x.v === 'v2');
const home = `<h1>Partner API</h1>
<p class="lead">Read your catalogue, place and track orders, run reports and receive webhooks: a REST API
with OAuth 2.0, stable error codes, idempotent writes and cursor pagination.</p>
<section class="cards">
  <a class="card" href="guide/getting-started.html"><h2>Get started</h2><p>Credentials, your first token and your first call in five minutes.</p></a>
  <a class="card" href="reference/v2.html"><h2>API reference</h2><p>Every operation: parameters, bodies, responses, error codes, curl.</p></a>
  <a class="card" href="console.html"><h2>Try it</h2><p>Call the API from your browser with your sandbox token.</p></a>
  <a class="card" href="guide/sdks.html"><h2>SDKs</h2><p>Java and TypeScript clients with login, retries, paging and webhook checks built in.</p></a>
</section>
<h2 id="quick-start">Quick start</h2>
<pre><code>${esc(`# 1. Get a token (client credentials)
TOKEN=$(curl -s -u "$CLIENT_ID:$CLIENT_SECRET" -d grant_type=client_credentials \\
  -d scope='products.read orders.write' https://auth.example.com/oauth2/token | jq -r .access_token)

# 2. Call the API
curl -s ${config.apiBase}/v2/products?limit=5 -H "Authorization: Bearer $TOKEN"`)}</code></pre>
<h2 id="versions">Versions</h2>
<table class="fields"><thead><tr><th>Version</th><th>Status</th><th>Operations</th></tr></thead><tbody>
<tr><td><a href="reference/v2.html">v2</a></td><td>Current for products (money as integer minor units, cursor paging, PATCH only)</td><td>${v2.ops.length}</td></tr>
<tr><td><a href="reference/v1.html">v1</a></td><td>Current for orders, reports, imports and webhooks. <strong>v1 products are deprecated</strong>:
${v1.ops.filter((o) => o.deprecated).length} operations, see <a href="guide/migrating-products-v2.html">migrating to v2</a></td><td>${v1.ops.length}</td></tr>
</tbody></table>
<h2 id="rules">Rules you can rely on</h2>
<ul>
<li>Errors are <code>application/problem+json</code> with a stable <a href="guide/errors.html"><code>errorCode</code></a>; every response carries <code>X-Request-Id</code>.</li>
<li>Writes are safe to retry: <code>Idempotency-Key</code> on order creation, <code>If-Match</code> on updates.</li>
<li>Breaking changes only in a new major version, announced with <code>Deprecation</code>/<code>Sunset</code> headers and at least six months' notice. See the <a href="changelog.html">changelog</a>.</li>
</ul>`;
write('index.html', page({ path: 'index.html', title: 'Home', body: home, config }));

// ------------------------------------------------------------------------------------ console

const consoleOps = Object.fromEntries(versions.map((ver) => [ver.v, ver.ops.map((op) => ({
  id: op.id, method: op.method, path: op.path, summary: op.summary, deprecated: op.deprecated, public: op.public, scopes: op.scopes,
  params: op.parameters.filter((x) => ['path', 'query', 'header'].includes(x.in))
    .map((x) => ({ name: x.name, in: x.in, required: !!x.required, description: (x.description ?? '').replace(/[`*]/g, '').slice(0, 160) })),
  body: op.body && !op.body.mediaType?.startsWith('multipart/')
    ? { mediaType: op.body.mediaType, example: oa.requestExample(ver.spec, op) } : (op.body ? { mediaType: op.body.mediaType, unsupported: true } : null),
}))]));
write('assets/operations.json', JSON.stringify({ apiBase: config.apiBase, versions: consoleOps }));
write('console.html', page({ path: 'console.html', title: 'Try it', config, body: `<h1>Try it</h1>
<p class="note">Calls go straight from your browser to <code>${esc(config.apiBase)}</code>. Use a <strong>sandbox</strong> token:
it is kept only in this tab (<code>sessionStorage</code>) and sent only to the API. Writes really happen.</p>
<form class="console" data-console autocomplete="off">
  <div class="row"><label>Operation <select name="op" required></select></label></div>
  <div class="row"><label>Bearer token <input name="token" type="password" placeholder="eyJ…" spellcheck="false"></label></div>
  <fieldset><legend>Parameters</legend><div data-params></div></fieldset>
  <div class="row" data-body-row><label>Body <span data-media></span><textarea name="body" rows="10" spellcheck="false"></textarea></label></div>
  <button type="submit">Send</button>
</form>
<section class="result" data-result hidden>
  <h2>Response <span data-status></span> <small data-time></small></h2>
  <pre data-request></pre>
  <h3>Headers</h3><pre data-headers></pre>
  <h3>Body</h3><pre data-body></pre>
</section>` }));

// ------------------------------------------------------------------------------------ assets + output

write('search-index.json', JSON.stringify(search));
for (const [p, content] of Object.entries(files)) {
  mkdirSync(dirname(join(out, p)), { recursive: true });
  writeFileSync(join(out, p), content);
}
cpSync(join(here, 'assets'), join(out, 'assets'), { recursive: true });

console.log(`portal: ${Object.keys(files).length} files → dist/ (${versions.map((x) => `${x.v}: ${x.ops.length} operations`).join(', ')}, ${codes.length} error codes, ${search.length} search entries)`);
for (const w of warnings) console.log(`  note: ${w}`);

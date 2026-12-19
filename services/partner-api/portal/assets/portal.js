// Portal behaviour: search (every page) and the "Try it" console (console.html).
// Loaded as a module from our own origin; the CSP forbids inline and third-party scripts.
// All text from the API or the index is inserted with textContent, never innerHTML.

const root = document.body.dataset.root ?? '';
const el = (tag, props = {}, ...children) => {
  const e = Object.assign(document.createElement(tag), props);
  e.append(...children);
  return e;
};

// ---------------------------------------------------------------------------------- search

const form = document.querySelector('[data-search]');
if (form) {
  const input = form.querySelector('input');
  const list = form.querySelector('.results');
  let index;
  const load = async () => (index ??= await (await fetch(`${root}search-index.json`)).json());
  const score = (entry, terms) => {
    const t = entry.title.toLowerCase();
    const c = entry.context.toLowerCase();
    let s = 0;
    for (const term of terms) {
      if (t === term) s += 10;
      else if (t.startsWith(term)) s += 6;
      else if (t.includes(term)) s += 4;
      else if (c.includes(term)) s += 1;
      else return 0;                      // every term must match somewhere
    }
    return s + (entry.kind === 'operation' ? 1 : 0);
  };
  const render = async () => {
    const terms = input.value.toLowerCase().split(/\s+/).filter(Boolean);
    list.replaceChildren();
    if (!terms.length) { list.hidden = true; return; }
    const hits = (await load()).map((e) => [score(e, terms), e]).filter(([s]) => s > 0)
      .sort((a, b) => b[0] - a[0]).slice(0, 12);
    for (const [, e] of hits) {
      list.append(el('li', {}, el('a', { href: root + e.url },
        el('span', { className: `kind k-${e.kind}`, textContent: e.kind }), ' ',
        el('strong', { textContent: e.title }), ' ', el('small', { textContent: e.context }))));
    }
    if (!hits.length) list.append(el('li', { className: 'none', textContent: 'No matches' }));
    list.hidden = false;
  };
  input.addEventListener('input', render);
  form.addEventListener('submit', (ev) => {
    ev.preventDefault();
    list.querySelector('a')?.click();
  });
  input.addEventListener('keydown', (ev) => { if (ev.key === 'Escape') { input.value = ''; render(); } });
  document.addEventListener('keydown', (ev) => {
    if (ev.key === '/' && document.activeElement?.tagName !== 'INPUT' && document.activeElement?.tagName !== 'TEXTAREA') {
      ev.preventDefault(); input.focus();
    }
  });
}

// ---------------------------------------------------------------------------------- console

const consoleForm = document.querySelector('[data-console]');
if (consoleForm) initConsole(consoleForm);

async function initConsole(f) {
  const { apiBase, versions } = await (await fetch(`${root}assets/operations.json`)).json();
  const select = f.elements.op;
  const all = new Map();
  for (const [v, ops] of Object.entries(versions)) {
    const group = el('optgroup', { label: v });
    for (const op of ops) {
      const key = `${v}/${op.id}`;
      all.set(key, op);
      group.append(el('option', { value: key, textContent: `${op.method} ${op.path}${op.deprecated ? ' (deprecated)' : ''}` }));
    }
    select.append(group);
  }
  const tokenInput = f.elements.token;
  tokenInput.value = sessionStorage.getItem('portal.token') ?? '';
  tokenInput.addEventListener('change', () => sessionStorage.setItem('portal.token', tokenInput.value.trim()));

  const paramsBox = f.querySelector('[data-params]');
  const bodyRow = f.querySelector('[data-body-row]');
  const show = () => {
    const op = all.get(select.value);
    if (!op) return;
    history.replaceState(null, '', `#${select.value}`);
    paramsBox.replaceChildren();
    for (const p of op.params) {
      const input = el('input', { name: `p:${p.in}:${p.name}`, required: p.required && p.in === 'path', spellcheck: false });
      if (p.name === 'Idempotency-Key') input.value = crypto.randomUUID();
      paramsBox.append(el('label', { className: 'param' },
        el('span', {}, el('code', { textContent: p.name }), ` ${p.in}${p.required ? ' · required' : ''}`),
        input, el('small', { textContent: p.description })));
    }
    if (!op.params.length) paramsBox.append(el('p', { className: 'muted', textContent: 'None' }));
    const body = f.elements.body;
    if (op.body && !op.body.unsupported) {
      bodyRow.hidden = false;
      f.querySelector('[data-media]').textContent = op.body.mediaType;
      body.value = JSON.stringify(op.body.example ?? {}, null, 2);
    } else {
      bodyRow.hidden = !op.body;
      f.querySelector('[data-media]').textContent = op.body ? `${op.body.mediaType}: use curl or an SDK for file uploads` : '';
      body.value = '';
    }
  };
  select.addEventListener('change', show);
  const wanted = decodeURIComponent(location.hash.slice(1));
  if (all.has(wanted)) select.value = wanted;
  show();

  f.addEventListener('submit', async (ev) => {
    ev.preventDefault();
    const op = all.get(select.value);
    let path = op.path;
    const query = new URLSearchParams();
    const headers = { Accept: 'application/json' };
    for (const p of op.params) {
      const value = f.elements[`p:${p.in}:${p.name}`].value.trim();
      if (!value) continue;
      if (p.in === 'path') path = path.replace(`{${p.name}}`, encodeURIComponent(value));
      else if (p.in === 'query') query.append(p.name, value);
      else headers[p.name] = value;
    }
    const token = tokenInput.value.trim();
    if (token && !op.public) headers.Authorization = `Bearer ${token}`;
    const init = { method: op.method, headers, credentials: 'omit', redirect: 'manual', referrerPolicy: 'no-referrer' };
    if (op.body && !op.body.unsupported) {
      headers['Content-Type'] = op.body.mediaType;
      init.body = f.elements.body.value;
    }
    const url = `${apiBase}${path}${query.size ? `?${query}` : ''}`;
    const out = document.querySelector('[data-result]');
    out.hidden = false;
    const shownHeaders = Object.entries(headers).map(([k, v]) => `${k}: ${k === 'Authorization' ? 'Bearer …' : v}`).join('\n');
    out.querySelector('[data-request]').textContent = `${op.method} ${url}\n${shownHeaders}`;
    const status = out.querySelector('[data-status]');
    const started = performance.now();
    try {
      const res = await fetch(url, init);
      status.textContent = `${res.status} ${res.statusText}`;
      status.className = `st s${String(res.status)[0]}`;
      out.querySelector('[data-time]').textContent = `${Math.round(performance.now() - started)} ms`;
      out.querySelector('[data-headers]').textContent = [...res.headers].map(([k, v]) => `${k}: ${v}`).join('\n');
      const text = await res.text();
      let pretty = text;
      try { pretty = JSON.stringify(JSON.parse(text), null, 2); } catch { /* not JSON */ }
      out.querySelector('[data-body]').textContent = pretty;
      const etag = res.headers.get('ETag');
      const ifMatch = f.elements['p:header:If-Match'];
      if (etag && ifMatch && !ifMatch.value) ifMatch.value = etag;
    } catch (e) {
      status.textContent = 'network error';
      status.className = 'st s5';
      out.querySelector('[data-headers]').textContent = '';
      out.querySelector('[data-body]').textContent =
        `${e.message}\n\nThe API could not be reached from this page. Check that ${apiBase} is running and allows this ` +
        `origin (${location.origin}) in its CORS configuration.`;
    }
  });
}

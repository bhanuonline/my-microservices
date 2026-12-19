// The page shell shared by every page: header with search, navigation, content, footer.
import { esc, rel } from './html.mjs';

export const NAV = [
  { title: 'Home', page: 'index.html' },
  { title: 'Getting started', page: 'guide/getting-started.html' },
  { title: 'API reference v2', page: 'reference/v2.html' },
  { title: 'API reference v1', page: 'reference/v1.html' },
  { title: 'Errors', page: 'guide/errors.html' },
  { title: 'Migrating to v2', page: 'guide/migrating-products-v2.html' },
  { title: 'SDKs', page: 'guide/sdks.html' },
  { title: 'Changelog', page: 'changelog.html' },
  { title: 'Try it', page: 'console.html' },
];

/**
 * Content-Security-Policy for every page: only our own scripts and styles, and network calls
 * only to ourselves (search index, operation list) and the API (the console). No inline script,
 * no third-party origin: a compromised CDN or an injected tag can't run code here.
 */
export function csp(apiBase) {
  const api = new URL(apiBase).origin;
  return [
    "default-src 'self'", "script-src 'self'", "style-src 'self'", "img-src 'self' data:",
    `connect-src 'self' ${api}`, "base-uri 'none'", "form-action 'none'", "object-src 'none'",
  ].join('; ');
}

export function page({ path, title, body, toc = [], config }) {
  const to = (p) => esc(rel(path, p));
  const nav = NAV.map((n) => `<li><a href="${to(n.page)}"${n.page === path ? ' aria-current="page"' : ''}>${esc(n.title)}</a></li>`).join('');
  const tocHtml = toc.length
    ? `<nav class="toc" aria-label="On this page"><p>On this page</p><ul>${toc.map((t) =>
      `<li class="d${t.depth}"><a href="#${esc(t.id)}">${esc(t.text)}</a></li>`).join('')}</ul></nav>`
    : '';
  return `<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta http-equiv="Content-Security-Policy" content="${esc(csp(config.apiBase))}">
<meta name="referrer" content="no-referrer">
<link rel="icon" href="data:,">
<title>${esc(title)} · Partner API</title>
<link rel="stylesheet" href="${to('assets/portal.css')}">
<script type="module" src="${to('assets/portal.js')}"></script>
</head>
<body data-root="${to('index.html').replace(/index\.html$/, '')}">
<a class="skip" href="#main">Skip to content</a>
<header class="top">
  <a class="brand" href="${to('index.html')}">Partner API <span>developers</span></a>
  <form class="search" role="search" data-search>
    <label for="q" class="sr">Search</label>
    <input id="q" type="search" placeholder="Search operations, errors, guides…" autocomplete="off">
    <ul class="results" hidden></ul>
  </form>
</header>
<div class="layout">
  <nav class="side" aria-label="Sections"><ul>${nav}</ul></nav>
  <main id="main">${body}</main>
  ${tocHtml}
</div>
<footer>Generated from the approved API contracts (${esc(config.builtFrom)}). Base URL: <code>${esc(config.apiBase)}</code></footer>
</body>
</html>
`;
}

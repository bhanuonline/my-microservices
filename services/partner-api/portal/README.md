# Partner API developer portal

The website partners use to learn and try the API: a static site **generated** from the approved
contracts and the partner-facing docs, so it can't drift from the API.

```bash
npm install        # one dependency: marked (Markdown)
npm test           # build + 10 checks on the built site
npm run serve      # http://localhost:8090
PORTAL_API_BASE=https://api.example.com node build.mjs   # the API the console and curl examples use
```

## What's in it

| Page | Built from |
|---|---|
| API reference v2 / v1: every operation with parameters, body fields (nested, flattened), constraints, responses, **the error codes each status can carry** (linked), scopes, deprecation, copy-paste curl | `contract/public-v1.json`, `public-v2.json` |
| Getting started, Errors (every code has an anchor), Migrating to v2, SDKs, Changelog | `docs/partner-guide.md`, `docs/error-catalogue.md`, `docs/migrations/products-v2.md`, `sdk/README.md`, `contract/CHANGELOG.md` |
| Search (`/` to focus): operations, schemas, error codes, guide headings | all of the above |
| **Try it**: call any operation from the browser with a sandbox token; `Idempotency-Key` pre-filled, ETag copied into `If-Match` | the contracts |

Only the documents listed in `build.mjs` (`GUIDES`) are published. Links from them to internal
design docs (security, observability, ...) are rendered as plain text, and the build lists them.

## Security

* **No inline or third-party code.** Every page has a CSP: `script-src 'self'`,
  `connect-src 'self' <api origin>`, no inline styles or handlers (the tests check this). Raw HTML
  in Markdown is shown as text.
* **The console's token** lives in `sessionStorage` (this tab only), is sent only to the API
  origin, never with cookies (`credentials: 'omit'`), and is masked in the request shown on the page.
  API responses are inserted with `textContent`, never as HTML.
* **CORS** is opened by partner-gateway for exact origins only (`CORS_ORIGINS`, no wildcards,
  no credentials). Without it the console can't call the API: browsers block it.
* Host it with `X-Content-Type-Options: nosniff` and `X-Frame-Options: DENY`, like `serve.mjs`.

## Checked

`npm test`: every operation and schema has a section; every internal link and anchor resolves;
CSP present and no inline script/style on any page; Markdown HTML escaped; search covers every
operation and error code; curl examples carry `Idempotency-Key`, `If-Match`, the right
`Content-Type`; deprecated operations are flagged; the console offers exactly the contract's
operations.

Live, in headless Chrome against the gateway and API: list, create (201), read (ETag `"0"`),
patch with a stale ETag (412 problem readable in the page), patch with the current one (200,
ETag `"1"`), no token (401 problem readable), search.

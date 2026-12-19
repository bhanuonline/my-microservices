import { createServer } from 'node:http';

/** Scripted HTTP server: answers queued replies in order and records every request. */
export async function stubServer() {
  const replies = [];
  const requests = [];
  const server = createServer((req, res) => {
    let body = '';
    req.on('data', (c) => (body += c));
    req.on('end', () => {
      const u = new URL(req.url, 'http://x');
      requests.push({ method: req.method, path: u.pathname, query: u.searchParams, headers: req.headers, body });
      const r = replies.shift() ?? { status: 500, headers: {}, body: 'no reply queued' };
      const headers = { ...r.headers };
      if (r.body != null) headers['Content-Type'] ??= r.status >= 400 ? 'application/problem+json' : 'application/json';
      res.writeHead(r.status, headers);
      res.end(r.status === 304 || r.status === 204 ? undefined : r.body ?? undefined);
    });
  });
  await new Promise((r) => server.listen(0, '127.0.0.1', r));
  return {
    url: `http://127.0.0.1:${server.address().port}`,
    requests,
    reply(status, body, headers = {}) {
      replies.push({ status, body: body == null ? null : typeof body === 'string' ? body : JSON.stringify(body), headers });
      return this;
    },
    close: () => new Promise((r) => server.close(r)),
  };
}

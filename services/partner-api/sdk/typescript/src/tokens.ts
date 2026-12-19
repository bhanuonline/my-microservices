import { PartnerApiError } from './errors.js';

/** Supplies access tokens. */
export interface TokenProvider {
  /** @returns a currently valid access token */
  token(): Promise<string>;
  /** Called after a 401: drop any cached token. */
  invalidate?(): void;
}

/** @returns a provider for a token you obtained yourself (tests, scripts) */
export function staticToken(token: string): TokenProvider {
  return { token: async () => token };
}

/** Options for {@link clientCredentials}. */
export interface ClientCredentialsOptions {
  tokenUrl: string;
  clientId: string;
  clientSecret: string;
  /** Space-separated scopes, e.g. `products.read orders.write`. */
  scope?: string;
  /** For tests. */
  fetch?: typeof fetch;
  /** For tests: current time in ms. */
  now?: () => number;
}

/**
 * OAuth 2.0 client credentials (RFC 6749 §4.4) with caching. The token is renewed 30 s before
 * `expires_in`; concurrent callers share one in-flight request.
 */
export function clientCredentials(o: ClientCredentialsOptions): TokenProvider {
  const doFetch = o.fetch ?? fetch;
  const now = o.now ?? Date.now;
  const enc = (s: string) => encodeURIComponent(s).replace(/%20/g, '+');      // RFC 6749 §2.3.1
  const basic = 'Basic ' + Buffer.from(`${enc(o.clientId)}:${enc(o.clientSecret)}`).toString('base64');
  let cached: { token: string; refreshAt: number } | undefined;
  let inFlight: Promise<string> | undefined;

  async function fetchToken(): Promise<string> {
    const form = new URLSearchParams({ grant_type: 'client_credentials' });
    if (o.scope) form.set('scope', o.scope);
    const res = await doFetch(o.tokenUrl, {
      method: 'POST',
      headers: { Authorization: basic, 'Content-Type': 'application/x-www-form-urlencoded', Accept: 'application/json' },
      body: form.toString(),
    });
    const text = await res.text();
    if (res.status !== 200) throw new PartnerApiError(`Token request failed with HTTP ${res.status}: ${text}`);
    const body = JSON.parse(text);
    if (!body.access_token) throw new PartnerApiError('Token response has no access_token');
    const expiresIn = Number(body.expires_in ?? 300);
    cached = { token: body.access_token, refreshAt: now() + (expiresIn - 30) * 1000 };
    return body.access_token;
  }

  return {
    async token() {
      if (cached && now() < cached.refreshAt) return cached.token;
      inFlight ??= fetchToken().finally(() => { inFlight = undefined; });
      return inFlight;
    },
    invalidate() {
      cached = undefined;
    },
  };
}

import { randomUUID } from 'node:crypto';
import { parseRetryAfter } from './errors.js';
import type { TokenProvider } from './tokens.js';

/** When to send a request again. */
export interface RetryPolicy {
  /** Total attempts including the first (1 = never retry). */
  maxAttempts: number;
  baseDelayMs: number;
  maxDelayMs: number;
}

export const DEFAULT_RETRY: RetryPolicy = { maxAttempts: 3, baseDelayMs: 200, maxDelayMs: 10_000 };
export const NO_RETRY: RetryPolicy = { maxAttempts: 1, baseDelayMs: 0, maxDelayMs: 0 };

/** The API told us an endpoint is deprecated (RFC 9745 / RFC 8594). */
export interface DeprecationNotice {
  method: string;
  /** Path with ids replaced by `{id}`. */
  path: string;
  deprecation: string;
  sunset?: string;
  link?: string;
}

export interface PipelineOptions {
  tokens: TokenProvider;
  retry: RetryPolicy;
  onDeprecation?: (n: DeprecationNotice) => void;
  fetch: typeof fetch;
  sleep: (ms: number) => Promise<void>;
  userAgent: string;
}

const RETRY_STATUS = new Set([429, 502, 503, 504]);
const ID = /\/[0-9a-fA-F]{8}-[0-9a-fA-F-]{27}(?=\/|$)/g;

/**
 * Safe to send twice: reads, deletes, conditional writes (a duplicate fails with 412 instead of
 * applying twice) and anything with an `Idempotency-Key`. A plain POST could create twice.
 */
export function safeToRepeat(method: string, headers: Headers): boolean {
  switch (method.toUpperCase()) {
    case 'GET': case 'HEAD': case 'OPTIONS': case 'DELETE': case 'PUT': return true;
    case 'PATCH': return headers.has('If-Match');
    case 'POST': return headers.has('Idempotency-Key');
    default: return false;
  }
}

/** @returns the wait before the next attempt: server's Retry-After (capped), else full-jitter backoff */
export function backoffMs(policy: RetryPolicy, attempt: number, retryAfter: string | null, random = Math.random): number {
  const server = parseRetryAfter(retryAfter);
  if (server !== undefined) return Math.min(server * 1000, policy.maxDelayMs);
  const cap = Math.min(policy.maxDelayMs, policy.baseDelayMs * 2 ** (attempt - 1));
  return Math.floor(random() * (cap + 1));
}

/**
 * Builds the `fetch` every generated call goes through. It adds the bearer token (one retry with
 * a fresh token after a 401), `User-Agent`, an `X-Request-Id` shared by all attempts, retries for
 * requests that are safe to repeat, and one deprecation notice per endpoint.
 */
export function pipeline(o: PipelineOptions): typeof fetch {
  const announced = new Set<string>();

  return async (input: RequestInfo | URL, init: RequestInit = {}) => {
    const url = typeof input === 'string' ? input : input instanceof URL ? input.href : input.url;
    const method = (init.method ?? 'GET').toUpperCase();
    const base = new Headers(init.headers);
    const requestId = base.get('X-Request-Id') ?? randomUUID();
    const repeatable = safeToRepeat(method, base);
    let refreshed = false;

    for (let attempt = 1; ; ) {
      const headers = new Headers(base);
      headers.set('Authorization', `Bearer ${await o.tokens.token()}`);
      headers.set('User-Agent', o.userAgent);
      headers.set('X-Request-Id', requestId);

      let res: Response;
      try {
        res = await o.fetch(url, { ...init, method, headers });
      } catch (e) {
        if (repeatable && attempt < o.retry.maxAttempts) {
          await o.sleep(backoffMs(o.retry, attempt, null));
          attempt++;
          continue;
        }
        throw e;
      }
      if (res.status === 401 && !refreshed && o.tokens.invalidate) {
        await res.body?.cancel();
        o.tokens.invalidate();
        refreshed = true;
        continue;
      }
      if (repeatable && RETRY_STATUS.has(res.status) && attempt < o.retry.maxAttempts) {
        const wait = backoffMs(o.retry, attempt, res.headers.get('Retry-After'));
        await res.body?.cancel();
        await o.sleep(wait);
        attempt++;
        continue;
      }
      announce(method, url, res);
      return res;
    }
  };

  function announce(method: string, url: string, res: Response) {
    const deprecation = res.headers.get('Deprecation');
    if (!deprecation || !o.onDeprecation) return;
    const path = new URL(url).pathname.replace(ID, '/{id}');
    const key = `${method} ${path}`;
    if (announced.has(key)) return;
    announced.add(key);
    const link = (res.headers.get('Link') ?? '').split(/,(?=\s*<)/)
      .find((l) => l.includes('rel="deprecation"'))?.match(/<([^>]+)>/)?.[1];
    o.onDeprecation({ method, path, deprecation, sunset: res.headers.get('Sunset') ?? undefined, link });
  }
}

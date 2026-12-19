/**
 * Partner API TypeScript SDK.
 *
 * ```ts
 * import { PartnerApi, clientCredentials } from '@example/partner-api-sdk';
 *
 * const sdk = new PartnerApi({
 *   baseUrl: 'https://api.example.com',
 *   tokens: clientCredentials({ tokenUrl, clientId, clientSecret, scope: 'products.read orders.write' }),
 * });
 * const { value: product, etag } = await sdk.products.get(id);            // v2
 * await sdk.products.update(id, etag, { price: { amountMinor: 119900 } });  // merge patch
 * for await (const p of sdk.products.list({ status: ['ACTIVE'] })) { ... } // all pages, lazily
 * await sdk.orders.place(order);                                          // v1, exactly once
 * ```
 *
 * The facades cover the common flows. For everything else use the generated clients:
 * `new WebhooksApi(sdk.v1Config)` shares this SDK's auth, retries and request ids.
 */
import { randomUUID } from 'node:crypto';
import * as v1 from './generated/v1/index.js';
import * as v2 from './generated/v2/index.js';
import { PartnerApiError, ProblemError } from './errors.js';
import { DEFAULT_RETRY, type DeprecationNotice, pipeline, type RetryPolicy } from './http.js';
import type { TokenProvider } from './tokens.js';

export * from './errors.js';
export * from './tokens.js';
export { verifyWebhook, InvalidSignatureError, type WebhookHeaders } from './webhooks.js';
export { DEFAULT_RETRY, NO_RETRY, type RetryPolicy, type DeprecationNotice } from './http.js';
export { v1, v2 };

export const USER_AGENT = 'partner-api-ts-sdk/1.0.0';

/** A representation and its `ETag` (needed as `If-Match` for updates and deletes; valid in v1 and v2). */
export interface Versioned<T> {
  value: T;
  etag: string | undefined;
}

export interface PartnerApiOptions {
  /** API root, e.g. `https://api.example.com`. */
  baseUrl: string;
  tokens: TokenProvider;
  /** Default: 3 attempts, 200 ms base, 10 s cap. */
  retry?: RetryPolicy;
  /** Called once per deprecated endpoint. Default: `console.warn`. */
  onDeprecation?: (n: DeprecationNotice) => void;
  /** For tests or custom agents. */
  fetch?: typeof fetch;
  /** For tests. */
  sleep?: (ms: number) => Promise<void>;
}

/** Maps generated-client errors onto {@link ProblemError} / {@link PartnerApiError}. */
async function call<T>(fn: () => Promise<T>): Promise<T> {
  try {
    return await fn();
  } catch (e) {
    if (e instanceof v1.ResponseError || e instanceof v2.ResponseError) throw await ProblemError.from(e.response);
    if (e instanceof v1.FetchError || e instanceof v2.FetchError) throw new PartnerApiError(`Transport error: ${e.cause?.message ?? e.message}`);
    throw e;
  }
}

async function versioned<T>(r: { raw: Response; value(): Promise<T> }): Promise<Versioned<T>> {
  return { value: await r.value(), etag: r.raw.headers.get('ETag') ?? undefined };
}

/** Lazily walks cursor pages. */
async function* pages<P, T>(fetchPage: (cursor?: string) => Promise<P>, items: (p: P) => T[] | undefined,
                            next: (p: P) => string | undefined): AsyncGenerator<T> {
  let cursor: string | undefined;
  do {
    const page = await fetchPage(cursor);
    yield* items(page) ?? [];
    cursor = next(page);
  } while (cursor);
}

export interface ProductFilter {
  status?: Array<'DRAFT' | 'ACTIVE' | 'OUT_OF_STOCK' | 'DISCONTINUED'>;
  category?: string;
  /** Name contains. */
  q?: string;
  currency?: string;
  /** Items per request, 1..100 (default 100). */
  pageSize?: number;
}

/** Products on API v2 (v1 products are deprecated). Money is `amountMinor` + currency. */
export class Products {
  constructor(private readonly api: v2.ProductsApi) {}

  /** @throws ProblemError `PRD-404-001` if absent or not yours */
  get(id: string): Promise<Versioned<v2.Product>> {
    return this.read(id);
  }

  /** Conditional GET for cheap polling: `undefined` if unchanged (304). */
  async getIfChanged(id: string, etag: string): Promise<Versioned<v2.Product> | undefined> {
    try {
      return await this.read(id, etag);
    } catch (e) {
      if (e instanceof ProblemError && e.status === 304) return undefined;
      throw e;
    }
  }

  private read(id: string, ifNoneMatch?: string): Promise<Versioned<v2.Product>> {
    return call(async () => versioned(await this.api.getProductRaw({ id, ifNoneMatch })));
  }

  /** Not retried automatically (a POST without an idempotency key could create twice). */
  create(request: v2.CreateProductRequest): Promise<Versioned<v2.Product>> {
    return call(async () => versioned(await this.api.createProductRaw({ createProductRequest: request })));
  }

  /**
   * Merge patch: only the members present are sent; `description: null` clears it.
   * @throws ProblemError `GEN-412-001` if it changed since you read `ifMatch`
   */
  update(id: string, ifMatch: string, patch: v2.ProductPatch): Promise<Versioned<v2.Product>> {
    return call(async () => versioned(await this.api.updateProductRaw({ id, ifMatch, productPatch: patch })));
  }

  delete(id: string, ifMatch: string): Promise<void> {
    return call(() => this.api.deleteProduct({ id, ifMatch }));
  }

  /** Every matching product, newest first; pages are requested as you iterate. */
  list(filter: ProductFilter = {}): AsyncGenerator<v2.Product> {
    return pages(
      (cursor) => call(() => this.api.listProducts({ limit: filter.pageSize ?? 100, cursor, status: filter.status,
        category: filter.category, q: filter.q, currency: filter.currency })),
      (p) => p.data,
      (p) => p.page?.nextCursor);
  }
}

/** Orders (API v1). */
export class Orders {
  constructor(private readonly api: v1.OrdersApi) {}

  /**
   * Places an order exactly once: the `Idempotency-Key` (generated unless you pass one) is reused
   * by every retry. Store your own key with your record to stay safe across process restarts.
   */
  place(request: v1.CreateOrderRequest, idempotencyKey: string = randomUUID()): Promise<Versioned<v1.OrderResponse>> {
    return call(async () => versioned(await this.api.placeOrderRaw({ idempotencyKey, createOrderRequest: request })));
  }

  get(id: string): Promise<Versioned<v1.OrderResponse>> {
    return call(async () => versioned(await this.api.getOrderRaw({ id })));
  }

  /** Every matching order, newest first (lazy). */
  list(filter: Omit<v1.ListOrdersRequest, 'cursor' | 'limit'> = {}): AsyncGenerator<v1.OrderResponse> {
    return pages(
      (cursor) => call(() => this.api.listOrders({ ...filter, limit: 100, cursor })),
      (p) => p.data,
      (p) => p.page?.nextCursor);
  }
}

/** Entry point. Create one per base URL and share it. */
export class PartnerApi {
  /** Configuration for generated v1 APIs (`new v1.WebhooksApi(sdk.v1Config)`). */
  readonly v1Config: v1.Configuration;
  /** Configuration for generated v2 APIs. */
  readonly v2Config: v2.Configuration;
  readonly products: Products;
  readonly orders: Orders;

  constructor(o: PartnerApiOptions) {
    if (!o.baseUrl) throw new PartnerApiError('baseUrl is required');
    if (!o.tokens) throw new PartnerApiError('a token provider (clientCredentials or staticToken) is required');
    const fetchApi = pipeline({
      tokens: o.tokens,
      retry: o.retry ?? DEFAULT_RETRY,
      onDeprecation: o.onDeprecation ?? ((n) => console.warn(
        `Partner API: ${n.method} ${n.path} is deprecated (sunset ${n.sunset ?? 'unknown'}). Migration: ${n.link ?? 'n/a'}`)),
      fetch: o.fetch ?? fetch,
      sleep: o.sleep ?? ((ms) => new Promise((r) => setTimeout(r, ms))),
      userAgent: USER_AGENT,
    });
    const basePath = o.baseUrl.replace(/\/+$/, '');
    this.v1Config = new v1.Configuration({ basePath, fetchApi });
    this.v2Config = new v2.Configuration({ basePath, fetchApi });
    this.products = new Products(new v2.ProductsApi(this.v2Config));
    this.orders = new Orders(new v1.OrdersApi(this.v1Config));
  }
}

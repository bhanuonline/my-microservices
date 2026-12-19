/** Base of every error the SDK throws. */
export class PartnerApiError extends Error {
  override name = 'PartnerApiError';
}

/** One invalid field of a 400/422 problem. */
export interface FieldError {
  field: string;
  message: string;
}

/**
 * An RFC 9457 problem returned by the API. Branch on {@link ProblemError.errorCode} (stable,
 * catalogued), never on `detail` text.
 *
 * ```ts
 * try { await sdk.products.update(id, etag, patch); }
 * catch (e) { if (e instanceof ProblemError && e.is('GEN-412-001')) { ...reload and retry... } }
 * ```
 */
export class ProblemError extends PartnerApiError {
  override name = 'ProblemError';

  constructor(
    /** HTTP status. */
    readonly status: number,
    /** Catalogued error code, e.g. `PRD-404-001`. */
    readonly errorCode: string | undefined,
    readonly title: string | undefined,
    /** For humans, not for branching. */
    readonly detail: string | undefined,
    /** Quote to support; equals the request's `X-Request-Id`. */
    readonly traceId: string | undefined,
    readonly errors: FieldError[],
    /** Seconds from `Retry-After` (429, 503), if sent. */
    readonly retryAfterSeconds: number | undefined,
  ) {
    super(`${status} ${errorCode ?? ''}: ${detail ?? title ?? ''}${traceId ? ` (traceId ${traceId})` : ''}`);
  }

  /** @returns whether this problem has the given error code */
  is(code: string): boolean {
    return this.errorCode === code;
  }

  /** Builds a problem from any error response (problem+json or not). */
  static async from(response: Response): Promise<ProblemError> {
    let body: any = undefined;
    const text = await response.text().catch(() => '');
    try {
      body = text ? JSON.parse(text) : undefined;
    } catch {
      body = { detail: text };
    }
    const errors: FieldError[] = Array.isArray(body?.errors)
      ? body.errors.map((e: any) => ({ field: String(e.field), message: String(e.message) }))
      : [];
    return new ProblemError(response.status, body?.errorCode, body?.title, body?.detail, body?.traceId, errors,
      parseRetryAfter(response.headers.get('Retry-After')));
  }
}

/** @returns seconds to wait, from delta-seconds or an HTTP-date; undefined if absent or invalid */
export function parseRetryAfter(value: string | null): number | undefined {
  if (!value) return undefined;
  if (/^\d+$/.test(value.trim())) return Number(value.trim());
  const at = Date.parse(value);
  return Number.isNaN(at) ? undefined : Math.max(0, Math.ceil((at - Date.now()) / 1000));
}

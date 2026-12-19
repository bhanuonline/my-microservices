import { createHmac, timingSafeEqual } from 'node:crypto';
import { PartnerApiError } from './errors.js';

/** A delivery that is not authentic or not fresh: answer 400/401 and do not process it. */
export class InvalidSignatureError extends PartnerApiError {
  override name = 'InvalidSignatureError';
}

export interface WebhookHeaders {
  'webhook-id'?: string | null;
  'webhook-timestamp'?: string | null;
  'webhook-signature'?: string | null;
}

/**
 * Verifies a webhook delivery (Standard Webhooks). Pass the <b>raw</b> body, before JSON parsing.
 * During secret rotation the signature header carries several `v1,...` values; one match is enough.
 * Deliveries are at-least-once: deduplicate on `webhook-id` afterwards.
 *
 * @param secret          the endpoint secret (`whsec_...`)
 * @param headers         the three webhook headers
 * @param rawBody         exact request body
 * @param toleranceSeconds replay window (default 5 minutes)
 * @param nowSeconds      current time (for tests)
 * @throws InvalidSignatureError if missing, stale, or not signed with this secret
 */
export function verifyWebhook(secret: string, headers: WebhookHeaders, rawBody: string,
                              toleranceSeconds = 300, nowSeconds = Math.floor(Date.now() / 1000)): void {
  const id = headers['webhook-id'];
  const timestamp = headers['webhook-timestamp'];
  const signature = headers['webhook-signature'];
  if (!id || !timestamp || !signature) throw new InvalidSignatureError('Missing webhook headers');
  if (!/^\d+$/.test(timestamp.trim())) throw new InvalidSignatureError('Malformed webhook-timestamp');
  const ts = Number(timestamp.trim());
  if (Math.abs(nowSeconds - ts) > toleranceSeconds) throw new InvalidSignatureError('Timestamp outside the tolerance (replay?)');

  const key = Buffer.from(secret.startsWith('whsec_') ? secret.slice(6) : secret, 'base64');
  const expected = createHmac('sha256', key).update(`${id}.${ts}.${rawBody}`, 'utf8').digest();
  for (const candidate of signature.trim().split(/ +/)) {
    const [scheme, value] = candidate.split(',', 2);
    if (scheme !== 'v1' || !value) continue;
    const given = Buffer.from(value, 'base64');
    if (given.length === expected.length && timingSafeEqual(given, expected)) return;   // constant time
  }
  throw new InvalidSignatureError('No matching signature');
}

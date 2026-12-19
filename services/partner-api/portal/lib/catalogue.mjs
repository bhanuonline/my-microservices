// Parses the error catalogue table (docs/error-catalogue.md) into rows.
import { readFileSync } from 'node:fs';

const ROW = /^\|\s*([A-Z]{3}-\d{3}-\d{3})\s*\|\s*(\d{3})\s*\|\s*([a-z0-9-]+)\s*\|\s*(.*?)\s*\|\s*(.*?)\s*\|\s*$/;

export function errorCodes(file) {
  return readFileSync(file, 'utf8').split('\n').map((l) => l.match(ROW)).filter(Boolean)
    .map(([, code, status, slug, when, action]) => ({ code, status: Number(status), slug, when, action }));
}

/** Codes a response status can carry for an operation in the given domains (GEN/SEC always). */
export function codesFor(codes, status, domains) {
  const families = new Set(['GEN', 'SEC', ...domains]);
  return codes.filter((c) => String(c.status) === String(status) && families.has(c.code.slice(0, 3)));
}

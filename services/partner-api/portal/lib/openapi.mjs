// Reads an approved OpenAPI contract into plain data the page templates render.
// Nothing here knows about HTML.

import { readFileSync } from 'node:fs';

const METHODS = ['get', 'post', 'put', 'patch', 'delete'];

/** Error-code families that can appear for an operation, by tag (GEN and SEC apply everywhere). */
export const DOMAINS_BY_TAG = {
  Products: ['PRD'],
  Orders: ['ORD'],
  Reports: ['JOB'],
  'Product imports': ['JOB', 'IMP'],
  Webhooks: ['WHK'],
  Meta: [],
};

export function load(file) {
  return JSON.parse(readFileSync(file, 'utf8'));
}

/** Follows a local `$ref` (one level at a time, as often as needed). */
export function resolve(spec, node) {
  let n = node;
  for (let i = 0; n && n.$ref && i < 20; i++) {
    const parts = n.$ref.replace(/^#\//, '').split('/');
    n = parts.reduce((o, k) => o?.[k.replace(/~1/g, '/').replace(/~0/g, '~')], spec);
  }
  return n ?? {};
}

export function refName(node) {
  return node?.$ref ? node.$ref.split('/').pop() : undefined;
}

/** Scopes an operation needs (oauth2 requirement), [] for a public operation. */
function scopesOf(op, spec) {
  const security = op.security ?? spec.security ?? [];
  const oauth = security.find((s) => s.oauth2);
  return oauth ? oauth.oauth2 : [];
}

function isPublic(op, spec) {
  const security = op.security ?? spec.security;
  return Array.isArray(security) && security.length === 0;
}

/** Every operation, in contract order, grouped later by tag. */
export function operations(spec) {
  const ops = [];
  for (const [path, item] of Object.entries(spec.paths ?? {})) {
    for (const method of METHODS) {
      const op = item[method];
      if (!op) continue;
      const parameters = [...(item.parameters ?? []), ...(op.parameters ?? [])].map((p) => resolve(spec, p));
      const body = op.requestBody ? resolve(spec, op.requestBody) : undefined;
      const [mediaType, media] = body?.content ? Object.entries(body.content)[0] : [];
      ops.push({
        method: method.toUpperCase(),
        path,
        id: op.operationId ?? `${method}-${path}`,
        summary: op.summary ?? '',
        description: op.description ?? '',
        tag: op.tags?.[0] ?? 'Other',
        deprecated: !!op.deprecated,
        public: isPublic(op, spec),
        scopes: scopesOf(op, spec),
        parameters,
        body: body && { required: !!body.required, mediaType, schema: media?.schema, examples: media?.examples, example: media?.example },
        responses: Object.entries(op.responses ?? {}).map(([code, r]) => {
          const resp = resolve(spec, r);
          const [rType, rMedia] = resp.content ? Object.entries(resp.content)[0] : [];
          return {
            code,
            description: resp.description ?? '',
            mediaType: rType,
            schema: rMedia?.schema,
            headers: Object.keys(resp.headers ?? {}),
          };
        }),
      });
    }
  }
  return ops;
}

/** Tags in the order the contract declares them, followed by any used-but-undeclared ones. */
export function tags(spec, ops) {
  const declared = (spec.tags ?? []).map((t) => ({ name: t.name, description: t.description ?? '' }));
  const names = new Set(declared.map((t) => t.name));
  for (const op of ops) if (!names.has(op.tag)) { names.add(op.tag); declared.push({ name: op.tag, description: '' }); }
  return declared.filter((t) => ops.some((o) => o.tag === t.name));
}

/** Short type label: `string (uuid)`, `array of Product`, `Money`, `"A" | "B"`. */
export function typeLabel(spec, schema) {
  if (!schema) return '';
  const name = refName(schema);
  const s = resolve(spec, schema);
  if (name && (s.type === 'object' || s.properties)) return name;
  if (s.type === 'array') return `array of ${typeLabel(spec, s.items)}`;
  if (s.oneOf || s.anyOf) return (s.oneOf ?? s.anyOf).map((x) => typeLabel(spec, x)).join(' | ');
  const base = Array.isArray(s.type) ? s.type.filter((t) => t !== 'null').join(' | ') : (s.type ?? (s.properties ? 'object' : 'any'));
  return s.format ? `${base} (${s.format})` : base;
}

/** Human-readable constraints: enum, pattern, length, range, default. */
export function constraints(spec, schema) {
  const s = resolve(spec, schema);
  const out = [];
  if (s.enum) out.push(`one of ${s.enum.map((e) => `\`${e}\``).join(', ')}`);
  if (s.pattern) out.push(`pattern \`${s.pattern}\``);
  if (s.minLength !== undefined && s.minLength > 0) out.push(`min length ${s.minLength}`);
  if (s.maxLength !== undefined) out.push(`max length ${s.maxLength}`);
  if (s.minimum !== undefined) out.push(`≥ ${s.minimum}`);
  if (s.maximum !== undefined) out.push(`≤ ${s.maximum}`);
  if (s.minItems) out.push(`at least ${s.minItems} item(s)`);
  if (s.maxItems !== undefined) out.push(`at most ${s.maxItems} item(s)`);
  if (s.default !== undefined) out.push(`default \`${JSON.stringify(s.default)}\``);
  return out;
}

/**
 * Flattens a schema into rows (`price.amountMinor`, `items[].productId`) so nested bodies read
 * as one table. Cycles and very deep nesting stop at `depth`.
 */
export function fields(spec, schema, prefix = '', depth = 0, seen = new Set()) {
  const s = resolve(spec, schema);
  const name = refName(schema);
  if (!s || depth > 4 || (name && seen.has(name))) return [];
  const nextSeen = name ? new Set([...seen, name]) : seen;
  const rows = [];
  const required = new Set(s.required ?? []);
  for (const [prop, raw] of Object.entries(s.properties ?? {})) {
    const p = resolve(spec, raw);
    const path = prefix ? `${prefix}.${prop}` : prop;
    rows.push({
      name: path,
      type: typeLabel(spec, raw),
      required: required.has(prop),
      nullable: !!p.nullable || (Array.isArray(p.type) && p.type.includes('null')),
      readOnly: !!p.readOnly,
      description: p.description ?? raw.description ?? '',
      constraints: constraints(spec, raw),
      example: p.example,
    });
    if (p.type === 'object' || p.properties) {
      rows.push(...fields(spec, raw, path, depth + 1, nextSeen));
    } else if (p.type === 'array' && p.items) {
      const item = resolve(spec, p.items);
      if (item.type === 'object' || item.properties) rows.push(...fields(spec, p.items, `${path}[]`, depth + 1, nextSeen));
    }
  }
  return rows;
}

/** A plausible example: explicit examples first, else built from the schema. */
export function example(spec, schema, depth = 0) {
  const s = resolve(spec, schema);
  if (s.example !== undefined) return s.example;
  if (depth > 5) return undefined;
  if (s.enum) return s.enum[0];
  if (s.type === 'object' || s.properties) {
    const o = {};
    for (const [k, v] of Object.entries(s.properties ?? {})) {
      const r = resolve(spec, v);
      if (r.readOnly) continue;
      const e = example(spec, v, depth + 1);
      if (e !== undefined) o[k] = e;
    }
    return o;
  }
  if (s.type === 'array') {
    const e = example(spec, s.items, depth + 1);
    return e === undefined ? [] : [e];
  }
  switch (s.format) {
    case 'uuid': return '0b6c1d3e-6f4a-4c43-9d8e-2a1f6f0b1a03';
    case 'date-time': return '2026-12-18T10:15:30Z';
    case 'date': return '2026-12-18';
    case 'uri': return 'https://example.com';
    case 'email': return 'dev@example.com';
    default: break;
  }
  if (s.type === 'integer' || s.type === 'number') return s.minimum ?? 1;
  if (s.type === 'boolean') return true;
  if (s.type === 'string') return 'string';
  return undefined;
}

/** The request body example for an operation (named example first). */
export function requestExample(spec, op) {
  if (!op.body) return undefined;
  if (op.body.example !== undefined) return op.body.example;
  const named = op.body.examples && Object.values(op.body.examples)[0];
  if (named) return resolve(spec, named).value;
  return example(spec, op.body.schema);
}

/** A copy-paste curl command for an operation. */
export function curl(spec, op, baseUrl) {
  const path = op.path.replace(/\{(\w+)\}/g, (_, p) => {
    const param = op.parameters.find((x) => x.in === 'path' && x.name === p);
    const value = example(spec, param?.schema);
    return value === undefined || value === 'string' ? `{${p}}` : String(value);
  });
  const lines = [`curl -sS -X ${op.method} '${baseUrl}${path}'`];
  if (!op.public) lines.push(`  -H "Authorization: Bearer $TOKEN"`);
  lines.push(`  -H 'Accept: application/json'`);
  for (const p of op.parameters.filter((x) => x.in === 'header' && x.required)) {
    const value = p.name === 'Idempotency-Key' ? '$(uuidgen)' : p.name === 'If-Match' ? '"<etag>"' : '<value>';
    lines.push(p.name === 'Idempotency-Key' ? `  -H "Idempotency-Key: ${value}"` : `  -H '${p.name}: ${value}'`);
  }
  if (op.body) {
    lines.push(`  -H 'Content-Type: ${op.body.mediaType}'`);
    if (op.body.mediaType?.startsWith('multipart/')) {
      lines.push(`  -F 'file=@products.csv'`);
    } else {
      lines.push(`  -d '${JSON.stringify(requestExample(spec, op) ?? {}).replace(/'/g, "'\\''")}'`);
    }
  }
  return lines.join(' \\\n');
}

/** Required scopes are in the description too ("**Required scope:** ..."); strip that line, it's shown as a badge. */
export function descriptionWithoutScope(text) {
  return text.replace(/\n*\*\*Required scopes?:\*\*[^\n]*/g, '').trim();
}

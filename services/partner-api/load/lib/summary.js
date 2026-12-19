// End-of-test report: a Markdown table per operation (stdout + results/<scenario>-latest.md) and
// the raw k6 summary JSON (results/<scenario>-<runId>.json) for comparing runs.

const fmt = (v) => (v === undefined ? '–' : v < 10 ? v.toFixed(2) : v.toFixed(0));

export function summarize(data, scenario, runId) {
  const m = data.metrics;
  const secs = data.state.testRunDurationMs / 1000;
  const lines = [];
  lines.push(`## Partner API load test · ${scenario} · run ${runId}`, '');
  lines.push(`Duration ${secs.toFixed(0)} s · requests ${m.http_reqs?.values.count ?? 0} `
    + `(${fmt(m.http_reqs?.values.rate)}/s) · unexpected statuses ${((m.http_req_failed?.values.rate ?? 0) * 100).toFixed(2)} % `
    + `· checks ${((m.checks?.values.rate ?? 0) * 100).toFixed(2)} % · dropped iterations ${m.dropped_iterations?.values.count ?? 0}`, '');

  const ops = Object.keys(m).map((k) => k.match(/^http_req_duration\{op:(\w+)\}$/)?.[1]).filter(Boolean);
  if (ops.length) {
    lines.push('| operation | requests | p50 ms | p90 ms | p95 ms | p99 ms | max ms | SLO |', '|---|---:|---:|---:|---:|---:|---:|---|');
    for (const op of ops) {
      const d = m[`http_req_duration{op:${op}}`];
      const n = m[`http_reqs{op:${op}}`]?.values.count;
      const ok = Object.values(d.thresholds ?? {}).every((t) => t.ok);
      lines.push(`| ${op} | ${n ?? '–'} | ${fmt(d.values.med)} | ${fmt(d.values['p(90)'])} | ${fmt(d.values['p(95)'])} `
        + `| ${fmt(d.values['p(99)'])} | ${fmt(d.values.max)} | ${ok ? '✅' : '❌'} |`);
    }
    lines.push('');
  }

  const extras = ['patch_conflicts', 'rl_allowed', 'rl_limited', 'race_double_orders', 'race_lost_updates']
    .filter((k) => m[k]).map((k) => `${k}=${m[k].values.count}`);
  if (extras.length) lines.push(`Counters: ${extras.join(' · ')}`, '');

  const failed = [];
  for (const [name, metric] of Object.entries(m)) {
    for (const [expr, t] of Object.entries(metric.thresholds ?? {})) if (!t.ok) failed.push(`\`${name}\` ${expr}`);
  }
  lines.push(failed.length ? `**Thresholds broken:** ${failed.join(', ')}` : '**All thresholds met.**', '');

  const md = lines.join('\n');
  return {
    stdout: `\n${md}\n`,
    [`results/${scenario}-latest.md`]: md,
    [`results/${scenario}-${runId}.json`]: JSON.stringify(data, null, 1),
  };
}

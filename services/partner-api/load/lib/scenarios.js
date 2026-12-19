// Scenario catalogue. Pick one with -e SCENARIO=<name>; each sets its own executor and thresholds.
import { DURATION, RATE, SLO } from './config.js';

const TREND_STATS = ['avg', 'min', 'med', 'max', 'p(90)', 'p(95)', 'p(99)', 'count'];

/** Per-operation latency budgets + global error budget. */
function sloThresholds(scale = 1) {
  const t = {
    http_req_failed: ['rate<0.01'],        // < 1 % unexpected statuses (304/412/429 are declared expected where they are)
    checks: ['rate>0.99'],
    dropped_iterations: ['count<10'],      // the service kept up with the arrival rate
  };
  for (const [op, b] of Object.entries(SLO)) {
    t[`http_req_duration{op:${op}}`] = [`p(95)<${b.p95 * scale}`, `p(99)<${b.p99 * scale}`];
    t[`http_reqs{op:${op}}`] = ['count>=0'];   // only so the summary can show a count per operation
  }
  return t;
}

/** Arrival-rate executors: k6 starts RATE iterations/s whatever the latency (an open model, like real traffic). */
function ramping(stages, maxVUs) {
  return { executor: 'ramping-arrival-rate', startRate: RATE, timeUnit: '1s', stages,
    preAllocatedVUs: Math.max(10, RATE), maxVUs, exec: 'mixed' };
}

function arrival(rate, duration) {
  return { executor: 'constant-arrival-rate', rate, timeUnit: '1s', duration,
    preAllocatedVUs: Math.max(10, rate), maxVUs: Math.max(50, rate * 4), exec: 'mixed' };
}

export const SCENARIOS = {
  // Every operation once: does the script work against this deployment?
  smoke: {
    scenarios: { smoke: { executor: 'per-vu-iterations', vus: 1, iterations: 3, exec: 'everyOp' } },
    thresholds: { checks: ['rate==1'], http_req_failed: ['rate==0'] },
  },
  // Expected peak traffic, steady: the SLOs must hold.
  load: {
    scenarios: { load: arrival(RATE, DURATION) },
    thresholds: sloThresholds(),
  },
  // Step up past the expected peak to find the knee (where latency or errors take off).
  // Expected to break the SLOs eventually: read the summary, not just the exit code.
  stress: {
    scenarios: { stress: ramping([
      { target: RATE * 2, duration: '1m' }, { target: RATE * 2, duration: '1m' },
      { target: RATE * 4, duration: '1m' }, { target: RATE * 4, duration: '1m' },
      { target: RATE * 8, duration: '1m' }, { target: RATE * 8, duration: '1m' },
    ], RATE * 16) },
    thresholds: sloThresholds(),
  },
  // Sudden burst (a partner's batch job starting): latency may rise, errors must not, and it must recover.
  spike: {
    scenarios: { spike: ramping([
      { target: RATE, duration: '30s' }, { target: RATE * 6, duration: '10s' }, { target: RATE * 6, duration: '30s' },
      { target: RATE, duration: '10s' }, { target: RATE, duration: '1m' },
    ], RATE * 12) },
    thresholds: { ...sloThresholds(3), dropped_iterations: ['count<100'] },
  },
  // Long and moderate: leaks (memory, connections, idempotency/table growth) show up as drift.
  soak: {
    scenarios: { soak: arrival(Math.max(1, Math.round(RATE / 2)), __ENV.DURATION || '30m') },
    thresholds: sloThresholds(),
  },
  // Rate limiter under load: a 60/min partner sending 5/s for 60 s. Must reject the excess with
  // a proper 429 and must not let through more than the plan allows.
  ratelimit: {
    scenarios: { ratelimit: { executor: 'constant-arrival-rate', rate: 5, timeUnit: '1s', duration: '60s',
      preAllocatedVUs: 10, maxVUs: 20, exec: 'rateLimited' } },
    thresholds: {
      checks: ['rate==1'],
      rl_allowed: ['count<=125'],          // burst 60 + 1/s × 60 s, + a little for timing at the edges
      rl_limited: ['count>=150'],          // ~300 sent: most of the excess must be rejected
      http_req_failed: ['rate==0'],        // 429 is declared expected here; anything else is a failure
    },
  },
  // Concurrency guarantees under parallel requests (http.batch sends them simultaneously):
  // one Idempotency-Key → one order; one ETag → one winning write.
  races: {
    scenarios: { races: { executor: 'per-vu-iterations', vus: 5, iterations: 10, exec: 'races' } },
    thresholds: { checks: ['rate==1'], race_double_orders: ['count==0'], race_lost_updates: ['count==0'] },
  },
};

export { TREND_STATS };

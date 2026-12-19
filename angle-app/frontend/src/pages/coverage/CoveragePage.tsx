import { CoverageOverview, CoverageRow, getCoverage } from '../../api/coverage'
import PageState from '../../components/PageState'
import { useApi } from '../../hooks/useApi'
import { backendUrl } from '../../lib/backend'
import { fmtDate, parseDate } from '../../lib/format'
import './coverage.css'

/** React port of templates/coverage/index.html (candle_history coverage per instrument × interval). */
export default function CoveragePage() {
  const { data, error, reload } = useApi(getCoverage)
  return (
    <PageState data={data} error={error} reload={reload} what="coverage">
      {(d) => <Coverage d={d} />}
    </PageState>
  )
}

const INTERVAL_LABEL: Record<string, string> = {
  ONE_DAY: '1D',
  ONE_HOUR: '1H',
  FIFTEEN_MINUTE: '15m',
  FIVE_MINUTE: '5m',
  ONE_MINUTE: '1m'
}

const STATUS_LABEL: Record<string, string> = {
  OK: '✅ OK',
  STALE: '⚠️ STALE',
  OLD: '🕐 OLD',
  MISSING: '❌ MISSING'
}

function Coverage({ d }: { d: CoverageOverview }) {
  // /jobs is still a Thymeleaf page → full navigation.
  const jobs = backendUrl('/jobs')
  return (
    <>
      <div className="cv-head">
        <div>
          <h1>Candle Coverage</h1>
          <p className="sub">
            Per-instrument, per-interval data coverage in <code>candle_history</code>.
          </p>
        </div>
        <a href={jobs} className="cv-btn">↗ Run Backfill</a>
      </div>

      <div className="cv-stats">
        <Stat cls="ok" label="Up to Date" value={d.ok} hint="≤ 1 day behind" />
        <Stat cls="stale" label="Stale" value={d.stale} hint="2–5 days behind" />
        <Stat cls="old" label="Old" value={d.old} hint="6–30 days behind" />
        <Stat cls="missing" label="Missing" value={d.missing} hint="> 30 days or no data" />
      </div>

      <div className="cv-legend">
        <span className="cv-badge ok">✅ OK</span> ≤ 1 day behind &nbsp;&nbsp;
        <span className="cv-badge stale">⚠️ STALE</span> 2–5 days &nbsp;&nbsp;
        <span className="cv-badge old">🕐 OLD</span> 6–30 days &nbsp;&nbsp;
        <span className="cv-badge missing">❌ MISSING</span> &gt; 30 days or no data
      </div>

      {d.rows.length === 0 ? (
        <div className="cv-empty">No candle data found. Run a backfill job first.</div>
      ) : (
        <div className="cv-table-wrap">
          <table className="cv-table">
            <thead>
              <tr>
                <th>Symbol</th>
                <th>Exchange</th>
                <th>Interval</th>
                <th>First Bar</th>
                <th>Latest Bar</th>
                <th className="num">Days Behind</th>
                <th className="num">Candles</th>
                <th>Status</th>
                <th>Coverage Bar</th>
              </tr>
            </thead>
            <tbody>
              {d.rows.map((r) => (
                <Row key={`${r.symbolToken}-${r.intervalType}`} r={r} today={d.today} />
              ))}
            </tbody>
          </table>
        </div>
      )}

      <div className="cv-footer">
        Data as of <b>{fmtDate(d.today)}</b>. Refresh page to reload. &nbsp;|&nbsp; <a href={jobs}>↗ Run backfill to fill gaps</a>
      </div>
    </>
  )
}

function Stat({ cls, label, value, hint }: { cls: string; label: string; value: number; hint: string }) {
  return (
    <div className={`cv-stat ${cls}`}>
      <div className="lbl">{label}</div>
      <div className="val">{value}</div>
      <div className="hint">{hint}</div>
    </div>
  )
}

const DAY_MS = 86_400_000
const daysBetween = (a: string, b: string) => Math.round((parseDate(b).getTime() - parseDate(a).getTime()) / DAY_MS)

/** % of the span first bar → today that is covered (first bar → latest bar). */
function coveragePct(r: CoverageRow, today: string): number {
  if (!r.firstDate || !r.latestDate) return 0
  const total = daysBetween(r.firstDate, today)
  if (total <= 0) return 100
  return Math.max(0, Math.min(100, Math.round((daysBetween(r.firstDate, r.latestDate) * 100) / total)))
}

function Row({ r, today }: { r: CoverageRow; today: string }) {
  const status = r.status.toLowerCase()
  const behindCls = r.daysBehind <= 1 ? 'good' : r.daysBehind <= 5 ? 'warn' : 'bad'
  return (
    <tr className={`cv-row ${r.enabled ? '' : 'disabled'}`.trim()}>
      <td>
        <span className="cv-symbol">{r.symbol}</span>
        {!r.enabled && <span className="cv-disabled-tag">disabled</span>}
      </td>
      <td>
        <span className="cv-exch">{r.exchange}</span>
      </td>
      <td>
        <span className={`cv-interval ${r.intervalType.toLowerCase()}`}>{INTERVAL_LABEL[r.intervalType] ?? r.intervalType}</span>
      </td>
      <td className="mono small">{fmtDate(r.firstDate)}</td>
      <td className="mono small">{fmtDate(r.latestDate)}</td>
      <td className={`num ${behindCls}`}>{r.daysBehind >= 9999 ? '—' : `${r.daysBehind}d`}</td>
      <td className="num mono small">{r.candleCount > 0 ? r.candleCount : '—'}</td>
      <td>
        <span className={`cv-badge ${status}`}>{STATUS_LABEL[r.status] ?? r.status}</span>
      </td>
      <td className="cv-bar-cell">
        <div className="cv-bar-track">
          <div className={`cv-bar-fill ${r.firstDate ? status : 'missing'}`} style={{ width: `${coveragePct(r, today)}%` }} />
        </div>
      </td>
    </tr>
  )
}

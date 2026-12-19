import { getScreener, rescan, ScreenerOverview, ScreenerRow } from '../../api/screener'
import { ActionButton, ActionProvider } from '../../components/actions'
import PageState from '../../components/PageState'
import { useApi } from '../../hooks/useApi'
import { backendUrl } from '../../lib/backend'
import { fmtDateTime } from '../../lib/format'
import './screener.css'

/** React port of templates/screener/index.html (daily F&O trend screener). */
export default function ScreenerPage() {
  const { data, error, reload } = useApi(getScreener)
  return (
    <PageState data={data} error={error} reload={reload} what="screener">
      {(d) => (
        <ActionProvider onDone={reload}>
          <Screener d={d} />
        </ActionProvider>
      )}
    </PageState>
  )
}

function Screener({ d }: { d: ScreenerOverview }) {
  return (
    <>
      <div className="sc-head">
        <div>
          <h1>F&amp;O Screener</h1>
          <p className="sub">Daily candle scan — ADX, RSI, EMA200 trend alignment. Higher score = stronger setup.</p>
        </div>
        <div className="sc-head-right">
          <span className="sc-scanned">Scanned: {fmtDateTime(d.lastScannedAt)}</span>
          <ActionButton run={rescan} variant="plain" className="sc-btn sc-btn-primary">
            ↻ Re-scan
          </ActionButton>
        </div>
      </div>

      {d.stale && (
        <div className="sc-stale">
          Cache is older than 15 minutes. Click <b>Re-scan</b> to get fresh data.
        </div>
      )}

      <div className="sc-stats">
        <Stat cls="ready" label="Strong Setup" value={d.ready} hint="Score ≥ 4" />
        <Stat cls="decent" label="Developing" value={d.decent} hint="Score = 3" />
        <Stat cls="weak" label="Weak / Ranging" value={d.weak} hint="Score ≤ 2" />
        {d.errors > 0 && <Stat cls="err" label="Data Errors" value={d.errors} hint="No data" />}
      </div>

      <div className="sc-legend">
        <span className="sc-dot pass" /> ADX &gt; 25 <span className="sc-dot pass ml" /> Close &gt; EMA200{' '}
        <span className="sc-dot pass ml" /> EMA50 &gt; EMA200 <span className="sc-dot pass ml" /> RSI 40–65{' '}
        <span className="sc-dot pass ml" /> Open Signal{' '}
        <span className="ml2">Each criterion = +1 point &nbsp;|&nbsp; Max score = 6</span>
      </div>

      {d.rows.length === 0 ? (
        <div className="sc-empty">
          No instruments found. Add instruments via <a href={backendUrl('/admin/instruments')}>Admin → Instruments</a>.
        </div>
      ) : (
        <div className="sc-table-wrap">
          <table className="sc-table">
            <thead>
              <tr>
                <th>Score</th>
                <th>Symbol</th>
                <th>Exch</th>
                <th>Trend</th>
                <th className="num">Last Close</th>
                <th className="num">EMA50</th>
                <th className="num">EMA200</th>
                <th className="num">RSI(14)</th>
                <th className="num">ADX(14)</th>
                <th className="num">ATR(14)</th>
                <th>Lot</th>
                <th>Criteria</th>
                <th>Signal</th>
              </tr>
            </thead>
            <tbody>
              {d.rows.map((r) => (
                <Row key={r.symbolToken} r={r} />
              ))}
            </tbody>
          </table>
        </div>
      )}

      <Guide />
    </>
  )
}

function Stat({ cls, label, value, hint }: { cls: string; label: string; value: number; hint: string }) {
  return (
    <div className={`sc-stat ${cls}`}>
      <div className="lbl">{label}</div>
      <div className="val">{value}</div>
      <div className="hint">{hint}</div>
    </div>
  )
}

const v = (n: number | null) => (n != null ? n : '—')

function Dot({ pass, title }: { pass: boolean; title: string }) {
  return <span className={`sc-dot ${pass ? 'pass' : 'fail'}`} title={title} />
}

function Row({ r }: { r: ScreenerRow }) {
  const ok = r.error == null
  const cls = `sc-row${ok ? '' : ' sc-error-row'}${r.score >= 4 ? ' sc-highlight' : ''}`
  return (
    <tr className={cls}>
      <td>{ok ? <span className={`sc-score s${r.score}`}>{r.score}/6</span> : <span className="sc-score s0">—</span>}</td>
      <td className="bold">{r.symbol}</td>
      <td>
        <span className="sc-exch">{r.exchange}</span>
      </td>
      <td>
        {ok && r.trendBias ? (
          <span className={`sc-trend ${r.trendBias.toLowerCase()}`}>{r.trendBias}</span>
        ) : (
          <span className="sc-trend neutral">—</span>
        )}
      </td>
      <td className="num mono">{v(r.lastClose)}</td>
      <td className="num mono muted">{v(r.ema50)}</td>
      <td className="num mono muted">{v(r.ema200)}</td>
      {r.rsi != null ? (
        <td className={`num mono ${r.rsiHealthy ? 'pass-val' : 'warn-val'}`}>{r.rsi}</td>
      ) : (
        <td className="num muted">—</td>
      )}
      {r.adx != null ? (
        <td className={`num mono ${r.adxStrong ? 'pass-val' : 'muted'}`}>{r.adx}</td>
      ) : (
        <td className="num muted">—</td>
      )}
      <td className="num mono muted">{v(r.atr)}</td>
      <td className="muted small">{r.lotSize}</td>
      <td className="sc-criteria">
        {ok ? (
          <span>
            <Dot pass={r.adxStrong} title="ADX > 25" />
            <Dot pass={r.aboveEma200} title="Close > EMA200" />
            <Dot pass={r.emaCross} title="EMA50 > EMA200" />
            <Dot pass={r.rsiHealthy} title="RSI 40-65" />
            <Dot pass={r.hasSignal} title="Open signal" />
          </span>
        ) : (
          <span className="sc-err-msg">{r.error}</span>
        )}
      </td>
      <td>
        {r.openSignals > 0 ? <span className="sc-sig-badge">{r.openSignals} OPEN</span> : <span className="muted small">—</span>}
      </td>
    </tr>
  )
}

const GUIDE: [string, string][] = [
  ['Score 5–6', 'Strong setup. All trend filters aligned. Prioritise these for trade entry this week.'],
  ['Score 3–4', 'Developing setup. Watch for entry trigger on lower timeframe (15m/1h breakout).'],
  ['Score 0–2', 'Ranging or weak. Avoid directional trades. Options sellers may find theta plays here.'],
  ['ATR value', 'Daily ATR = expected daily move. Use to set stop loss and check if risk is within your budget per lot.']
]

function Guide() {
  return (
    <div className="sc-guide">
      <div className="sc-guide-title">How to use this screener</div>
      <div className="sc-guide-grid">
        {GUIDE.map(([label, desc]) => (
          <div key={label} className="sc-guide-item">
            <div className="sc-guide-label">{label}</div>
            <div className="sc-guide-desc">{desc}</div>
          </div>
        ))}
      </div>
    </div>
  )
}

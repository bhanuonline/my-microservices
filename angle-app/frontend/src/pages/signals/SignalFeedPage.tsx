import { FormEvent, useCallback, useEffect, useState } from 'react'
import { useSearchParams } from 'react-router-dom'
import { getSignalOverview, Signal, SignalFilters, SignalOverview } from '../../api/signals'
import PageState from '../../components/PageState'
import { useApi } from '../../hooks/useApi'
import './signals-feed.css'

/**
 * React port of templates/signals/feed.html (also the "ORB Report" = ?source=ORB).
 * Filters live in the URL; polls at the server's auto-refresh interval.
 */
export default function SignalFeedPage() {
  const [params, setParams] = useSearchParams()
  const filters: SignalFilters = {
    token: params.get('token') ?? '',
    status: params.get('status') ?? '',
    source: params.get('source') ?? '',
    hours: params.get('hours') ?? ''
  }
  const key = `${filters.token}|${filters.status}|${filters.source}|${filters.hours}`
  const [pollMs, setPollMs] = useState<number | undefined>(undefined)
  const fetcher = useCallback(() => getSignalOverview(filters), [key])
  const { data, error, reload } = useApi(fetcher, { pollMs })

  useEffect(() => {
    if (data && data.autoRefresh > 0) setPollMs(data.autoRefresh * 1000)
  }, [data?.autoRefresh])

  const apply = (f: SignalFilters) => {
    const next = new URLSearchParams()
    Object.entries(f).forEach(([k, v]) => v && next.set(k, v))
    setParams(next)
  }

  return (
    <div className="sf-page">
      <PageState data={data} error={error} reload={reload} what="signals">
        {(d) => <Feed d={d} onApply={apply} />}
      </PageState>
    </div>
  )
}

function Feed({ d, onApply }: { d: SignalOverview; onApply: (f: SignalFilters) => void }) {
  return (
    <>
      <div className="head">
        <div>
          <h1>{d.selSource === 'ORB' ? 'ORB Report' : 'Signal Feed'}</h1>
          <p>Consensus signals across all tracked instruments. Auto-updates every {d.autoRefresh} sec.</p>
        </div>
        <div className="refresh-info">Auto-refresh · {d.autoRefresh}s</div>
      </div>

      <div className="stats" style={{ gridTemplateColumns: 'repeat(6, 1fr)' }}>
        <Stat cls="open" lbl="Open" val={d.statsOpen} />
        <Stat cls="won" lbl="Target hit" val={d.statsWon} />
        <Stat cls="lost" lbl="Stop hit" val={d.statsLost} />
        <Stat cls="exp" lbl="Expired" val={d.statsExp} />
        <Stat cls="wr" lbl="Win rate" val={`${d.winRate}%`} />
        <Stat cls="wr" lbl="AI agrees" val={d.aiTotal === 0 ? '—' : `${d.aiAgreeRate}%`} />
      </div>

      <Filters key={`${d.selToken}|${d.selStatus}|${d.selSource}|${d.hours}`} d={d} onApply={onApply} />

      {d.signals.length === 0 ? (
        <div className="empty">
          No signals in the last {d.hours} hours matching your filter. Try loosening the filter, or wait for the next
          candle close.
        </div>
      ) : (
        d.signals.map((s) => <SignalCard key={s.id} s={s} />)
      )}
    </>
  )
}

function Stat({ cls, lbl, val }: { cls: string; lbl: string; val: number | string }) {
  return (
    <div className={`stat ${cls}`}>
      <div className="lbl">{lbl}</div>
      <div className="val">{val}</div>
    </div>
  )
}

function Filters({ d, onApply }: { d: SignalOverview; onApply: (f: SignalFilters) => void }) {
  const [f, setF] = useState<SignalFilters>({
    token: d.selToken,
    status: d.selStatus,
    source: d.selSource,
    hours: String(d.hours)
  })
  const set = (k: keyof SignalFilters) => (e: { target: { value: string } }) => setF({ ...f, [k]: e.target.value })
  const submit = (e: FormEvent) => {
    e.preventDefault()
    onApply(f)
  }
  return (
    <form className="filters" onSubmit={submit}>
      <label>
        Instrument
        <select value={f.token} onChange={set('token')}>
          <option value="">All</option>
          {d.instruments.map((i) => (
            <option key={i.symbolToken} value={i.symbolToken}>{i.symbol}</option>
          ))}
        </select>
      </label>
      <label>
        Status
        <select value={f.status} onChange={set('status')}>
          <option value="">All</option>
          <option value="OPEN">Open only</option>
          <option value="HIT_TARGET">Target hit</option>
          <option value="HIT_STOP">Stop hit</option>
          <option value="EXPIRED">Expired</option>
        </select>
      </label>
      <label>
        Source
        <select value={f.source} onChange={set('source')}>
          <option value="">All</option>
          <option value="CONSENSUS">Consensus only</option>
          <option value="AI">AI only</option>
          <option value="ORB">ORB only</option>
        </select>
      </label>
      <label>
        Last (hours)
        <input type="number" min={1} max={720} value={f.hours} onChange={set('hours')} style={{ width: 80 }} />
      </label>
      <button type="submit" className="apply">Apply</button>
    </form>
  )
}

const d1 = (v: number) => v.toFixed(1)
const d2 = (v: number) => v.toFixed(2)
const MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec']
const two = (n: number) => String(n).padStart(2, '0')

/** "09:20 · 26 Sep" */
function whenLabel(iso: string) {
  const t = new Date(iso)
  return `${two(t.getHours())}:${two(t.getMinutes())} · ${two(t.getDate())} ${MONTHS[t.getMonth()]}`
}

function SignalCard({ s }: { s: Signal }) {
  const action = s.action.toLowerCase()
  return (
    <div className={`card ${action}`}>
      <div>
        <span className={`badge ${action}`}>{s.action}</span>
      </div>
      <div className="body">
        <div className="sym">
          <span>{s.symbol} · {s.intervalType}</span>
          <span className={`src ${s.source}`}>{s.source === 'AI' ? 'AI' : 'Consensus'}</span>
          {s.source === 'AI' && s.aiConfidence && (
            <span className={`conf ${s.aiConfidence.toLowerCase()}`}>{s.aiConfidence}</span>
          )}
        </div>
        <div className="row">
          Entry <b>{s.entry}</b> &nbsp;·&nbsp; Target <b>{s.target}</b> &nbsp;·&nbsp; Stop <b>{s.stop}</b>
          {s.trailUpdates > 0 && (
            <span style={{ marginLeft: 8, fontSize: 11, color: 'var(--info)', fontWeight: 600 }}>
              · trailed {s.trailUpdates}× from {s.originalStop}
            </span>
          )}
        </div>
        {s.source === 'ORB' && s.adx != null && (
          <div className="row indicator-row">
            <span className="ind-chip">ADX <b>{d1(s.adx)}</b></span>
            {s.plusDi != null && <span className="ind-chip">+DI <b>{d1(s.plusDi)}</b></span>}
            {s.minusDi != null && <span className="ind-chip">−DI <b>{d1(s.minusDi)}</b></span>}
            {s.rsi != null && <span className="ind-chip">RSI <b>{d1(s.rsi)}</b></span>}
            {s.atr != null && <span className="ind-chip">ATR <b>{d2(s.atr)}</b></span>}
            {s.macdLine != null && <span className="ind-chip">MACD <b>{d2(s.macdLine)}</b></span>}
            {s.macdSignal != null && <span className="ind-chip">Sig <b>{d2(s.macdSignal)}</b></span>}
            {s.macdHistogram != null && (
              <span className={`ind-chip hist-${s.macdHistogram >= 0 ? 'up' : 'down'}`}>
                Hist <b>{s.macdHistogram >= 0 ? '+' : ''}{d2(s.macdHistogram)}</b>
              </span>
            )}
          </div>
        )}
        {s.source === 'CONSENSUS' && s.agreedCount > 0 && (
          <div className="row">
            Agreed by <b>{s.agreedCount}</b> strategies{s.agreedStrategies ? ` — ${s.agreedStrategies}` : ''}
          </div>
        )}
        {s.source === 'AI' && s.aiRationale && <div className="ai-rationale">💬 {s.aiRationale}</div>}
        {s.status === 'HIT_TARGET' && (
          <div className="outcome-line win">
            ✅ Target hit at {s.closedPrice} · {s.profitPoints} pts ({s.profitPercent}%)
          </div>
        )}
        {s.status === 'HIT_STOP' && (
          <div className="outcome-line loss">
            ❌ Stop hit at {s.closedPrice} · {s.profitPoints} pts ({s.profitPercent}%)
          </div>
        )}
        {s.status === 'EXPIRED' && <div className="outcome-line">⏱️ Expired without hit</div>}
      </div>
      <div style={{ textAlign: 'right' }}>
        <div className={`status ${s.status}`}>{s.status}</div>
        <div style={{ fontSize: 11, color: 'var(--faint)', marginTop: 6 }}>{whenLabel(s.createdAt)}</div>
      </div>
    </div>
  )
}

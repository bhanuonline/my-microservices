import { FormEvent, useCallback, useRef, useState } from 'react'
import {
  createSession,
  CreateSession,
  Direction,
  getSession,
  getStrategies,
  listSessions,
  manualEnter,
  manualExit,
  SessionSnapshot,
  stopSession
} from '../../api/paper'
import PageState from '../../components/PageState'
import { apiErrorText } from '../../components/useSubmit'
import { useApi } from '../../hooks/useApi'
import './paper.css'

/** React port of templates/paper/sessions.html. List and detail poll every 3 s. */
export default function PaperSessionsPage() {
  const strategies = useApi(getStrategies)
  const sessions = useApi(listSessions, { pollMs: 3000 })
  const [activeId, setActiveId] = useState<string | null>(null)
  const detailRef = useRef<HTMLElement>(null)

  const inspect = (id: string) => {
    setActiveId(id)
    setTimeout(() => detailRef.current?.scrollIntoView({ behavior: 'smooth' }), 100)
  }

  return (
    <div className="pt-page">
      <div className="pt-head">
        <h1>Paper Trading</h1>
        <p className="sub">
          Run strategies against live or historical data without risking real capital. Trades save to DB automatically.
        </p>
      </div>

      <section className="pt-card">
        <h2>New Session</h2>
        <PageState data={strategies.data} error={strategies.error} reload={strategies.reload} what="strategies">
          {(list) => (
            <NewSessionForm
              strategies={list}
              onCreated={(s) => {
                sessions.reload()
                inspect(s.sessionId)
              }}
            />
          )}
        </PageState>
      </section>

      <section className="pt-card">
        <div className="pt-card-head">
          <h2>Sessions</h2>
          <span className="pt-pulse" title="Auto-refreshing every 3 s" />
        </div>
        <PageState data={sessions.data} error={sessions.error} reload={sessions.reload} what="sessions">
          {(list) => (
            <SessionsTable
              sessions={list}
              activeId={activeId}
              onInspect={inspect}
              onStop={async (id) => {
                try {
                  await stopSession(id)
                } catch (e) {
                  window.alert(apiErrorText(e))
                }
                sessions.reload()
              }}
            />
          )}
        </PageState>
      </section>

      {activeId && (
        <section className="pt-card" ref={detailRef}>
          <SessionDetail key={activeId} id={activeId} onChanged={sessions.reload} />
        </section>
      )}
    </div>
  )
}

// ── New session ────────────────────────────────────────────────────────

const SOURCES = [
  { value: 'replay-nifty-csv', label: 'Replay — Nifty CSV' },
  { value: 'angel-live', label: 'Angel Live' },
  { value: 'angel-historical-replay', label: 'Angel Historical Replay' }
]

function NewSessionForm({ strategies, onCreated }: { strategies: string[]; onCreated: (s: SessionSnapshot) => void }) {
  const [f, setF] = useState({
    strategyName: strategies[0] ?? '',
    sourceType: 'replay-nifty-csv',
    candlesPerSecond: '50',
    symbolToken: '',
    exchange: 'NSE',
    interval: 'ONE_DAY',
    warmupCandles: '100',
    pollIntervalSeconds: '30',
    from: '',
    to: ''
  })
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const set = (k: keyof typeof f) => (e: { target: { value: string } }) => setF({ ...f, [k]: e.target.value })

  const src = f.sourceType
  const isCsv = src === 'replay-nifty-csv'
  const isLive = src === 'angel-live'
  const isHist = src === 'angel-historical-replay'

  const submit = async (e: FormEvent) => {
    e.preventDefault()
    // Same body shape as the old page: only the fields for the chosen source.
    const num = (s: string) => Number(s) || undefined
    const str = (s: string) => s.trim() || undefined
    const body: CreateSession = { strategyName: f.strategyName, sourceType: src }
    if (!isLive) body.candlesPerSecond = num(f.candlesPerSecond)
    if (!isCsv) {
      body.symbolToken = str(f.symbolToken)
      body.exchange = str(f.exchange)
      body.interval = str(f.interval)
    }
    if (isLive) {
      body.warmupCandles = num(f.warmupCandles)
      body.pollIntervalSeconds = num(f.pollIntervalSeconds)
    }
    if (isHist) {
      body.from = str(f.from)
      body.to = str(f.to)
    }
    setBusy(true)
    setError(null)
    try {
      onCreated(await createSession(body))
    } catch (err) {
      setError(apiErrorText(err))
    } finally {
      setBusy(false)
    }
  }

  return (
    <>
      <form className="pt-form" onSubmit={submit}>
        <label>
          Strategy
          <select value={f.strategyName} onChange={set('strategyName')}>
            {strategies.map((s) => (
              <option key={s} value={s}>{s}</option>
            ))}
          </select>
        </label>
        <label>
          Source
          <select value={src} onChange={set('sourceType')}>
            {SOURCES.map((s) => (
              <option key={s.value} value={s.value}>{s.label}</option>
            ))}
          </select>
        </label>
        {(isCsv || isHist) && (
          <label>
            Speed (candles/sec)
            <input type="number" min={1} max={500} value={f.candlesPerSecond} onChange={set('candlesPerSecond')} />
          </label>
        )}
        {!isCsv && (
          <>
            <label>
              Symbol Token
              <input type="text" placeholder="e.g. 99926000" value={f.symbolToken} onChange={set('symbolToken')} />
            </label>
            <label>
              Exchange
              <select value={f.exchange} onChange={set('exchange')}>
                {['NSE', 'BSE', 'NFO', 'MCX'].map((x) => (
                  <option key={x} value={x}>{x}</option>
                ))}
              </select>
            </label>
            <label>
              Interval
              <select value={f.interval} onChange={set('interval')}>
                <option value="ONE_MINUTE">1 min</option>
                <option value="FIVE_MINUTE">5 min</option>
                <option value="FIFTEEN_MINUTE">15 min</option>
                <option value="THIRTY_MINUTE">30 min</option>
                <option value="ONE_HOUR">1 hour</option>
                <option value="ONE_DAY">Daily</option>
              </select>
            </label>
          </>
        )}
        {isLive && (
          <>
            <label>
              Warmup candles
              <input type="number" min={0} value={f.warmupCandles} onChange={set('warmupCandles')} />
            </label>
            <label>
              Poll interval (sec)
              <input type="number" min={5} value={f.pollIntervalSeconds} onChange={set('pollIntervalSeconds')} />
            </label>
          </>
        )}
        {isHist && (
          <>
            <label>
              From date
              <input type="date" value={f.from} onChange={set('from')} />
            </label>
            <label>
              To date
              <input type="date" value={f.to} onChange={set('to')} />
            </label>
          </>
        )}
        <button type="submit" className="pt-btn primary" style={{ alignSelf: 'end' }} disabled={busy || !f.strategyName}>
          {busy ? 'Starting…' : '▶ Start Session'}
        </button>
      </form>
      {error && <div className="pt-error">{error}</div>}
    </>
  )
}

// ── Sessions list ──────────────────────────────────────────────────────

function SessionsTable({
  sessions,
  activeId,
  onInspect,
  onStop
}: {
  sessions: SessionSnapshot[]
  activeId: string | null
  onInspect: (id: string) => void
  onStop: (id: string) => void
}) {
  if (!sessions.length) return <div className="pt-empty">No sessions yet — start one above.</div>
  const sorted = [...sessions].sort((a, b) => Number(b.status === 'RUNNING') - Number(a.status === 'RUNNING'))
  return (
    <table className="pt-table">
      <thead>
        <tr>
          <th>ID</th>
          <th>Strategy</th>
          <th>Source</th>
          <th>Status</th>
          <th>Candles</th>
          <th>Trades</th>
          <th>Net P&amp;L</th>
          <th />
        </tr>
      </thead>
      <tbody>
        {sorted.map((s) => (
          <tr key={s.sessionId} className={s.sessionId === activeId ? 'pt-row-active' : ''}>
            <td className="mono small">{s.sessionId.substring(0, 8)}…</td>
            <td>{s.strategyName}</td>
            <td className="muted small" title={s.sourceName}>{shortSrc(s.sourceName)}</td>
            <td><Badge map={STATUS} v={s.status} /></td>
            <td className="mono">{s.candleCount}</td>
            <td className="mono">{s.totalTrades}</td>
            <td className={`mono ${pnlCls(s.netPnl)}`}>{pnlFmt(s.netPnl)}</td>
            <td className="pt-actions">
              <button type="button" className="pt-btn sm" onClick={() => onInspect(s.sessionId)}>Inspect</button>
              {s.status === 'RUNNING' && (
                <button type="button" className="pt-btn sm danger" onClick={() => onStop(s.sessionId)}>Stop</button>
              )}
            </td>
          </tr>
        ))}
      </tbody>
    </table>
  )
}

// ── Session detail ─────────────────────────────────────────────────────

function SessionDetail({ id, onChanged }: { id: string; onChanged: () => void }) {
  const fetcher = useCallback(() => getSession(id), [id])
  const { data: s, error, reload } = useApi(fetcher, { pollMs: 3000 })
  const refresh = () => {
    reload()
    onChanged()
  }

  if (!s) {
    return (
      <>
        <div className="pt-card-head"><h2>Session Detail</h2></div>
        <PageState data={s} error={error} reload={reload} what="the session">{() => null}</PageState>
      </>
    )
  }

  const winPct = s.totalTrades > 0 ? Math.round((s.winners / s.totalTrades) * 100) : 0
  const running = s.status === 'RUNNING'
  const trades = s.trades ?? []

  return (
    <>
      <div className="pt-card-head">
        <h2>Session: {s.sessionId.substring(0, 8)}… — {s.strategyName} — {s.status}</h2>
        {running && <span className="pt-pulse" title="Auto-refreshing every 3 s" />}
      </div>

      <div className="pt-stats">
        <Stat lbl="Candles" val={s.candleCount} />
        <Stat lbl="Trades" val={s.totalTrades} />
        <Stat lbl="Winners" val={s.winners} cls="win" />
        <Stat lbl="Losers" val={s.losers} cls="loss" />
        <Stat lbl="Win Rate" val={`${winPct}%`} cls={winPct >= 50 ? 'win' : 'loss'} />
        <div className="pt-stat highlight">
          <div className="lbl">Net P&amp;L</div>
          <div className={`val ${(s.netPnl ?? 0) >= 0 ? 'up' : 'down'}`}>{pnlFmt(s.netPnl)}</div>
        </div>
      </div>

      <div className="pt-intent">
        Last intent: <Badge map={INTENT} v={s.lastIntent?.action ?? 'HOLD'} />
      </div>

      {s.openPosition && (
        <div className="pt-open-pos">
          <div className="pt-open-title">Open Position — <DirBadge d={s.openPosition.direction} /></div>
          <div className="pt-pos-grid">
            <span className="lbl">Entry</span>
            <span className="mono">{fmt(s.openPosition.entry)}</span>
            <span className="lbl">Stop</span>
            <span className={`mono ${s.openPosition.stop ? '' : 'muted'}`}>{s.openPosition.stop ? fmt(s.openPosition.stop) : '—'}</span>
            <span className="lbl">Target</span>
            <span className={`mono ${s.openPosition.target ? '' : 'muted'}`}>{s.openPosition.target ? fmt(s.openPosition.target) : '—'}</span>
            <span className="lbl">Note</span>
            <span className="muted small">{s.openPosition.rationale ?? ''}</span>
          </div>
          {running && <ManualExit id={s.sessionId} onDone={refresh} />}
        </div>
      )}

      {!s.openPosition && running && <ManualEntryForm id={s.sessionId} onDone={refresh} />}

      {trades.length ? (
        <>
          <div className="pt-section-title" style={{ marginTop: 20 }}>Trades ({trades.length})</div>
          <table className="pt-trades">
            <thead>
              <tr>
                <th>#</th>
                <th>Dir</th>
                <th>Entry time</th>
                <th>Entry ₹</th>
                <th>Stop</th>
                <th>Target</th>
                <th>Exit time</th>
                <th>Exit ₹</th>
                <th>Reason</th>
                <th>P&amp;L</th>
              </tr>
            </thead>
            <tbody>
              {[...trades].reverse().map((t, i) => (
                <tr key={`${t.entryTime}-${i}`} className={(t.pnl ?? 0) >= 0 ? 'win-row' : 'loss-row'}>
                  <td>{trades.length - i}</td>
                  <td><DirBadge d={t.direction} /></td>
                  <td className="mono small">{fmtTime(t.entryTime)}</td>
                  <td className="mono">{fmt(t.entryPrice)}</td>
                  <td className="mono muted">{t.stopLoss ? fmt(t.stopLoss) : '—'}</td>
                  <td className="mono muted">{t.target ? fmt(t.target) : '—'}</td>
                  <td className="mono small">{fmtTime(t.exitTime)}</td>
                  <td className="mono">{fmt(t.exitPrice)}</td>
                  <td><Badge map={REASON} v={t.exitReason ?? ''} /></td>
                  <td className={`mono ${pnlCls(t.pnl)}`}>{pnlFmt(t.pnl)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </>
      ) : (
        <div className="pt-empty" style={{ marginTop: 12 }}>No completed trades yet.</div>
      )}
    </>
  )
}

function ManualExit({ id, onDone }: { id: string; onDone: () => void }) {
  const [price, setPrice] = useState('')
  const submit = async (e: FormEvent) => {
    e.preventDefault()
    const ep = parseFloat(price)
    if (!ep) return window.alert('Enter an exit price')
    try {
      await manualExit(id, ep)
      setPrice('')
      onDone()
    } catch (err) {
      window.alert(apiErrorText(err))
    }
  }
  return (
    <form className="pt-manual-exit" onSubmit={submit}>
      <input type="number" step="0.01" placeholder="Exit price" value={price} onChange={(e) => setPrice(e.target.value)} />
      <button type="submit" className="pt-btn primary">Close Position (MANUAL)</button>
    </form>
  )
}

function ManualEntryForm({ id, onDone }: { id: string; onDone: () => void }) {
  const [f, setF] = useState({ direction: 'ENTER_LONG' as Direction, entry: '', stop: '', target: '', rationale: '' })
  const set = (k: keyof typeof f) => (e: { target: { value: string } }) => setF({ ...f, [k]: e.target.value })
  const submit = async (e: FormEvent) => {
    e.preventDefault()
    const entry = parseFloat(f.entry)
    if (!entry) return window.alert('Entry price is required')
    const stop = parseFloat(f.stop)
    const target = parseFloat(f.target)
    try {
      await manualEnter(id, {
        direction: f.direction,
        entry,
        stop: stop || undefined,
        target: target || undefined,
        rationale: f.rationale.trim() || undefined
      })
      onDone()
    } catch (err) {
      window.alert(apiErrorText(err))
    }
  }
  return (
    <div className="pt-manual-entry">
      <div className="pt-section-title">Manual Entry</div>
      <form className="pt-entry-form" onSubmit={submit}>
        <label>
          Direction
          <select value={f.direction} onChange={set('direction')}>
            <option value="ENTER_LONG">Long</option>
            <option value="ENTER_SHORT">Short</option>
          </select>
        </label>
        <label>
          Entry price
          <input type="number" step="0.01" placeholder="e.g. 24500" value={f.entry} onChange={set('entry')} />
        </label>
        <label>
          Stop loss
          <input type="number" step="0.01" placeholder="optional" value={f.stop} onChange={set('stop')} />
        </label>
        <label>
          Target
          <input type="number" step="0.01" placeholder="optional" value={f.target} onChange={set('target')} />
        </label>
        <label>
          Note
          <input type="text" placeholder="optional" value={f.rationale} onChange={set('rationale')} />
        </label>
        <button type="submit" className="pt-btn primary" style={{ alignSelf: 'flex-end' }}>Enter Trade</button>
      </form>
    </div>
  )
}

// ── Small render helpers (ported from the old inline script) ───────────

const STATUS: Record<string, string> = { RUNNING: 'good', STOPPED: 'bad', COMPLETED: 'muted' }
const INTENT: Record<string, string> = { ENTER_LONG: 'good', ENTER_SHORT: 'bad', EXIT: 'warn', HOLD: 'muted' }
const REASON: Record<string, string> = { TARGET: 'good', STOP: 'bad', SIGNAL_EXIT: 'warn', MANUAL: 'info', END_OF_SERIES: 'muted' }

function Badge({ map, v }: { map: Record<string, string>; v: string }) {
  return <span className={`pt-badge ${map[v] ?? 'muted'}`}>{v}</span>
}

function DirBadge({ d }: { d: Direction }) {
  return d === 'ENTER_LONG' ? <span className="pt-badge good">LONG</span> : <span className="pt-badge bad">SHORT</span>
}

function Stat({ lbl, val, cls = '' }: { lbl: string; val: number | string; cls?: string }) {
  return (
    <div className={`pt-stat ${cls}`}>
      <div className="lbl">{lbl}</div>
      <div className="val">{val}</div>
    </div>
  )
}

const inr = (n: number) => n.toLocaleString('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
const fmt = (v: number | null | undefined) => (v == null ? '—' : inr(Number(v)))
const pnlFmt = (v: number | null | undefined) => (v == null ? '—' : `${Number(v) >= 0 ? '+₹' : '-₹'}${inr(Math.abs(Number(v)))}`)
const pnlCls = (v: number | null | undefined) => (v == null ? '' : Number(v) >= 0 ? 'up' : 'down')

function fmtTime(ts: string | null) {
  if (!ts) return '—'
  return new Date(ts).toLocaleString('en-IN', { month: 'short', day: '2-digit', hour: '2-digit', minute: '2-digit', hour12: false })
}

function shortSrc(name: string) {
  if (!name) return ''
  if (name.startsWith('replay') || name.includes('csv')) return 'CSV replay'
  if (name.includes('live')) return 'Live'
  if (name.includes('historical')) return 'Hist. replay'
  return name.substring(0, 20) + '…'
}

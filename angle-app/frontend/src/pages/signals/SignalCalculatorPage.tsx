import { KeyboardEvent, useCallback, useEffect, useRef, useState } from 'react'
import { Link, useNavigate, useSearchParams } from 'react-router-dom'
import {
  createSignalRecord,
  getSignalMarkets,
  getSignalRecord,
  SignalRecordFull,
  updateSignalRecord
} from '../../api/signals'
import PageState from '../../components/PageState'
import { apiErrorText } from '../../components/useSubmit'
import { useApi } from '../../hooks/useApi'
import './signal-calculator.css'

/**
 * React port of templates/signals/calculator.html — /app/signals/calculator[?load=id].
 * The grid state is saved as the same stateJson the classic page uses, so records
 * open in either UI.
 */

type CalcState = {
  timeframes: string[]
  weights: Record<string, number>
  weightedMode: boolean
  indicators: string[]
  cells: Record<string, Record<string, number>>
  sessionNotes: string
}

const DEFAULT_STATE: CalcState = {
  timeframes: ['1m', '5m', '15m', '30m', '1h'],
  weights: { '1m': 1, '5m': 2, '15m': 3, '30m': 4, '1h': 5 },
  weightedMode: false,
  indicators: ['RSI', 'MACD', 'EMA Cross', 'Volume'],
  cells: {},
  sessionNotes: ''
}

const clone = <T,>(x: T): T => JSON.parse(JSON.stringify(x))

/** Parse a saved stateJson; back-fill fields older records lack. */
function parseState(json: string | null): CalcState {
  if (!json) return clone(DEFAULT_STATE)
  try {
    const s = JSON.parse(json) as Partial<CalcState>
    const timeframes = s.timeframes ?? [...DEFAULT_STATE.timeframes]
    return {
      timeframes,
      weights: s.weights ?? Object.fromEntries(timeframes.map((tf, i) => [tf, i + 1])),
      weightedMode: s.weightedMode ?? false,
      indicators: s.indicators ?? [...DEFAULT_STATE.indicators],
      cells: s.cells ?? {},
      sessionNotes: s.sessionNotes ?? ''
    }
  } catch {
    return clone(DEFAULT_STATE)
  }
}

const today = () => {
  const d = new Date()
  const p = (n: number) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`
}

export default function SignalCalculatorPage() {
  const [params] = useSearchParams()
  const load = Number(params.get('load')) || null
  const fetcher = useCallback(
    () => Promise.all([getSignalMarkets(), load ? getSignalRecord(load).catch(() => null) : Promise.resolve(null)]),
    [load]
  )
  const { data, error, reload } = useApi(fetcher)
  return (
    <div className="sc-page">
      <PageState data={data} error={error} reload={reload} what="the calculator">
        {([markets, record]) => <Calculator key={record?.id ?? 'new'} markets={markets} record={record} />}
      </PageState>
    </div>
  )
}

// ── Pure helpers ────────────────────────────────────────────────────────

const getCell = (s: CalcState, ind: string, tf: string) => s.cells[ind]?.[tf] ?? 0
const getWeight = (s: CalcState, tf: string) => s.weights[tf] ?? 1
const columnSum = (s: CalcState, tf: string) => s.indicators.reduce((acc, i) => acc + getCell(s, i, tf), 0)
const rawTotal = (s: CalcState) => s.timeframes.reduce((acc, tf) => acc + columnSum(s, tf), 0)
const weightedTotal = (s: CalcState) => s.timeframes.reduce((acc, tf) => acc + columnSum(s, tf) * getWeight(s, tf), 0)
const signalFromSum = (n: number) => (n > 0 ? { label: 'BUY', cls: 'buy' } : n < 0 ? { label: 'SELL', cls: 'sell' } : { label: 'NEUTRAL', cls: 'neutral' })
const formatVal = (v: number) => (v === 1 ? '+1' : v === -1 ? '−1' : '0')
const signed = (n: number) => `${n > 0 ? '+' : ''}${n}`

function parseTfSecs(tf: string) {
  const m = tf.match(/^(\d+)(m|h|d)$/i)
  if (!m) return null
  const n = parseInt(m[1], 10)
  const u = m[2].toLowerCase()
  return u === 'm' ? n * 60 : u === 'h' ? n * 3600 : n * 86400
}
const pad2 = (n: number) => String(n).padStart(2, '0')
const fmtSecs = (t: number) =>
  t >= 3600 ? `${pad2(Math.floor(t / 3600))}:${pad2(Math.floor((t % 3600) / 60))}:${pad2(t % 60)}` : `${pad2(Math.floor(t / 60))}:${pad2(t % 60)}`

// ── Page ────────────────────────────────────────────────────────────────

function Calculator({ markets, record }: { markets: string[]; record: SignalRecordFull | null }) {
  const navigate = useNavigate()
  const editId = record?.id ?? null
  const [ctx, setCtx] = useState({
    market: record?.market ?? 'NSE',
    symbol: record?.symbol ?? '',
    tradeDate: record?.tradeDate ?? today(),
    note: record?.note ?? ''
  })
  const [s, setS] = useState<CalcState>(() => parseState(record?.stateJson ?? null))
  const [newInd, setNewInd] = useState('')
  const [newTf, setNewTf] = useState('')
  const [status, setStatus] = useState<{ text: string; cls: string } | null>(null)
  const [toasts, setToasts] = useState<{ id: number; text: string }[]>([])

  const update = (fn: (draft: CalcState) => void) =>
    setS((prev) => {
      const next = clone(prev)
      fn(next)
      return next
    })

  const toast = useCallback((text: string) => {
    const id = Date.now() + Math.random()
    setToasts((t) => [...t, { id, text }])
    window.setTimeout(() => setToasts((t) => t.filter((x) => x.id !== id)), 4300)
  }, [])

  // ── Table actions ──
  const cycleCell = (ind: string, tf: string) =>
    update((d) => {
      const v = getCell(d, ind, tf)
      d.cells[ind] = { ...(d.cells[ind] ?? {}), [tf]: v >= 1 ? -1 : v + 1 }
    })

  const addIndicator = () => {
    const name = newInd.trim()
    if (!name || s.indicators.includes(name)) return
    update((d) => void d.indicators.push(name))
    setNewInd('')
  }
  const removeIndicator = (ind: string) =>
    update((d) => {
      d.indicators = d.indicators.filter((i) => i !== ind)
      delete d.cells[ind]
    })
  const addTimeframe = () => {
    const tf = newTf.trim()
    if (!tf || s.timeframes.includes(tf)) return
    update((d) => {
      const maxW = d.timeframes.length ? Math.max(...d.timeframes.map((t) => getWeight(d, t))) : 0
      d.weights[tf] = maxW + 1
      d.timeframes.push(tf)
    })
    setNewTf('')
  }
  const removeTimeframe = (tf: string) =>
    update((d) => {
      d.timeframes = d.timeframes.filter((t) => t !== tf)
      delete d.weights[tf]
      Object.values(d.cells).forEach((row) => delete row[tf])
    })
  const updateWeight = (tf: string, val: string) => {
    const n = parseInt(val, 10)
    if (isNaN(n) || n < 1) return
    update((d) => void (d.weights[tf] = n))
  }
  const onEnter = (fn: () => void) => (e: KeyboardEvent<HTMLInputElement>) => {
    if (e.key === 'Enter') fn()
  }

  // ── Totals ──
  const raw = rawTotal(s)
  const weighted = weightedTotal(s)
  const active = s.weightedMode ? weighted : raw
  const overall = signalFromSum(active)
  let buy = 0
  let sell = 0
  let neutral = 0
  s.timeframes.forEach((tf) => {
    const v = columnSum(s, tf)
    if (v > 0) buy++
    else if (v < 0) sell++
    else neutral++
  })
  const conflict = buy > 0 && sell > 0

  // ── Save ──
  const save = async () => {
    if (!ctx.tradeDate) return setStatus({ text: 'Pick a date first', cls: 'error' })
    setStatus({ text: 'Saving…', cls: 'saving' })
    const body = {
      market: ctx.market,
      symbol: ctx.symbol.trim() || '—',
      tradeDate: ctx.tradeDate,
      note: ctx.note.trim(),
      overallSignal: overall.label,
      overallSum: active,
      stateJson: JSON.stringify(s)
    }
    try {
      if (editId) {
        await updateSignalRecord(editId, body)
        setStatus({ text: 'Saved ✓', cls: 'saved' })
        window.setTimeout(() => setStatus(null), 3000)
      } else {
        const id = await createSignalRecord(body)
        setStatus({ text: 'Saved ✓', cls: 'saved' })
        window.setTimeout(() => navigate(`/signals/calculator?load=${id}`, { replace: true }), 800)
      }
    } catch (e) {
      setStatus({ text: `Save failed: ${apiErrorText(e)}`, cls: 'error' })
    }
  }

  return (
    <>
      <div className="lm-topbar">
        <div>
          <h1>{editId ? `Edit Record #${editId}` : 'New Signal Record'}</h1>
          <div className="sub">Click cell to cycle −1 → 0 → +1. Conflicts and weighted score auto-update.</div>
        </div>
        <div className="spacer" />
        <Link to="/signals/history" className="btn btn-ghost" style={{ textDecoration: 'none' }}>History →</Link>
      </div>

      <div className="lm-content">
        <div className="context-row">
          <div className="ctx-field">
            <label className="ctx-label">Market</label>
            <select className="ctx-select" value={ctx.market} onChange={(e) => setCtx({ ...ctx, market: e.target.value })}>
              {markets.map((m) => <option key={m} value={m}>{m}</option>)}
            </select>
          </div>
          <div className="ctx-field ctx-field--grow">
            <label className="ctx-label">Symbol</label>
            <input type="text" className="ctx-input" placeholder="e.g. NIFTY 50, CRUDEOIL" maxLength={64}
              value={ctx.symbol} onChange={(e) => setCtx({ ...ctx, symbol: e.target.value })} />
          </div>
          <div className="ctx-field">
            <label className="ctx-label">Date</label>
            <input type="date" className="ctx-input" value={ctx.tradeDate} onChange={(e) => setCtx({ ...ctx, tradeDate: e.target.value })} />
          </div>
          <div className="ctx-field ctx-field--grow">
            <label className="ctx-label">Note (optional)</label>
            <input type="text" className="ctx-input" placeholder="Quick note…" maxLength={200}
              value={ctx.note} onChange={(e) => setCtx({ ...ctx, note: e.target.value })} />
          </div>
        </div>

        <div className="overall-banner">
          <div className="overall-row1">
            <span className={`overall-signal ${overall.cls}`}>{overall.label}</span>
            <span className={`conflict-badge${conflict ? '' : ' hidden'}`}>⚠ CONFLICT</span>
            <span className="tf-breakdown">
              <span className="b">{buy}B</span> <span className="s">{sell}S</span> <span className="n">{neutral}N</span>
              {s.timeframes.length ? ` / ${s.timeframes.length}TF` : ''}
            </span>
            <div className="spacer" />
            <label className="weighted-toggle" title="Weight higher timeframes more">
              <input type="checkbox" checked={s.weightedMode} onChange={(e) => update((d) => void (d.weightedMode = e.target.checked))} />
              <span className="wt-track" />
              <span>Weighted</span>
            </label>
            <button type="button" className="btn btn-primary" onClick={save}>{editId ? 'Update Record' : 'Save as New Record'}</button>
            <button type="button" className="btn btn-ghost" onClick={() => update((d) => void (d.cells = {}))}>Reset</button>
            {status && <span className={`save-status ${status.cls}`}>{status.text}</span>}
          </div>
          <div className="overall-row2">
            <span>Raw sum: <strong>{signed(raw)}</strong></span>
            <span>│</span>
            <span>
              Weighted sum: <strong>{signed(weighted)}</strong>
              <span style={{ color: '#475569', fontSize: 11 }}> (1m×w1 + 5m×w2 + …)</span>
            </span>
            <span style={{ marginLeft: 'auto', fontSize: 12, color: '#475569' }}>Mode: {s.weightedMode ? 'weighted' : 'raw sum'}</span>
          </div>
        </div>

        <Timers timeframes={s.timeframes} toast={toast} />

        <div className="notes-section">
          <label className="ctx-label" style={{ display: 'block', marginBottom: 6 }}>Session Notes</label>
          <textarea className="notes-area" placeholder="Observations, trade setup, bias, key levels…" value={s.sessionNotes}
            onChange={(e) => {
              const v = e.target.value
              update((d) => void (d.sessionNotes = v))
            }} />
        </div>

        <div className="toolbar">
          <input type="text" placeholder="Indicator name…" maxLength={32} value={newInd}
            onChange={(e) => setNewInd(e.target.value)} onKeyDown={onEnter(addIndicator)} />
          <button type="button" className="btn btn-primary" onClick={addIndicator}>+ Add Indicator</button>
        </div>

        <div className="table-wrap">
          <table>
            <thead>
              <tr>
                <th className="col-indicator">Indicator</th>
                {s.timeframes.map((tf) => (
                  <th key={tf} className="col-tf">
                    <div className="tf-header">
                      <span>{tf}</span>
                      <button type="button" className="tf-remove" onClick={() => removeTimeframe(tf)} title={`Remove ${tf}`}>×</button>
                    </div>
                    {s.weightedMode && (
                      <div className="weight-input-row">
                        w:<input className="weight-input" type="number" min={1} max={20} title={`Weight for ${tf}`}
                          defaultValue={getWeight(s, tf)} onChange={(e) => updateWeight(tf, e.target.value)} />
                      </div>
                    )}
                  </th>
                ))}
                <th className="col-add-tf">
                  <div className="add-tf-row">
                    <input type="text" placeholder="e.g. 4h" maxLength={6} value={newTf}
                      onChange={(e) => setNewTf(e.target.value)} onKeyDown={onEnter(addTimeframe)} />
                    <button type="button" className="add-tf-btn" onClick={addTimeframe}>+</button>
                  </div>
                </th>
              </tr>
            </thead>
            <tbody>
              {s.indicators.length === 0 ? (
                <tr>
                  <td colSpan={s.timeframes.length + 2} className="empty-state">No indicators yet — add one above.</td>
                </tr>
              ) : (
                s.indicators.map((ind) => (
                  <tr key={ind}>
                    <td className="col-indicator">
                      <div className="ind-row">
                        <button type="button" className="ind-remove" onClick={() => removeIndicator(ind)} title="Remove">×</button>
                        <span>{ind}</span>
                      </div>
                    </td>
                    {s.timeframes.map((tf) => {
                      const v = getCell(s, ind, tf)
                      return (
                        <td key={tf}>
                          <span className="signal-cell" data-val={v} onClick={() => cycleCell(ind, tf)}>{formatVal(v)}</span>
                        </td>
                      )
                    })}
                    <td />
                  </tr>
                ))
              )}
            </tbody>
            <tfoot>
              <tr className="sum-row">
                <td className="col-indicator">Sum</td>
                {s.timeframes.map((tf) => {
                  const v = columnSum(s, tf)
                  return (
                    <td key={tf}>
                      <span className={`sum-val ${v > 0 ? 'pos' : v < 0 ? 'neg' : 'zero'}`}>{signed(v)}</span>
                    </td>
                  )
                })}
                <td />
              </tr>
              <tr className="signal-row">
                <td className="col-indicator">Signal</td>
                {s.timeframes.map((tf) => {
                  const sig = signalFromSum(columnSum(s, tf))
                  return (
                    <td key={tf}>
                      <span className={`tf-signal ${sig.cls}`}>{sig.label}</span>
                    </td>
                  )
                })}
                <td />
              </tr>
            </tfoot>
          </table>
        </div>
      </div>

      <div className="sc-toast-container">
        {toasts.map((t) => <div key={t.id} className="sc-toast">{t.text}</div>)}
      </div>
    </>
  )
}

// ── Candle timers (in-memory, like the old page) ────────────────────────

type Timer = { secs: number; remaining: number; running: boolean }

function Timers({ timeframes, toast }: { timeframes: string[]; toast: (t: string) => void }) {
  const timers = useRef<Record<string, Timer>>({})
  const [chain, setChain] = useState(false)
  const chainRef = useRef(chain)
  chainRef.current = chain
  const tfRef = useRef(timeframes)
  tfRef.current = timeframes
  const [, rerender] = useState(0)
  const bump = () => rerender((n) => n + 1)

  // Register parseable timeframes (keeps running timers across re-renders).
  timeframes.forEach((tf) => {
    if (!timers.current[tf]) {
      const secs = parseTfSecs(tf)
      if (secs !== null) timers.current[tf] = { secs, remaining: secs, running: false }
    }
  })
  const valid = timeframes.filter((tf) => timers.current[tf])

  const start = (tf: string) => {
    const t = timers.current[tf]
    if (!t || t.running) return
    if (t.remaining <= 0) t.remaining = t.secs
    t.running = true
    bump()
  }
  const pause = (tf: string) => {
    const t = timers.current[tf]
    if (t) t.running = false
    bump()
  }
  const reset = (tf: string) => {
    const t = timers.current[tf]
    if (t) {
      t.running = false
      t.remaining = t.secs
    }
    bump()
  }

  // One 1-second ticker for all timers.
  useEffect(() => {
    const iv = window.setInterval(() => {
      let changed = false
      Object.entries(timers.current).forEach(([tf, t]) => {
        if (!t.running) return
        changed = true
        t.remaining = Math.max(0, t.remaining - 1)
        if (t.remaining > 0) return
        t.running = false
        toast(`⏱ ${tf} candle closed!`)
        if (chainRef.current) {
          const ordered = tfRef.current.filter((x) => timers.current[x]).sort((a, b) => timers.current[a].secs - timers.current[b].secs)
          const idx = ordered.indexOf(tf)
          if (idx >= 0 && idx < ordered.length - 1) {
            const next = ordered[idx + 1]
            toast(`▶ Starting ${next} timer…`)
            window.setTimeout(() => {
              const n = timers.current[next]
              if (n) {
                n.remaining = n.secs
                n.running = true
                bump()
              }
            }, 1500)
          }
        }
      })
      if (changed) bump()
    }, 1000)
    return () => window.clearInterval(iv)
  }, [toast])

  return (
    <div className="timer-section">
      <div className="timer-header">
        <span className="timer-title">⏱ Candle Timers</span>
        <label className="chain-label">
          <input type="checkbox" checked={chain} onChange={(e) => setChain(e.target.checked)} /> Chain: auto-start next TF when done
        </label>
      </div>
      <div className="timer-cards">
        {valid.length === 0 ? (
          <span style={{ color: '#475569', fontSize: 13 }}>No parseable timeframes. Use format: 1m 5m 15m 1h 4h</span>
        ) : (
          valid.map((tf) => {
            const t = timers.current[tf]
            const cls = t.running ? ' running' : t.remaining === 0 ? ' done' : ''
            return (
              <div key={tf} className={`timer-card${cls}`}>
                <div className="tc-label">{tf}</div>
                <div className="tc-time">{fmtSecs(t.remaining)}</div>
                <div className="tc-btns">
                  <button type="button" className="tc-btn" onClick={() => start(tf)} title="Start">▶</button>
                  <button type="button" className="tc-btn" onClick={() => pause(tf)} title="Pause">⏸</button>
                  <button type="button" className="tc-btn" onClick={() => reset(tf)} title="Reset">↺</button>
                </div>
              </div>
            )
          })
        )}
      </div>
    </div>
  )
}

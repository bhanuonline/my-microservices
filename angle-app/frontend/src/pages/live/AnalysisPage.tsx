import { ReactNode, useEffect, useRef, useState } from 'react'
import { Link, useSearchParams } from 'react-router-dom'
import { AnalysisResult, getAnalysis, saveAnalysisTrade } from '../../api/live'
import SymbolInput from '../../components/SymbolInput'
import { apiErrorText } from '../../components/useSubmit'
import './live-analysis.css'

/** React port of templates/live/analysis.html — /app/live/analysis?symbol=&interval=&days= */

const INTERVALS: [string, string][] = [
  ['ONE_DAY', 'Daily (full stack)'], ['FOUR_HOUR', '4-Hour stack'], ['ONE_HOUR', '1-Hour stack'], ['THIRTY_MINUTE', '30-Min stack'], ['FIFTEEN_MINUTE', '15-Min stack']
]
const DAYS: [string, string][] = [['60', '60 days warmup'], ['90', '90 days'], ['120', '120 days'], ['300', '300 days']]

const fmt = (v: number | null | undefined) =>
  v == null ? '—' : Number(v).toLocaleString('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
const rsiClass = (v?: number) => (!v ? 'neutral' : v > 70 ? 'bear' : v < 30 ? 'bull' : 'neutral')
const adxClass = (v?: number) => (!v ? 'neutral' : v > 25 ? 'bull' : 'neutral')
const dirClass = (v?: string) => (v === 'BULLISH' ? 'bull' : v === 'BEARISH' ? 'bear' : 'neutral')
const sp = (s?: string | null) => (s ?? '').replace(/_/g, ' ')

export default function AnalysisPage() {
  const [params, setParams] = useSearchParams()
  const symbol = params.get('symbol') ?? ''
  const interval = params.get('interval') ?? 'ONE_DAY'
  const days = params.get('days') ?? '60'

  const [fSymbol, setFSymbol] = useState(symbol)
  const [fInterval, setFInterval] = useState(interval)
  const [fDays, setFDays] = useState(days)
  const [live, setLive] = useState(false)
  const [breakdown, setBreakdown] = useState(false)
  const [data, setData] = useState<AnalysisResult | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [loading, setLoading] = useState(false)
  const [toast, setToast] = useState<{ text: string; kind: 'ok' | 'err' } | null>(null)
  const [nonce, setNonce] = useState(0) // bump to refetch (live mode)

  const showToast = (text: string, kind: 'ok' | 'err') => {
    setToast({ text, kind })
    window.setTimeout(() => setToast(null), 3000)
  }

  const submit = () => {
    const s = fSymbol.trim()
    if (!s) return showToast('Enter a symbol first', 'err')
    setParams({ symbol: s, interval: fInterval, days: fDays }, { replace: true })
    setNonce((n) => n + 1)
  }

  // Read by the fetch effect without being a dependency: turning the
  // breakdown off needs no refetch, turning it on refetches only if needed.
  const breakdownRef = useRef(breakdown)
  breakdownRef.current = breakdown
  const toggleBreakdown = () => {
    const on = !breakdown
    breakdownRef.current = on
    setBreakdown(on)
    if (on && data && !data.dayBreakdown) setNonce((n) => n + 1)
  }

  useEffect(() => {
    if (!symbol) return
    let stale = false
    let timer: number | undefined
    setLoading(true)
    setError(null)
    getAnalysis(symbol, interval, days, live, breakdownRef.current)
      .then((d) => {
        if (stale) return
        if (d.status === 'ERROR') {
          setData(null)
          setError(`${d.error ?? 'Analysis failed'}${d.suggestions?.[0] ? `\n${d.suggestions[0]}` : ''}`)
          return
        }
        setData(d)
        if (live && d.market?.nextCandleAt) {
          timer = window.setTimeout(() => setNonce((n) => n + 1), Math.max(1000, new Date(d.market.nextCandleAt).getTime() - Date.now()))
        }
      })
      .catch((e) => {
        if (stale) return
        setData(null)
        setError(`Request failed: ${apiErrorText(e)}`)
      })
      .finally(() => !stale && setLoading(false))
    return () => {
      stale = true
      window.clearTimeout(timer)
    }
  }, [symbol, interval, days, live, nonce])

  return (
    <div className="an-page">
      <div className="toolbar">
        <SymbolInput value={fSymbol} onChange={setFSymbol} placeholder="Symbol e.g. HDFCBANK-EQ" onKeyDown={(e) => e.key === 'Enter' && submit()} />
        <select value={fInterval} onChange={(e) => setFInterval(e.target.value)}>
          {INTERVALS.map(([v, l]) => <option key={v} value={v}>{l}</option>)}
        </select>
        <select value={fDays} onChange={(e) => setFDays(e.target.value)}>
          {DAYS.map(([v, l]) => <option key={v} value={v}>{l}</option>)}
        </select>
        <button type="button" className="btn primary" onClick={submit}>Analyse</button>
        <button type="button" className={`btn live-btn ${live ? 'on' : 'off'}`} onClick={() => setLive((v) => !v)}>
          <span className="mkt-dot" style={{ background: live ? '#fff' : '#888' }} />
          <span>{live ? '🔴 LIVE ON' : 'Live OFF'}</span>
        </button>
      </div>

      {data?.market && <MarketBar m={data.market} exchange={data.exchange} />}
      {error && <div className="error-banner" style={{ whiteSpace: 'pre-line' }}>⚠ {error}</div>}

      {!data ? (
        !error && (
          <div className="empty-state">
            <div className="icon">📊</div>
            <p>Enter a symbol above and click <b>Analyse</b> to get started.</p>
            <p style={{ marginTop: 8, fontSize: 12 }}>Examples: HDFCBANK-EQ &nbsp;|&nbsp; RELIANCE-EQ &nbsp;|&nbsp; Nifty 50 &nbsp;|&nbsp; CRUDEOIL19NOV26FUT</p>
            {loading && <p><span className="spinner" /></p>}
          </div>
        )
      ) : (
        <div>
          <div className="grid-top">
            <PriceCard d={data} />
            <TradeCard d={data} interval={interval} onToast={showToast} />
          </div>

          <div className="card">
            <div style={{ display: 'flex', alignItems: 'center', gap: 12, marginBottom: 12 }}>
              <div className="card-title" style={{ margin: 0 }}>Multi-Timeframe Analysis</div>
              {loading && <div><span className="spinner" /></div>}
            </div>
            <MtfTable d={data} loading={loading} />
            <Conclusion c={data.conclusion} />
          </div>

          <div className="grid-bottom">
            <Pivots d={data} />
            <Smc d={data} />
          </div>

          <div className="card" style={{ marginTop: 16 }}>
            <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between' }}>
              <div className="card-title" style={{ margin: 0 }}>Day Breakdown</div>
              <label className="breakdown-toggle" onClick={toggleBreakdown}>
                <div className={`toggle-switch ${breakdown ? 'on' : ''}`} />
                <span>{breakdown ? 'Hourly candles ON' : 'Show hourly candles'}</span>
              </label>
            </div>
            {breakdown && <Breakdown bd={data.dayBreakdown} />}
          </div>
        </div>
      )}

      {toast && <div id="toast" className={toast.kind} style={{ display: 'block' }}>{toast.text}</div>}
    </div>
  )
}

// ── Market bar with next-candle countdown ───────────────────────────────

function MarketBar({ m, exchange }: { m: NonNullable<AnalysisResult['market']> & Record<string, any>; exchange?: string }) {
  const [now, setNow] = useState(Date.now())
  useEffect(() => {
    if (!m.nextCandleAt) return
    const iv = window.setInterval(() => setNow(Date.now()), 1000)
    return () => window.clearInterval(iv)
  }, [m.nextCandleAt])
  let countdown = '—'
  if (m.nextCandleAt) {
    const diff = Math.max(0, new Date(m.nextCandleAt).getTime() - now)
    const mm = Math.floor(diff / 60000)
    const ss = Math.floor((diff % 60000) / 1000)
    countdown = mm > 0 ? `${mm}m ${String(ss).padStart(2, '0')}s` : `${ss}s`
  }
  const open = m.status === 'OPEN'
  return (
    <div className="mkt-bar" style={{ display: 'flex' }}>
      <span className={`mkt-dot ${open ? 'open' : 'closed'}`} />
      <span className={`mkt-badge ${open ? 'badge-open' : 'badge-closed'}`}>{m.status}</span>
      <span style={{ fontWeight: 600 }}>{exchange ?? ''}{m.open ? ` ${m.open}–${m.close}` : ''}</span>
      <span className="mkt-sep">|</span>
      <span>{m.message ?? ''}</span>
      <span className="mkt-sep">|</span>
      <span style={{ color: 'var(--faint)', fontSize: 12 }}>{m.sessionProgress ?? ''}</span>
      <span className="mkt-right">Next candle: <span className="countdown">{countdown}</span></span>
    </div>
  )
}

// ── Cards ───────────────────────────────────────────────────────────────

function PriceCard({ d }: { d: AnalysisResult }) {
  const p = d.price as Record<string, number> | undefined
  const up = (p?.change ?? 0) >= 0
  const rupee = (v?: number) => (v ? `₹${fmt(v)}` : '—')
  return (
    <div className="card">
      <div className="card-title">{d.name || d.symbol || '—'}</div>
      <div className="price-ltp">{rupee(p?.ltp)}</div>
      <div className={`price-change ${up ? 'up' : 'down'}`}>{p?.change ? `${up ? '+' : ''}${fmt(p.change)} (${fmt(p.changePercent)}%)` : ''}</div>
      <div className="price-meta">
        <div className="price-item">O: <b>{rupee(p?.open)}</b></div>
        <div className="price-item">H: <b>{rupee(p?.high)}</b></div>
        <div className="price-item">L: <b>{rupee(p?.low)}</b></div>
        <div className="price-item">Prev: <b>{rupee(p?.previousClose)}</b></div>
      </div>
      <div style={{ marginTop: 12, fontSize: 11, color: 'var(--faint)' }}>
        {!p && d.mode === 'HISTORICAL' ? 'Historical mode — live price not available.' : ''}
      </div>
    </div>
  )
}

function TradeCard({ d, interval, onToast }: { d: AnalysisResult; interval: string; onToast: (t: string, k: 'ok' | 'err') => void }) {
  const t = d.tradeSuggestion as Record<string, any> | undefined
  const [savedFor, setSavedFor] = useState<AnalysisResult | null>(null)
  const saved = savedFor === d // a new analysis can be saved again
  if (!t) return <div className="card" style={{ opacity: 0.5 }}><div className="card-title">Trade Suggestion</div></div>

  const save = async () => {
    try {
      await saveAnalysisTrade({
        symbol: d.symbol,
        exchange: d.exchange,
        intervalStack: d.requestedInterval || interval,
        entryPrice: d.price?.ltp || null,
        analysis: d
      })
      setSavedFor(d)
      onToast('Trade saved to journal!', 'ok')
    } catch (e) {
      onToast(apiErrorText(e), 'err')
    }
  }

  const rows: [string, string, string | undefined, string | undefined][] = []
  if (t.entryZone) rows.push(['Entry Zone', `₹${fmt(t.entryZone.from)} – ₹${fmt(t.entryZone.to)}`, t.entryZone.basis, undefined])
  if (t.stopLoss) rows.push(['Stop Loss', `₹${fmt(t.stopLoss.price)}`, t.stopLoss.basis, undefined])
  if (t.target1) rows.push(['Target 1', `₹${fmt(t.target1.price)}`, t.target1.basis, t.target1.riskReward])
  if (t.target2) rows.push(['Target 2', `₹${fmt(t.target2.price)}`, t.target2.basis, t.target2.riskReward])
  const tradable = t.direction === 'LONG' || t.direction === 'SHORT'

  return (
    <div className="card">
      <div className="card-title">Trade Suggestion</div>
      <div style={{ display: 'flex', alignItems: 'center', gap: 8, marginBottom: 10 }}>
        <div className="trade-dir">
          {t.direction === 'LONG' ? <span className="badge-long">LONG</span> : t.direction === 'SHORT' ? <span className="badge-short">SHORT</span> : <span className="badge-notrade">NO TRADE</span>}
        </div>
        {t.timing === 'NOW' && <span className="timing-now">⚡ NOW</span>}
        {t.timing === 'WAIT' && <span className="timing-wait">⏳ WAIT</span>}
      </div>
      {rows.map(([label, val, basis, rr]) => (
        <div key={label} className="trade-row">
          <span className="trade-label">{label}</span>
          <span>
            <span className="trade-val">{val}</span>
            {rr && <span className="rr-badge">{rr}</span>}
            {basis && <small style={{ color: 'var(--faint)', marginLeft: 6, fontSize: 11 }}>{sp(basis)}</small>}
          </span>
        </div>
      ))}
      {t.waitFor && <div className="wait-note">⏳ {t.waitFor}</div>}
      {tradable && !saved && (
        <button type="button" className="btn primary" onClick={save} style={{ marginTop: 12, width: '100%', justifyContent: 'center' }}>
          💾 Save Trade to Journal
        </button>
      )}
      {saved && (
        <div style={{ marginTop: 8, fontSize: 12, color: '#16a34a', textAlign: 'center' }}>
          ✓ Trade saved! <Link to="/live/trades">View journal →</Link>
        </div>
      )}
    </div>
  )
}

function MtfTable({ d, loading }: { d: AnalysisResult; loading: boolean }) {
  const mtf = (d.multiTimeframe ?? {}) as Record<string, any>
  const st = (d.timeframeStatus ?? {}) as Record<string, any>
  return (
    <table className="mtf-table">
      <thead>
        <tr>
          <th>Timeframe</th><th>RSI(14)</th><th>ADX(14)</th><th>Trend</th><th>MACD</th><th>BB Pos</th><th>&gt;VWAP</th><th>Bars</th><th>Next Bar</th>
        </tr>
      </thead>
      <tbody className={loading ? 'shimmer' : ''}>
        {Object.entries(mtf).map(([tf, ind]) => {
          const sig = ind?.signals ?? {}
          const tfs = st[tf] ?? {}
          const adx: number | undefined = ind?.trend?.adx14
          const rsi: number | undefined = ind?.momentum?.rsi14
          return (
            <tr key={tf}>
              <td>
                <span className="tf-badge">{tf.replace('_', ' ')}</span>
                {tfs.justCompleted && <span className="just-badge">⚡ NEW</span>}
              </td>
              <td className={rsiClass(rsi)}>{rsi ? rsi.toFixed(1) : '—'}</td>
              <td className={adxClass(adx)}>{adx ? adx.toFixed(1) : '—'}</td>
              <td className={dirClass(sig.trend)}>{sig.trend ? (sig.trend === 'BULLISH' ? '🟢 BULL' : '🔴 BEAR') : '—'}</td>
              <td className={dirClass(sig.macd)}>{sig.macd || '—'}</td>
              <td className="neutral">{sig.bbPosition ? sp(sig.bbPosition) : '—'}</td>
              <td>{sig.vwapPosition === 'ABOVE' ? <span className="bull">✓</span> : sig.vwapPosition === 'BELOW' ? <span className="bear">✗</span> : '—'}</td>
              <td className="bars-mini">{tfs.completeBars ?? '—'}</td>
              <td className="bars-mini" style={{ color: 'var(--faint)' }}>{tfs.nextBarAt || '—'}</td>
            </tr>
          )
        })}
      </tbody>
    </table>
  )
}

function Conclusion({ c }: { c?: Record<string, any> }) {
  if (!c) return null
  const conf = c.confidence === 'STRONG' ? 'conf-strong' : c.confidence === 'MODERATE' ? 'conf-moderate' : 'conf-weak'
  return (
    <div style={{ marginTop: 16, paddingTop: 14, borderTop: '1px solid var(--border)' }}>
      <div style={{ display: 'flex', alignItems: 'center', gap: 10, flexWrap: 'wrap' }}>
        <span style={{ fontSize: 12, fontWeight: 600, color: 'var(--faint)' }}>Conclusion:</span>
        <span className={dirClass(c.primaryBias)} style={{ fontSize: 16, fontWeight: 800 }}>{c.primaryBias || '—'}</span>
        <span className={`conf-pill ${conf}`}>{c.confidence || ''}</span>
        <span className="setup-pill">{sp(c.tradeSetup)}</span>
      </div>
      <div className="tf-chips" style={{ marginTop: 8 }}>
        {(c.alignedTimeframes ?? []).map((tf: string) => <span key={`a${tf}`} className="tf-chip aligned">{tf.replace('_', ' ')}</span>)}
        {(c.conflictingTimeframes ?? []).map((tf: string) => <span key={`c${tf}`} className="tf-chip conflict">{tf.replace('_', ' ')}</span>)}
      </div>
    </div>
  )
}

/** Indicators of the highest timeframe (last key), as the classic page uses. */
function lastTf(d: AnalysisResult) {
  const mtf = (d.multiTimeframe ?? {}) as Record<string, any>
  const keys = Object.keys(mtf)
  return keys.length ? mtf[keys[keys.length - 1]] : undefined
}

const PIVOT_ZONES: [key: string, pos: string, color: string, desc: string][] = [
  ['r3', 'Above R3', '#15803d', 'Extremely overbought — very strong upside'],
  ['r2', 'R2–R3', '#16a34a', 'Strong resistance zone'],
  ['r1', 'R1–R2', '#4ade80', 'Above R1 — bullish'],
  ['pivot', 'P–R1', '#2563eb', 'Above pivot — mild bullish bias'],
  ['s1', 'S1–P', '#f59e0b', 'Below pivot — mild bearish bias'],
  ['s2', 'S2–S1', '#ef4444', 'Below S1 — bearish'],
  ['s3', 'S3–S2', '#dc2626', 'Below S2 — strong support zone']
]

function Pivots({ d }: { d: AnalysisResult }) {
  const pp = lastTf(d)?.pivotPoints as Record<string, any> | undefined
  if (!pp) return <div className="card"><div className="card-title">Pivot Points</div></div>
  const ltp: number | undefined = d.price?.ltp
  let zone: [string, string, string] | null = null
  if (ltp && pp.pivot) {
    const hit = PIVOT_ZONES.find(([k]) => ltp > pp[k])
    zone = hit ? [hit[1], hit[2], hit[3]] : ['Below S3', '#991b1b', 'Extremely oversold']
  }
  const levels: [string, number, string][] = [
    ['R3', pp.r3, 'pivot-r'], ['R2', pp.r2, 'pivot-r'], ['R1', pp.r1, 'pivot-r'], ['P', pp.pivot, 'pivot-p'],
    ['S1', pp.s1, 'pivot-s'], ['S2', pp.s2, 'pivot-s'], ['S3', pp.s3, 'pivot-s']
  ]
  return (
    <div className="card">
      <div className="card-title">
        Pivot Points <span style={{ fontWeight: 400, textTransform: 'none' }}>{pp.basedOn ? `(based on ${pp.basedOn})` : ''}</span>
      </div>
      {ltp && (
        <div className="pivot-ltp-row" style={{ display: 'flex' }}>
          <span className="pivot-ltp-badge">₹{fmt(ltp)}</span>
          {zone && (
            <span className="pivot-pos-badge" style={{ background: `${zone[1]}22`, color: zone[1], padding: '2px 8px', borderRadius: 5, fontWeight: 600, fontSize: 11 }}>
              {zone[0]}
            </span>
          )}
          <span style={{ color: 'var(--faint)', fontSize: 11 }}>{zone?.[2]}</span>
        </div>
      )}
      <div className="pivot-grid">
        {levels.map(([label, val, cls]) => {
          const dist = ltp && val ? ltp - val : null
          const active = ltp && val && Math.abs(ltp - val) < 1.5
          return (
            <div key={label} className={`pivot-chip ${cls}`} style={active ? { boxShadow: '0 0 0 2px var(--lm-primary,#2563EB)' } : undefined}>
              <div className="p-label">{label}</div>
              <div className="p-val">₹{fmt(val)}</div>
              {dist ? <div className="p-dist">{dist > 0 ? '+' : ''}{dist.toFixed(2)}</div> : null}
            </div>
          )
        })}
      </div>
    </div>
  )
}

function Smc({ d }: { d: AnalysisResult }) {
  const tf = lastTf(d)
  const sm = tf?.smartMoney as Record<string, any> | undefined
  const ms = tf?.marketStructure as Record<string, any> | undefined
  const none = <span style={{ color: 'var(--faint)' }}>none</span>
  const rows: [string, ReactNode][] = []
  if (ms) {
    rows.push(['Bias', <><span className={ms.bias === 'BULLISH' ? 'bull' : 'bear'}>{ms.bias || '—'}</span>{' '}<small style={{ color: 'var(--faint)' }}>{sp(ms.lastEvent)}</small></>])
    rows.push(['Nearest Resistance', ms.nearestSwingHigh ? <span className="smc-val bear">₹{fmt(ms.nearestSwingHigh)}</span> : '—'])
    rows.push(['Nearest Support', ms.nearestSwingLow ? <span className="smc-val bull">₹{fmt(ms.nearestSwingLow)}</span> : '—'])
  }
  if (sm) {
    const b = sm.nearestBullishOB
    const be = sm.nearestBearishOB
    rows.push(['Bullish OB (Support)', b ? <span className="ob-zone ob-bull">₹{fmt(b.bottom)} – ₹{fmt(b.top)}</span> : none])
    rows.push(['Bearish OB (Resistance)', be ? <span className="ob-zone ob-bear">₹{fmt(be.bottom)} – ₹{fmt(be.top)}</span> : none])
    rows.push(['Buy Liq Above', sm.buySideLiquidityAbove ? <span className="smc-val">₹{fmt(sm.buySideLiquidityAbove)}</span> : '—'])
    rows.push(['Sell Liq Below', sm.sellSideLiquidityBelow ? <span className="smc-val">₹{fmt(sm.sellSideLiquidityBelow)}</span> : '—'])
    if (sm.openFvgs?.length) {
      rows.push([
        'Open FVGs',
        <div className="fvg-list">
          {sm.openFvgs.map((f: { bottom: number; top: number }, i: number) => <span key={i} className="fvg-chip">₹{fmt(f.bottom)}-{fmt(f.top)}</span>)}
        </div>
      ])
    }
  }
  return (
    <div className="card">
      <div className="card-title">Smart Money (SMC)</div>
      {rows.map(([label, val]) => (
        <div key={label} className="smc-row"><span className="smc-label">{label}</span><span>{val}</span></div>
      ))}
    </div>
  )
}

function Breakdown({ bd }: { bd?: Record<string, any> }) {
  if (!bd) return <div style={{ fontSize: 12, color: 'var(--faint)', margin: '8px 0' }}>Loading hourly candles…</div>
  return (
    <div>
      <div style={{ fontSize: 12, color: 'var(--faint)', margin: '8px 0' }}>{bd.sessionProgress ?? ''} · {sp(bd.interval)} candles</div>
      <div style={{ overflowX: 'auto' }}>
        <table className="breakdown-table">
          <thead>
            <tr><th>Time (IST)</th><th>Close</th><th>RSI</th><th>ADX</th><th>Trend</th><th>MACD</th><th>VWAP pos</th><th>Pivot pos</th></tr>
          </thead>
          <tbody>
            {(bd.rows ?? []).map((r: Record<string, any>, i: number) => {
              const sig = r.signals ?? {}
              const rsi: number | undefined = r.momentum?.rsi14
              const pp = r.pivotPoints
              const ltp: number | undefined = r.candle?.close
              let pivotPos = '—'
              if (pp && ltp) pivotPos = ltp > pp.r1 ? 'Above R1' : ltp > pp.pivot ? 'Above P' : ltp > pp.s1 ? 'Below P' : 'Below S1'
              return (
                <tr key={i}>
                  <td style={{ color: 'var(--ink)', fontWeight: 600 }}>{r.timeIst?.split(' ')[1] || '—'}</td>
                  <td>{ltp ? `₹${fmt(ltp)}` : '—'}</td>
                  <td className={rsiClass(rsi)}>{rsi ? rsi.toFixed(1) : '—'}</td>
                  <td>{r.trend?.adx14 ? Number(r.trend.adx14).toFixed(1) : '—'}</td>
                  <td className={dirClass(sig.trend)}>{sig.trend ? (sig.trend === 'BULLISH' ? '🟢' : '🔴') : '—'}</td>
                  <td className={dirClass(sig.macd)}>{sig.macd || '—'}</td>
                  <td className={sig.vwapPosition === 'ABOVE' ? 'bull' : 'bear'}>{sig.vwapPosition || '—'}</td>
                  <td style={{ fontSize: 10, color: 'var(--faint)' }}>{pivotPos}</td>
                </tr>
              )
            })}
          </tbody>
        </table>
      </div>
    </div>
  )
}

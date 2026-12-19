import { ReactNode, useCallback, useEffect, useRef, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { AnalysisResult, bulkAnalysis, WatchItem } from '../../api/live'
import SymbolInput from '../../components/SymbolInput'
import { apiErrorText } from '../../components/useSubmit'
import './live-watchlist.css'

/**
 * React port of templates/live/watchlist.html. The list lives in localStorage
 * under the same key as the classic page (and the heatmap's "Add to watchlist"),
 * so both UIs share it.
 */

const STORAGE_KEY = 'angleapp-watchlist-v1'
const SUGGESTED: { group: string; items: [string, string][] }[] = [
  { group: 'NSE Indices', items: [['Nifty 50', 'Nifty 50'], ['Nifty Bank', 'Bank Nifty'], ['Nifty IT', 'Nifty IT'], ['Nifty Midcap 50', 'Nifty Midcap 50'], ['Sensex', 'Sensex (BSE)']] },
  {
    group: 'NSE Large Cap',
    items: [
      ['HDFCBANK-EQ', 'HDFC Bank'], ['RELIANCE-EQ', 'Reliance Industries'], ['TCS-EQ', 'TCS'], ['INFY-EQ', 'Infosys'], ['ICICIBANK-EQ', 'ICICI Bank'],
      ['SBIN-EQ', 'SBI'], ['BHARTIARTL-EQ', 'Bharti Airtel'], ['AXISBANK-EQ', 'Axis Bank'], ['ITC-EQ', 'ITC'], ['LT-EQ', 'L&T'],
      ['KOTAKBANK-EQ', 'Kotak Mahindra Bank'], ['HINDUNILVR-EQ', 'HUL'], ['WIPRO-EQ', 'Wipro'], ['HCLTECH-EQ', 'HCL Tech'], ['MARUTI-EQ', 'Maruti Suzuki'],
      ['SUNPHARMA-EQ', 'Sun Pharma'], ['TITAN-EQ', 'Titan'], ['ULTRACEMCO-EQ', 'UltraTech Cement'], ['BAJFINANCE-EQ', 'Bajaj Finance'], ['ONGC-EQ', 'ONGC']
    ]
  },
  { group: 'MCX Commodities', items: [['CRUDEOIL19NOV26FUT', 'Crude Oil (Nov 26)'], ['GOLD-I', 'Gold'], ['SILVER-I', 'Silver'], ['NATURALGAS-I', 'Natural Gas']] }
]
const INTERVALS: [string, string][] = [
  ['ONE_DAY', 'Daily — full 7-TF stack'], ['FOUR_HOUR', '4-Hour — 6-TF stack'], ['ONE_HOUR', '1-Hour — 3-TF stack'],
  ['THIRTY_MINUTE', '30-Min'], ['FIFTEEN_MINUTE', '15-Min']
]
const DAYS: [number, string][] = [[60, '60 days'], [90, '90 days'], [120, '120 days'], [300, '300 days (for EMA200)']]

const fmt = (v: number | null | undefined) =>
  v == null ? '—' : Number(v).toLocaleString('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })

function readList(): WatchItem[] {
  try {
    const l = JSON.parse(localStorage.getItem(STORAGE_KEY) || '[]')
    return Array.isArray(l) ? l.map((w) => ({ symbol: w.symbol, interval: w.interval ?? 'ONE_DAY', days: w.days ?? 60 })) : []
  } catch {
    return []
  }
}

export default function WatchlistPage() {
  const navigate = useNavigate()
  const [list, setList] = useState<WatchItem[]>(readList)
  const [results, setResults] = useState<AnalysisResult[] | null>(null)
  const [loading, setLoading] = useState(false)
  const [live, setLive] = useState(false)
  const [updated, setUpdated] = useState('')
  const [modal, setModal] = useState(false)
  const [toast, setToast] = useState<{ text: string; kind: 'ok' | 'err' } | null>(null)
  const timer = useRef<number>()

  const showToast = (text: string, kind: 'ok' | 'err') => {
    setToast({ text, kind })
    window.setTimeout(() => setToast(null), 2500)
  }

  const save = (l: WatchItem[]) => {
    localStorage.setItem(STORAGE_KEY, JSON.stringify(l))
    setList(l)
  }

  const refresh = useCallback(async () => {
    window.clearTimeout(timer.current)
    if (!list.length) return setResults(null)
    setLoading(true)
    try {
      const r = await bulkAnalysis(list, live)
      setResults(r)
      setUpdated(`Updated ${new Date().toLocaleTimeString('en-IN', { timeZone: 'Asia/Kolkata' })} IST`)
      if (live) {
        // Refresh again at the soonest next candle close across all symbols.
        const times = r.map((x) => x.market?.nextCandleAt).filter(Boolean).map((t) => new Date(t!).getTime())
        if (times.length) timer.current = window.setTimeout(() => refreshRef.current(), Math.max(1000, Math.min(...times) - Date.now()))
      }
    } catch (e) {
      showToast(`Refresh failed: ${apiErrorText(e)}`, 'err')
    } finally {
      setLoading(false)
    }
  }, [list, live])
  const refreshRef = useRef(refresh)
  refreshRef.current = refresh

  // Refetch whenever the list or live mode changes.
  useEffect(() => {
    refresh()
    return () => window.clearTimeout(timer.current)
  }, [refresh])

  const add = (item: WatchItem) => {
    if (list.some((w) => w.symbol === item.symbol)) {
      showToast(`${item.symbol} already in watchlist`, 'err')
      return setModal(false)
    }
    save([...list, item])
    setModal(false)
    showToast(`${item.symbol} added`, 'ok')
  }
  const remove = (symbol: string) => {
    save(list.filter((w) => w.symbol !== symbol))
    showToast(`${symbol} removed`, 'ok')
  }

  const bull = results?.filter((r) => r.conclusion?.primaryBias === 'BULLISH').length ?? 0
  const bear = results?.filter((r) => r.conclusion?.primaryBias === 'BEARISH').length ?? 0
  const mix = (results?.length ?? 0) - bull - bear

  return (
    <div className="wl-page">
      <div className="toolbar">
        <div className="page-title">Watchlist</div>
        <button type="button" className="btn primary" onClick={() => setModal(true)}>+ Add Symbol</button>
        <button type="button" className={`btn live-btn ${live ? 'on' : 'off'}`} onClick={() => setLive((v) => !v)}>
          <span style={{ width: 8, height: 8, borderRadius: '50%', background: live ? '#fff' : '#888', display: 'inline-block' }} />
          <span>{live ? '🔴 LIVE ON' : 'Live OFF'}</span>
        </button>
        {loading && <div><span className="spinner" /></div>}
        {list.length > 0 && (
          <button type="button" className="btn" style={{ marginLeft: 'auto' }} onClick={refresh} disabled={loading}>↻ Refresh</button>
        )}
      </div>

      {!list.length ? (
        <div className="empty">
          <div className="icon">📋</div>
          <p><b>Your watchlist is empty.</b></p>
          <p>Click <b>+ Add Symbol</b> to start tracking stocks.</p>
          <p style={{ fontSize: 12, marginTop: 8 }}>Suggestions: HDFCBANK-EQ &nbsp;|&nbsp; RELIANCE-EQ &nbsp;|&nbsp; Nifty 50 &nbsp;|&nbsp; CRUDEOIL19NOV26FUT</p>
        </div>
      ) : (
        <>
          {results && (
            <div className="stats" style={{ display: 'flex' }}>
              <span className="stat-pill stat-total">{results.length} symbols</span>
              {bull > 0 && <span className="stat-pill stat-bull">{bull} Bullish</span>}
              {bear > 0 && <span className="stat-pill stat-bear">{bear} Bearish</span>}
              {mix > 0 && <span className="stat-pill stat-mix">{mix} Mixed</span>}
              <span>{updated}</span>
            </div>
          )}
          <div style={{ background: 'var(--surface)', border: '1px solid var(--border)', borderRadius: 12, overflow: 'hidden' }}>
            <table className="wl-table">
              <thead>
                <tr>
                  <th>Symbol</th><th>Price</th><th>Bias</th><th>Confidence</th><th>Setup</th><th>Trade</th><th>Market</th><th />
                </tr>
              </thead>
              <tbody className={loading ? 'shimmer' : ''}>
                {(results ?? list.map((w) => ({ symbol: w.symbol, status: 'PENDING' } as AnalysisResult))).map((r) => {
                  const w = list.find((x) => x.symbol === r.symbol)
                  if (!w) return null // removed while a refresh was in flight
                  const meta = `${w.interval.replace('_', ' ')} · ${w.days}d`
                  const del = (
                    <td onClick={(e) => e.stopPropagation()}>
                      <button type="button" className="del-btn" title="Remove" onClick={() => remove(r.symbol)}>✕</button>
                    </td>
                  )
                  if (r.status === 'ERROR' || r.status === 'PENDING') {
                    return (
                      <tr key={r.symbol}>
                        <td>
                          <div className="sym-name" style={{ color: 'var(--faint)' }}>{r.symbol}</div>
                          <div className="sym-meta">{meta}</div>
                        </td>
                        <td colSpan={6} style={{ color: r.status === 'ERROR' ? '#dc2626' : 'var(--faint)', fontSize: 12 }}>
                          {r.status === 'ERROR' ? r.error || 'Failed' : 'Loading…'}
                        </td>
                        {del}
                      </tr>
                    )
                  }
                  return <Row key={r.symbol} r={r} meta={meta} del={del}
                    onOpen={() => navigate(`/live/analysis?symbol=${encodeURIComponent(r.symbol)}&interval=${w.interval}&days=${w.days}`)} />
                })}
              </tbody>
            </table>
          </div>
        </>
      )}

      {modal && <AddModal onAdd={add} onClose={() => setModal(false)} onError={(t) => showToast(t, 'err')} />}
      {toast && <div id="toast" className={toast.kind} style={{ display: 'block' }}>{toast.text}</div>}
    </div>
  )
}

function Row({ r, meta, del, onOpen }: { r: AnalysisResult; meta: string; del: ReactNode; onOpen: () => void }) {
  const conc = r.conclusion ?? {}
  const trade = r.tradeSuggestion ?? {}
  const price = r.price ?? {}
  const mkt = r.market ?? {}
  const bias = conc.primaryBias
  const dir = trade.direction ?? ''
  const up = (price.change ?? 0) >= 0
  return (
    <tr className={bias === 'BULLISH' ? 'row-bull' : bias === 'BEARISH' ? 'row-bear' : 'row-mix'} onClick={onOpen}>
      <td>
        <div className="sym-name">{r.symbol || '—'}</div>
        <div className="sym-meta"><span className="exch-badge">{r.exchange ?? ''}</span> {meta}</div>
      </td>
      <td>
        <div className="ltp">{price.ltp ? `₹${fmt(price.ltp)}` : '—'}</div>
        <div className={`chg ${up ? 'up' : 'down'}`}>
          {price.change ? `${up ? '+' : ''}${fmt(price.change)} (${fmt(price.changePercent)}%)` : ''}
        </div>
      </td>
      <td>
        <span className={bias === 'BULLISH' ? 'bias-bull' : bias === 'BEARISH' ? 'bias-bear' : 'bias-none'}>
          {bias === 'BULLISH' ? '🟢 BULLISH' : bias === 'BEARISH' ? '🔴 BEARISH' : '—'}
        </span>
      </td>
      <td><span className={`conf conf-${(conc.confidence ?? '').toLowerCase()}`}>{conc.confidence || '—'}</span></td>
      <td style={{ fontSize: 12, color: 'var(--faint)' }}>{(conc.tradeSetup ?? '').replace(/_/g, ' ') || '—'}</td>
      <td>
        <span className={`trade-dir ${dir === 'LONG' ? 'td-long' : dir === 'SHORT' ? 'td-short' : 'td-notrade'}`}>{dir || 'NO TRADE'}</span>
        {trade.timing === 'NOW' && <span className="timing-badge t-now">NOW</span>}
        {trade.timing === 'WAIT' && <span className="timing-badge t-wait">WAIT</span>}
      </td>
      <td>
        <span className={mkt.status === 'OPEN' ? 'bias-bull' : 'bias-none'} style={{ fontSize: 12 }}>{mkt.status || '—'}</span>
        <div style={{ fontSize: 11, color: 'var(--faint)' }}>{mkt.sessionProgress?.split('(')[1]?.replace(')', '') ?? ''}</div>
      </td>
      {del}
    </tr>
  )
}

function AddModal({ onAdd, onClose, onError }: { onAdd: (w: WatchItem) => void; onClose: () => void; onError: (t: string) => void }) {
  const [pick, setPick] = useState('Nifty 50')
  const [custom, setCustom] = useState('')
  const [iv, setIv] = useState('ONE_DAY')
  const [days, setDays] = useState(60)

  const submit = () => {
    const symbol = pick === '__custom__' ? custom.trim() : pick
    if (!symbol) return onError('Select or enter a symbol')
    onAdd({ symbol, interval: iv, days })
  }

  return (
    <div className="modal-backdrop open" onClick={(e) => e.target === e.currentTarget && onClose()}>
      <div className="modal">
        <h2>Add Symbol to Watchlist</h2>
        <div className="field">
          <label>Symbol</label>
          <select value={pick} onChange={(e) => setPick(e.target.value)}>
            {SUGGESTED.map((g) => (
              <optgroup key={g.group} label={`── ${g.group}`}>
                {g.items.map(([v, l]) => <option key={v} value={v}>{l}</option>)}
              </optgroup>
            ))}
            <optgroup label="── Custom">
              <option value="__custom__">Other — type symbol manually...</option>
            </optgroup>
          </select>
        </div>
        {pick === '__custom__' && (
          <div className="field">
            <label>Custom Symbol</label>
            <SymbolInput value={custom} onChange={setCustom} placeholder="e.g. BAJAJFINSV-EQ" autoFocus
              onKeyDown={(e) => e.key === 'Enter' && submit()} />
          </div>
        )}
        <div className="field">
          <label>Interval (MTF highest timeframe)</label>
          <select value={iv} onChange={(e) => setIv(e.target.value)}>
            {INTERVALS.map(([v, l]) => <option key={v} value={v}>{l}</option>)}
          </select>
        </div>
        <div className="field">
          <label>Warmup History</label>
          <select value={days} onChange={(e) => setDays(Number(e.target.value))}>
            {DAYS.map(([v, l]) => <option key={v} value={v}>{l}</option>)}
          </select>
        </div>
        <div className="modal-footer">
          <button type="button" className="btn" onClick={onClose}>Cancel</button>
          <button type="button" className="btn primary" onClick={submit}>Add to Watchlist</button>
        </div>
      </div>
    </div>
  )
}

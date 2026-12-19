import { FormEvent, useEffect, useRef, useState } from 'react'
import {
  compareHedges,
  getExpiries,
  getFuturesPrice,
  getHedgeInstruments,
  getLtp,
  getOptionPremium,
  getStrikes,
  HedgeInstrument,
  HedgeResult
} from '../../api/hedge'
import PageState from '../../components/PageState'
import { apiErrorText } from '../../components/useSubmit'
import { useApi } from '../../hooks/useApi'
import HedgeResults from './HedgeResults'
import './hedge.css'

/** React port of templates/hedge/compare.html. */
export default function HedgePage() {
  const { data, error, reload } = useApi(getHedgeInstruments)
  return (
    <div className="hc-page">
      <div className="hc-head">
        <h1>Hedge Strategy Comparison</h1>
        <p>Compare Protective/Married PUT, Covered Call, Collar and Futures Hedge — scored against live RSI, ADX and EMA-21.</p>
      </div>
      <PageState data={data} error={error} reload={reload} what="instruments">
        {(list) => <Hedge instruments={list} />}
      </PageState>
    </div>
  )
}

type Field = 'entryPrice' | 'putPremium' | 'callPremium' | 'futurePrice'
type Side = 'put' | 'call'
type Form = {
  symbolToken: string
  nse: string
  entryPrice: string
  quantity: string
  expiry: string
  putStrike: string
  putPremium: string
  callStrike: string
  callPremium: string
  futurePrice: string
}

const EMPTY: Form = {
  symbolToken: '', nse: '', entryPrice: '', quantity: '', expiry: '',
  putStrike: '', putPremium: '', callStrike: '', callPremium: '', futurePrice: ''
}

/** "28 Nov 2026 (21d)" */
function expiryLabel(d: string) {
  const [y, m, day] = d.split('-').map(Number)
  const dt = new Date(y, m - 1, day)
  const diff = Math.round((dt.getTime() - Date.now()) / 86400000)
  return `${dt.toLocaleDateString('en-IN', { day: 'numeric', month: 'short', year: 'numeric' })} (${diff}d)`
}

function Hedge({ instruments }: { instruments: HedgeInstrument[] }) {
  const [f, setF] = useState<Form>(EMPTY)
  const [expiries, setExpiries] = useState<string[] | null>(null)
  const [expiryMsg, setExpiryMsg] = useState('— select instrument first —')
  const [strikes, setStrikes] = useState<string[] | null>(null)
  const [strikeMsg, setStrikeMsg] = useState('— load strikes —')
  const [errs, setErrs] = useState<Partial<Record<'ltp' | 'put' | 'call' | 'fut', string>>>({})
  const [flash, setFlash] = useState<Partial<Record<Field, boolean>>>({})
  const [refreshing, setRefreshing] = useState(false)
  const [refreshStatus, setRefreshStatus] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [result, setResult] = useState<HedgeResult | null>(null)
  const [saved, setSaved] = useState<HedgeResult | null>(null)
  const resultsRef = useRef<HTMLDivElement>(null)

  // Latest form values for async callbacks (avoids stale closures).
  const fRef = useRef(f)
  fRef.current = f
  const patch = (p: Partial<Form>) => setF((prev) => ({ ...prev, ...p }))
  const setErr = (k: keyof typeof errs, msg: string | null) => setErrs((prev) => ({ ...prev, [k]: msg ?? undefined }))

  const flashField = (k: Field) => {
    setFlash((prev) => ({ ...prev, [k]: true }))
    window.setTimeout(() => setFlash((prev) => ({ ...prev, [k]: false })), 2000)
  }

  // ── Option chain ──────────────────────────────────────────────────

  const loadStrikes = async (underlying: string, expiry: string) => {
    if (!underlying || !expiry) return
    setStrikes(null)
    setStrikeMsg('Loading…')
    try {
      const list = await getStrikes(underlying, expiry)
      if (!list.length) return setStrikeMsg('No strikes found')
      setStrikes(list)
      // Keep the current pick if it is still offered, else the first strike (like the old <select>).
      const cur = fRef.current
      patch({
        putStrike: list.includes(cur.putStrike) ? cur.putStrike : list[0],
        callStrike: list.includes(cur.callStrike) ? cur.callStrike : list[0]
      })
    } catch (e) {
      setStrikeMsg(`Error: ${apiErrorText(e)}`)
    }
  }

  const loadExpiries = async (underlying: string) => {
    const u = underlying.trim().toUpperCase()
    setExpiries(null)
    if (!u) return setExpiryMsg('Select instrument first')
    setExpiryMsg('Loading…')
    try {
      const list = await getExpiries(u)
      if (!list.length) return setExpiryMsg('No expiries found')
      setExpiries(list)
      patch({ expiry: list[0] })
      loadStrikes(u, list[0])
    } catch (e) {
      setExpiryMsg(apiErrorText(e))
    }
  }

  const onInstrument = (token: string) => {
    const nse = instruments.find((i) => i.symbolToken === token)?.nseSymbol ?? ''
    patch({ symbolToken: token, entryPrice: '', nse })
    loadExpiries(nse)
  }

  const autoSelectStrike = (side: Side, mode: 'atm' | '3' | '5' | 'zerocost') => {
    const spot = parseFloat(f.entryPrice)
    if (!spot) return setErr('ltp', 'Enter Entry Price first')
    const opts = (strikes ?? []).map(Number).filter((v) => !isNaN(v))
    if (!opts.length) return
    let target = spot
    if (mode === '3') target = side === 'put' ? spot * 0.97 : spot * 1.03
    else if (mode === '5') target = side === 'put' ? spot * 0.95 : spot * 1.05
    else if (mode === 'zerocost') {
      const ps = parseFloat(f.putStrike)
      target = ps ? 2 * spot - ps : spot * 1.03
    }
    const closest = opts.reduce((a, b) => (Math.abs(b - target) < Math.abs(a - target) ? b : a))
    const value = (strikes ?? []).find((s) => Number(s) === closest) ?? String(closest)
    patch(side === 'put' ? { putStrike: value } : { callStrike: value })
  }

  // ── Live prices (each returns true on success) ─────────────────────

  const fetchLivePrice = async () => {
    setErr('ltp', null)
    const token = fRef.current.symbolToken
    if (!token) {
      setErr('ltp', 'Select an instrument from the dropdown first.')
      return false
    }
    try {
      patch({ entryPrice: (await getLtp(token)).toFixed(2) })
      flashField('entryPrice')
      return true
    } catch (e) {
      setErr('ltp', `LTP error: ${apiErrorText(e)}`)
      return false
    }
  }

  const fetchFuturesPrice = async () => {
    setErr('fut', null)
    const u = fRef.current.nse.trim().toUpperCase()
    if (!u) {
      setErr('fut', 'Select an instrument first.')
      return false
    }
    try {
      patch({ futurePrice: (await getFuturesPrice(u)).toFixed(2) })
      flashField('futurePrice')
      return true
    } catch (e) {
      setErr('fut', apiErrorText(e))
      return false
    }
  }

  const fetchOptionPremium = async (side: Side) => {
    const key = side
    setErr(key, null)
    const cur = fRef.current
    const u = cur.nse.trim().toUpperCase()
    const strike = side === 'put' ? cur.putStrike : cur.callStrike
    const missing = !u ? 'Enter NSE Symbol first (e.g. HDFCBANK).' : !strike ? 'Select a strike first.' : !cur.expiry ? 'Select an expiry date first.' : null
    if (missing) {
      setErr(key, missing)
      return false
    }
    try {
      const ltp = await getOptionPremium(u, strike, side === 'put' ? 'PE' : 'CE', cur.expiry)
      const v = ltp.toFixed(2)
      patch(side === 'put' ? { putPremium: v } : { callPremium: v })
      flashField(side === 'put' ? 'putPremium' : 'callPremium')
      return true
    } catch (e) {
      setErr(key, apiErrorText(e))
      return false
    }
  }

  const refreshAll = async () => {
    setRefreshing(true)
    setRefreshStatus('')
    const ok = (await Promise.all([fetchLivePrice(), fetchFuturesPrice(), fetchOptionPremium('put'), fetchOptionPremium('call')])).filter(Boolean).length
    setRefreshing(false)
    setRefreshStatus(`✓ ${ok}/4 prices updated`)
    window.setTimeout(() => setRefreshStatus(''), 3000)
  }

  // Clear the "Enter Entry Price first" hint after a few seconds, like the old page.
  useEffect(() => {
    if (!errs.ltp) return
    const t = window.setTimeout(() => setErr('ltp', null), 4000)
    return () => window.clearTimeout(t)
  }, [errs.ltp])

  // ── Analyze ───────────────────────────────────────────────────────

  const analyze = async (e: FormEvent) => {
    e.preventDefault()
    setBusy(true)
    setError(null)
    setResult(null)
    const dte = f.expiry ? Math.max(1, Math.round((new Date(f.expiry).getTime() - Date.now()) / 86400000)) : 30
    try {
      const r = await compareHedges({
        symbolToken: f.symbolToken,
        entryPrice: parseFloat(f.entryPrice),
        quantity: parseInt(f.quantity, 10),
        putStrike: parseFloat(f.putStrike),
        putPremium: parseFloat(f.putPremium),
        callStrike: parseFloat(f.callStrike),
        callPremium: parseFloat(f.callPremium),
        futurePrice: parseFloat(f.futurePrice),
        daysToExpiry: dte
      })
      setResult(r)
      window.setTimeout(() => resultsRef.current?.scrollIntoView({ behavior: 'smooth', block: 'start' }), 50)
    } catch (err) {
      setError(apiErrorText(err))
    } finally {
      setBusy(false)
    }
  }

  const fieldStyle = (k: Field) => ({ flex: 1, ...(flash[k] ? { borderColor: '#16a34a' } : {}) })
  const errText = (msg?: string) =>
    msg ? <span style={{ fontSize: 11.5, color: '#dc2626', marginTop: 2 }}>{msg}</span> : null

  const strikeOptions = strikes
    ? strikes.map((s) => <option key={s} value={s}>₹{s}</option>)
    : <option value="">{strikeMsg}</option>

  return (
    <>
      <form onSubmit={analyze}>
        {/* Step 1 */}
        <div className="hc-step-card">
          <StepHead n={1} title="Stock Position" desc="Select instrument, entry price and expiry" />
          <div className="hc-form-row">
            <div className="hc-form-group" style={{ minWidth: 200, maxWidth: 280 }}>
              <label>Instrument</label>
              <select required value={f.symbolToken} onChange={(e) => onInstrument(e.target.value)}>
                <option value="">— select —</option>
                {instruments.map((i) => (
                  <option key={i.symbolToken} value={i.symbolToken}>{i.displayName}</option>
                ))}
              </select>
            </div>
            <div className="hc-form-group">
              <label>Entry Price (₹)</label>
              <div style={{ display: 'flex', gap: 6 }}>
                <input type="number" step="0.05" min="1" placeholder="690.00" required style={fieldStyle('entryPrice')}
                  value={f.entryPrice} onChange={(e) => patch({ entryPrice: e.target.value })} />
                <button type="button" className="hc-btn-sm" onClick={fetchLivePrice} title="Fetch live price">⚡ Live</button>
              </div>
              {errText(errs.ltp)}
            </div>
            <div className="hc-form-group" style={{ maxWidth: 140 }}>
              <label>Quantity</label>
              <input type="number" min="1" placeholder="250" required value={f.quantity} onChange={(e) => patch({ quantity: e.target.value })} />
            </div>
            <div className="hc-form-group" style={{ maxWidth: 260 }}>
              <label>Expiry Date</label>
              <select value={expiries ? f.expiry : ''} onChange={(e) => {
                patch({ expiry: e.target.value })
                loadStrikes(f.nse.trim().toUpperCase(), e.target.value)
              }}>
                {expiries ? expiries.map((d) => <option key={d} value={d}>{expiryLabel(d)}</option>) : <option value="">{expiryMsg}</option>}
              </select>
            </div>
          </div>
          <div className="hc-nse-row">
            <span className="hc-nse-label">NSE Symbol (auto-filled):</span>
            <input type="text" placeholder="e.g. HDFCBANK" className="hc-nse-input" value={f.nse}
              onChange={(e) => patch({ nse: e.target.value.toUpperCase() })}
              onBlur={(e) => loadExpiries(e.target.value)} />
            <span className="hc-nse-hint">Edit only if expiry/strikes don't load</span>
          </div>
        </div>

        {/* Step 2 */}
        <div className="hc-step-card">
          <StepHead n={2} title="Option Legs" desc="Select strikes — premiums auto-fetch from Angel" />
          <div className="hc-leg-grid">
            {(['put', 'call'] as Side[]).map((side) => {
              const put = side === 'put'
              const prem: Field = put ? 'putPremium' : 'callPremium'
              return (
                <div key={side} className={`hc-leg-card hc-leg-${side}`}>
                  <div className={`hc-leg-badge hc-badge-${side}`}>
                    {put ? 'PUT  ↓ Downside protection' : 'CALL  ↑ Income / cap upside'}
                  </div>
                  <div className="hc-form-group" style={{ marginBottom: 10 }}>
                    <label>Strike (₹)</label>
                    <select required value={strikes ? (put ? f.putStrike : f.callStrike) : ''}
                      onChange={(e) => patch(put ? { putStrike: e.target.value } : { callStrike: e.target.value })}>
                      {strikeOptions}
                    </select>
                    <div className="hc-chip-row">
                      <button type="button" className="hc-chip" onClick={() => autoSelectStrike(side, 'atm')}>ATM</button>
                      <button type="button" className="hc-chip" onClick={() => autoSelectStrike(side, '3')}>3% OTM</button>
                      <button type="button" className="hc-chip" onClick={() => autoSelectStrike(side, '5')}>5% OTM</button>
                      {!put && (
                        <button type="button" className="hc-chip hc-chip-accent" onClick={() => autoSelectStrike('call', 'zerocost')}>₹0 Collar</button>
                      )}
                    </div>
                  </div>
                  <div className="hc-form-group">
                    <label>Premium (₹/share)</label>
                    <div style={{ display: 'flex', gap: 6 }}>
                      <input type="number" step="0.05" placeholder={put ? '8.00' : '6.00'} required style={fieldStyle(prem)}
                        value={f[prem]} onChange={(e) => patch(put ? { putPremium: e.target.value } : { callPremium: e.target.value })} />
                      <button type="button" className="hc-btn-sm" onClick={() => fetchOptionPremium(side)}>⚡ Fetch</button>
                    </div>
                    {errText(errs[side])}
                  </div>
                </div>
              )
            })}
          </div>
        </div>

        {/* Step 3 */}
        <div className="hc-step-card">
          <StepHead n={3} title="Futures Hedge" desc="Used only for the Futures Hedge strategy comparison" />
          <div className="hc-form-row">
            <div className="hc-form-group" style={{ maxWidth: 320 }}>
              <label>Nearest Futures Price (₹)</label>
              <div style={{ display: 'flex', gap: 6 }}>
                <input type="number" step="0.05" placeholder="692.00" required style={fieldStyle('futurePrice')}
                  value={f.futurePrice} onChange={(e) => patch({ futurePrice: e.target.value })} />
                <button type="button" className="hc-btn-sm" onClick={fetchFuturesPrice}>⚡ Fetch</button>
              </div>
              {errText(errs.fut)}
            </div>
          </div>
        </div>

        <div className="hc-refresh-bar">
          <button type="button" className="hc-btn-sm hc-btn-refresh" disabled={refreshing} onClick={refreshAll}>
            {refreshing ? '⏳ Refreshing…' : '⚡ Refresh All Prices'}
          </button>
          <span style={{ fontSize: 12, color: 'var(--ink-soft)' }}>{refreshStatus}</span>
        </div>

        <div className="hc-actions">
          <button type="submit" className="hc-btn hc-btn-primary" disabled={busy}>
            {busy ? <><span className="hc-spinner" />Analyzing…</> : '⚡ Analyze Strategies'}
          </button>
          {result && (
            <button type="button" className="hc-btn hc-btn-outline" onClick={() => setSaved(result)}>Save Snapshot</button>
          )}
          {saved && (
            <span style={{ fontSize: 12, color: 'var(--ink-soft)' }}>
              ✓ Snapshot saved ({saved.symbol} @ ₹{Number(saved.entryPrice).toFixed(2)})
            </span>
          )}
        </div>
      </form>

      {error && <div className="hc-error">{error}</div>}

      {result && (
        <div ref={resultsRef}>
          <HedgeResults
            d={result}
            saved={saved}
            legs={{ putStrike: f.putStrike, callStrike: f.callStrike, putPremium: f.putPremium }}
            onPickExpiry={(d) => {
              patch({ expiry: d })
              loadStrikes(f.nse.trim().toUpperCase(), d)
            }}
          />
        </div>
      )}
    </>
  )
}

function StepHead({ n, title, desc }: { n: number; title: string; desc: string }) {
  return (
    <div className="hc-step-hdr">
      <span className="hc-step-num">{n}</span>
      <div>
        <div className="hc-step-title">{title}</div>
        <div className="hc-step-desc">{desc}</div>
      </div>
    </div>
  )
}

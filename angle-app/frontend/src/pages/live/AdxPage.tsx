import { CrosshairMode, LineStyle, Time } from 'lightweight-charts'
import { useEffect, useRef, useState } from 'react'
import { useSearchParams } from 'react-router-dom'
import { AdxPoint, AdxSeries, getAdxSeriesFull } from '../../api/live'
import SymbolInput from '../../components/SymbolInput'
import { apiErrorText } from '../../components/useSubmit'
import { useLwChart } from '../../hooks/useLwChart'
import './live-adx.css'

/** React port of templates/live/adx.html — /app/live/adx?symbol=&range=&period= */

const LABELS: Record<string, string> = {
  RANGING: 'Ranging', DEVELOPING: 'Developing', TRENDING: 'Trending', VERY_STRONG: 'Very strong',
  BULLISH: 'Bullish', BEARISH: 'Bearish', NEUTRAL: 'Neutral'
}
const RANGES = [
  { v: '30', l: '1 month' }, { v: '90', l: '3 months' }, { v: '180', l: '6 months' }, { v: '365', l: '1 year' }, { v: '730', l: '2 years' }
]

const fmt = (v: number | null | undefined) =>
  v == null ? '—' : Number(v).toLocaleString('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
const istDate = (d: Date) => d.toLocaleDateString('en-CA', { timeZone: 'Asia/Kolkata' })

function Badge({ p, v }: { p: 's' | 'd'; v: string | null }) {
  return v ? <span className={`badge ${p}-${v}`}>{LABELS[v] ?? v}</span> : <>—</>
}

export default function AdxPage() {
  const [params, setParams] = useSearchParams()
  const symbol = params.get('symbol') ?? ''
  const range = params.get('range') ?? '90'
  const period = params.get('period') ?? '14'

  // Form fields; the URL holds the last submitted query.
  const [fSymbol, setFSymbol] = useState(symbol)
  const [fRange, setFRange] = useState(range)
  const [fPeriod, setFPeriod] = useState(period)
  const [data, setData] = useState<AdxSeries | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [loading, setLoading] = useState(false)

  const submit = () => {
    const s = fSymbol.trim()
    if (!s) return setError('Enter a symbol first')
    setParams({ symbol: s, range: fRange, period: fPeriod }, { replace: true })
  }

  useEffect(() => {
    if (!symbol) return
    let stale = false
    const to = new Date()
    const from = new Date(to.getTime() - Number(range) * 86400000)
    setLoading(true)
    setError(null)
    getAdxSeriesFull(symbol, istDate(from), istDate(to), Number(period))
      .then((d) => {
        if (stale) return
        if (!d.series?.length) {
          setData(null)
          setError('No ADX data for this range')
        } else setData(d)
      })
      .catch((e) => {
        if (stale) return
        setData(null)
        setError(e?.response?.status === 404 ? `Symbol "${symbol}" not found` : `Could not load ADX: ${apiErrorText(e)}`)
      })
      .finally(() => !stale && setLoading(false))
    return () => {
      stale = true
    }
  }, [symbol, range, period])

  return (
    <div className="adx-page">
      <div className="toolbar">
        <div className="page-title">Daily ADX</div>
        <div className="field">
          <label>Symbol</label>
          <SymbolInput value={fSymbol} onChange={setFSymbol} placeholder="e.g. HDFCBANK-EQ" onKeyDown={(e) => e.key === 'Enter' && submit()} />
        </div>
        <div className="field">
          <label>Range</label>
          <select value={fRange} onChange={(e) => setFRange(e.target.value)}>
            {RANGES.map((r) => <option key={r.v} value={r.v}>{r.l}</option>)}
          </select>
        </div>
        <div className="field">
          <label>Period</label>
          <input type="number" min={2} max={50} value={fPeriod} onChange={(e) => setFPeriod(e.target.value)} style={{ width: 70 }} />
        </div>
        <button type="button" className="btn primary" onClick={submit}>Show ADX</button>
        {loading && <span><span className="spinner" /></span>}
        {data && <span className="meta">{data.series.length} days · source: {data.source === 'DB' ? 'saved (DB)' : 'computed'}</span>}
      </div>

      {error && <div className="error" style={{ display: 'block' }}>{error}</div>}

      {!data ? (
        <div className="empty">
          <p><b>Enter a stock symbol to see its day-by-day ADX.</b></p>
          <p style={{ fontSize: 12 }}>
            ADX &lt; 20 ranging · 20–25 developing · 25–40 trending · &gt; 40 very strong. +DI above −DI means bullish, −DI above +DI means bearish.
          </p>
        </div>
      ) : (
        <AdxResult d={data} />
      )}
    </div>
  )
}

function AdxResult({ d }: { d: AdxSeries }) {
  const s = d.series
  const L = d.latest
  const prev = s.length > 1 ? s[s.length - 2] : null
  const chg = prev && L.adx != null && prev.adx != null ? L.adx - prev.adx : null
  return (
    <div>
      <div className="tiles">
        <div className="tile">
          <div className="lbl">ADX</div>
          <div className="val">{fmt(L.adx)}</div>
          <div className={`sub ${chg == null ? '' : chg >= 0 ? 'up' : 'down'}`}>
            {chg == null ? '' : `${chg >= 0 ? '▲' : '▼'} ${Math.abs(chg).toFixed(2)} vs prev day`}
          </div>
        </div>
        <div className="tile"><div className="lbl">Strength</div><div className="val" style={{ fontSize: 15, marginTop: 9 }}><Badge p="s" v={L.strength} /></div></div>
        <div className="tile"><div className="lbl">Direction</div><div className="val" style={{ fontSize: 15, marginTop: 9 }}><Badge p="d" v={L.direction} /></div></div>
        <div className="tile"><div className="lbl">+DI / −DI</div><div className="val" style={{ fontSize: 18 }}>{fmt(L.plusDi)} / {fmt(L.minusDi)}</div></div>
        <div className="tile">
          <div className="lbl">Close</div>
          <div className="val" style={{ fontSize: 18 }}>{fmt(L.close)}</div>
          <div className="sub">{L.date}{L.live && <span className="live-tag">LIVE</span>}</div>
        </div>
      </div>

      <div className="card">
        <h3>{d.symbol} — ADX({d.period}) daily</h3>
        <AdxChart series={s} />
        <div className="legend">
          <span><i style={{ background: '#2563EB' }} />ADX</span>
          <span><i style={{ background: '#16a34a' }} />+DI</span>
          <span><i style={{ background: '#dc2626' }} />−DI</span>
          <span><i style={{ background: '#94a3b8' }} />20 / 25 levels</span>
        </div>
      </div>

      <div className="card">
        <h3>Day by day</h3>
        <div className="tbl-wrap">
          <table>
            <thead>
              <tr>
                <th>Date</th><th className="num">Close</th><th className="num">ADX</th><th className="num">Δ ADX</th>
                <th className="num">+DI</th><th className="num">−DI</th><th>Strength</th><th>Direction</th>
              </tr>
            </thead>
            <tbody>
              {[...s].reverse().map((p, ri) => {
                const pr = s[s.length - 2 - ri]
                const dAdx = pr && p.adx != null && pr.adx != null ? p.adx - pr.adx : null
                const crossedAdx = pr && pr.adx != null && p.adx != null && pr.adx < 25 && p.adx >= 25
                const crossedDi = pr && pr.direction && p.direction && pr.direction !== p.direction && p.direction !== 'NEUTRAL'
                return (
                  <tr key={p.date}>
                    <td>
                      {p.date}
                      {p.live && <span className="live-tag">LIVE</span>}
                      {crossedAdx && <span className="cross">ADX↑25</span>}
                      {crossedDi && <span className="cross">DI cross</span>}
                    </td>
                    <td className="num">{fmt(p.close)}</td>
                    <td className="num"><b>{fmt(p.adx)}</b></td>
                    <td className={`num ${dAdx == null ? '' : dAdx >= 0 ? 'up' : 'down'}`}>
                      {dAdx == null ? '—' : `${dAdx >= 0 ? '+' : ''}${dAdx.toFixed(2)}`}
                    </td>
                    <td className="num">{fmt(p.plusDi)}</td>
                    <td className="num">{fmt(p.minusDi)}</td>
                    <td><Badge p="s" v={p.strength} /></td>
                    <td><Badge p="d" v={p.direction} /></td>
                  </tr>
                )
              })}
            </tbody>
          </table>
        </div>
      </div>
    </div>
  )
}

function AdxChart({ series }: { series: AdxPoint[] }) {
  const ref = useRef<HTMLDivElement>(null)
  const { chart, parts } = useLwChart(ref, { height: 320, rightPriceScale: { borderVisible: false }, timeScale: { borderVisible: false }, crosshair: { mode: CrosshairMode.Normal } }, (c) => {
    const adx = c.addLineSeries({ color: '#2563EB', lineWidth: 2, title: 'ADX' })
    adx.createPriceLine({ price: 20, color: '#94a3b8', lineWidth: 1, lineStyle: LineStyle.Dashed, axisLabelVisible: true, title: '20' })
    adx.createPriceLine({ price: 25, color: '#94a3b8', lineWidth: 1, lineStyle: LineStyle.Dashed, axisLabelVisible: true, title: '25' })
    return {
      adx,
      plus: c.addLineSeries({ color: '#16a34a', lineWidth: 1, title: '+DI', priceLineVisible: false }),
      minus: c.addLineSeries({ color: '#dc2626', lineWidth: 1, title: '−DI', priceLineVisible: false })
    }
  })

  useEffect(() => {
    if (!chart || !parts) return
    const line = (key: 'adx' | 'plusDi' | 'minusDi') =>
      series.filter((p) => p[key] != null).map((p) => ({ time: p.date as Time, value: Number(p[key]) }))
    parts.adx.setData(line('adx'))
    parts.plus.setData(line('plusDi'))
    parts.minus.setData(line('minusDi'))
    chart.timeScale().fitContent()
  }, [chart, parts, series])

  return <div id="adxChart" ref={ref} />
}

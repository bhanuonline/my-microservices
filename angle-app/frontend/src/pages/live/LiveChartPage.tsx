import { CrosshairMode, IChartApi, LineStyle, LogicalRange, MouseEventParams, Time } from 'lightweight-charts'
import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { Link, useSearchParams } from 'react-router-dom'
import { CandlesWithIndicators, getCandlesWithIndicators, getChartInstruments, SignalMarker } from '../../api/live'
import { apiErrorText } from '../../components/useSubmit'
import { useApi } from '../../hooks/useApi'
import { useLiveStream } from '../../hooks/useLiveStream'
import { useLwChart } from '../../hooks/useLwChart'
import './live-chart.css'

/** React port of templates/live/chart.html — /app/live/chart?token=&interval= */

const INTERVALS = [
  { v: 'ONE_MINUTE', l: '1M' }, { v: 'FIVE_MINUTE', l: '5M' }, { v: 'FIFTEEN_MINUTE', l: '15M' }, { v: 'ONE_HOUR', l: '1H' }, { v: 'ONE_DAY', l: '1D' }
]
const STRATEGIES: { group: string; items: [string, string][] }[] = [
  {
    group: 'Consensus (filter false signals)',
    items: [
      ['consensus-2', 'Consensus · 2+ agree (loose)'], ['consensus-3', 'Consensus · 3+ agree (default)'],
      ['consensus-4', 'Consensus · 4+ agree (tight)'], ['consensus-5', 'Consensus · 5+ agree (very strict)']
    ]
  },
  {
    group: 'Single strategy',
    items: [
      ['ensemble', 'ensemble'], ['moving-average-crossover', 'MA crossover'], ['rsi-mean-reversion', 'RSI reversion'],
      ['macd-crossover', 'MACD crossover'], ['ob-retest', 'OB retest (SMC)'], ['sweep-fvg', 'Sweep+FVG (SMC)'],
      ['volume-breakout', 'Volume breakout'], ['bollinger-bounce', 'Bollinger bounce']
    ]
  }
]
type OverlayKey = 'ema9' | 'ema20' | 'ema50' | 'vwap' | 'superTrend'
type PaneKey = 'rsi' | 'macd' | 'vol'
const OVERLAYS: [OverlayKey, string][] = [['ema9', 'EMA 9'], ['ema20', 'EMA 20'], ['ema50', 'EMA 50'], ['vwap', 'VWAP'], ['superTrend', 'SuperTrend']]
const PANES: [PaneKey, string][] = [['rsi', 'RSI'], ['macd', 'MACD'], ['vol', 'Volume']]
const ALL_ON = { ema9: true, ema20: true, ema50: true, vwap: true, superTrend: true }
const PRESETS: Record<string, { label: string; overlays: Record<OverlayKey, boolean>; panes: Record<PaneKey, boolean> }> = {
  compact: { label: 'Compact', overlays: ALL_ON, panes: { rsi: false, macd: false, vol: false } },
  full: { label: 'Full', overlays: ALL_ON, panes: { rsi: true, macd: true, vol: true } },
  priceOnly: {
    label: 'Price only',
    overlays: { ema9: false, ema20: false, ema50: false, vwap: false, superTrend: false },
    panes: { rsi: false, macd: false, vol: false }
  }
}

const fmt = (n: number) => new Intl.NumberFormat('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 }).format(n)
const t = (x: number) => x as Time

export default function LiveChartPage() {
  const [params, setParams] = useSearchParams()
  const { data: instruments } = useApi(getChartInstruments)
  const token = params.get('token') ?? '99926000'
  const interval = params.get('interval') ?? 'FIVE_MINUTE'
  const selected = instruments?.find((i) => i.symbolToken === token)
  const [strategy, setStrategy] = useState('consensus-3')
  const [overlays, setOverlays] = useState<Record<OverlayKey, boolean>>(ALL_ON)
  const [panes, setPanes] = useState<Record<PaneKey, boolean>>({ rsi: true, macd: true, vol: true })
  const [preset, setPreset] = useState<string | null>(null)
  const [data, setData] = useState<CandlesWithIndicators | null>(null)
  const [loadError, setLoadError] = useState<string | null>(null)
  const [hero, setHero] = useState<{ ltp: number; ref: number } | null>(null)
  const [tickInfo, setTickInfo] = useState('—')
  const [popover, setPopover] = useState<{ m: SignalMarker; x: number; y: number } | null>(null)

  const go = (tok: string, iv: string) => setParams({ token: tok, interval: iv })

  // ── Charts ──
  const mainRef = useRef<HTMLDivElement>(null)
  const rsiRef = useRef<HTMLDivElement>(null)
  const macdRef = useRef<HTMLDivElement>(null)
  const volRef = useRef<HTMLDivElement>(null)
  const axis = { timeScale: { timeVisible: true, secondsVisible: false }, crosshair: { mode: CrosshairMode.Normal } }
  const hidden = { timeScale: { visible: false }, crosshair: { mode: CrosshairMode.Normal } }

  const main = useLwChart(mainRef, axis, (c) => ({
    candles: c.addCandlestickSeries({
      upColor: '#31D39B', downColor: '#FF6B70', borderUpColor: '#31D39B', borderDownColor: '#FF6B70', wickUpColor: '#31D39B', wickDownColor: '#FF6B70'
    }),
    ema9: c.addLineSeries({ color: '#F0A63E', lineWidth: 1, title: 'EMA9', priceLineVisible: false, lastValueVisible: false }),
    ema20: c.addLineSeries({ color: '#8577FF', lineWidth: 1, title: 'EMA20', priceLineVisible: false, lastValueVisible: false }),
    ema50: c.addLineSeries({ color: '#4DD9C6', lineWidth: 1, title: 'EMA50', priceLineVisible: false, lastValueVisible: false }),
    vwap: c.addLineSeries({ color: '#7BB4FF', lineWidth: 1, lineStyle: LineStyle.Dashed, title: 'VWAP', priceLineVisible: false, lastValueVisible: false }),
    superTrend: c.addLineSeries({ color: '#31D39B', lineWidth: 2, title: 'SuperTrend', priceLineVisible: false, lastValueVisible: false })
  }))
  const rsi = useLwChart(rsiRef, hidden, (c) => {
    const line = c.addLineSeries({ color: '#8577FF', lineWidth: 1, title: 'RSI14' })
    line.createPriceLine({ price: 70, color: 'rgba(255,107,112,.4)', lineWidth: 1, lineStyle: LineStyle.Dashed, axisLabelVisible: false, title: '' })
    line.createPriceLine({ price: 30, color: 'rgba(49,211,155,.4)', lineWidth: 1, lineStyle: LineStyle.Dashed, axisLabelVisible: false, title: '' })
    return { line }
  })
  const macd = useLwChart(macdRef, hidden, (c) => ({
    line: c.addLineSeries({ color: '#8577FF', lineWidth: 1, title: 'MACD' }),
    signal: c.addLineSeries({ color: '#F0A63E', lineWidth: 1, title: 'Signal' }),
    hist: c.addHistogramSeries({ base: 0, priceLineVisible: false })
  }))
  const vol = useLwChart(volRef, axis, (c) => ({ bars: c.addHistogramSeries({ color: '#8577FF', priceFormat: { type: 'volume' } }) }))

  // Keep the panes scrolled together (logical range: same bar index on every chart).
  useEffect(() => {
    const charts = [main.chart, rsi.chart, macd.chart, vol.chart].filter(Boolean) as IChartApi[]
    if (charts.length < 4) return
    let syncing = false
    const subs = charts.map((src) => {
      const fn = (r: LogicalRange | null) => {
        if (syncing || !r) return
        syncing = true
        charts.forEach((dst) => dst !== src && dst.timeScale().setVisibleLogicalRange(r))
        syncing = false
      }
      src.timeScale().subscribeVisibleLogicalRangeChange(fn)
      return () => src.timeScale().unsubscribeVisibleLogicalRangeChange(fn)
    })
    return () => subs.forEach((u) => u())
  }, [main.chart, rsi.chart, macd.chart, vol.chart])

  // ── Data ──
  const load = useCallback(() => {
    let stale = false
    setLoadError(null)
    getCandlesWithIndicators(token, interval, strategy)
      .then((d) => !stale && setData(d))
      .catch((e) => !stale && setLoadError(apiErrorText(e)))
    return () => {
      stale = true
    }
  }, [token, interval, strategy])
  useEffect(load, [load])

  useEffect(() => {
    const m = main.parts
    if (!data || !m || !rsi.parts || !macd.parts || !vol.parts) return
    const candles = (data.candles ?? []).map((c) => ({ time: t(c.time), open: +c.open, high: +c.high, low: +c.low, close: +c.close }))
    m.candles.setData(candles)
    vol.parts.bars.setData(
      (data.candles ?? []).map((c) => ({ time: t(c.time), value: +c.volume || 0, color: +c.close >= +c.open ? 'rgba(49,211,155,.5)' : 'rgba(255,107,112,.5)' }))
    )
    const ind = data.indicators ?? {}
    const pts = (k: keyof typeof ind) => (ind[k] ?? []).map((p) => ({ time: t(p.time), value: +p.value }))
    ;(['ema9', 'ema20', 'ema50', 'vwap', 'superTrend'] as const).forEach((k) => m[k].setData(pts(k)))
    rsi.parts.line.setData(pts('rsi14'))
    macd.parts.line.setData(pts('macd'))
    macd.parts.signal.setData(pts('macdSignal'))
    macd.parts.hist.setData((ind.macdHistogram ?? []).map((p) => ({ time: t(p.time), value: +p.value, color: p.color })))
    m.candles.setMarkers(
      (data.signals ?? []).map((s) => ({ time: t(s.time), position: s.position, color: s.color, shape: s.shape, text: s.text, id: s.id }))
    )
    main.chart?.timeScale().fitContent()
    if (candles.length) setHero({ ltp: candles[candles.length - 1].close, ref: candles[0].close })
  }, [data, main.parts, main.chart, rsi.parts, macd.parts, vol.parts])

  // ── Overlay visibility ──
  useEffect(() => {
    if (!main.parts) return
    OVERLAYS.forEach(([k]) => main.parts![k].applyOptions({ visible: overlays[k] }))
  }, [overlays, main.parts])

  const applyPreset = (name: string) => {
    setOverlays(PRESETS[name].overlays)
    setPanes(PRESETS[name].panes)
    setPreset(name)
  }

  // ── Signal popover ──
  const signals = data?.signals
  useEffect(() => {
    const c = main.chart
    if (!c) return
    const onClick = (p: MouseEventParams) => {
      const m = p.time != null ? signals?.find((s) => s.time === p.time) : undefined
      if (!m || !mainRef.current) return setPopover(null)
      const rect = mainRef.current.getBoundingClientRect()
      setPopover({ m, x: Math.min(window.innerWidth - 360, rect.left + (p.point?.x ?? 100) + 12), y: rect.top + (p.point?.y ?? 100) + 12 })
    }
    c.subscribeClick(onClick)
    return () => c.unsubscribeClick(onClick)
  }, [main.chart, signals])

  // ── Live updates ──
  const heroRef = useRef(hero)
  heroRef.current = hero
  const status = useLiveStream([token], {
    candle: (c) => {
      if (c?.interval !== interval || !main.parts) return
      main.parts.candles.update({ time: t(Math.floor(c.ts / 1000)), open: +c.open, high: +c.high, low: +c.low, close: +c.close })
    },
    tick: (k) => {
      if (k?.ltp == null) return
      setTickInfo(`Last tick: ${fmt(+k.ltp)} @ ${new Date(k.ts).toLocaleTimeString()}`)
      if (heroRef.current) setHero({ ltp: +k.ltp, ref: heroRef.current.ref })
    }
  })

  const heroView = useMemo(() => {
    if (!hero) return null
    const diff = hero.ltp - hero.ref
    const up = diff >= 0
    return { up, ltp: fmt(hero.ltp), chg: `${up ? '+' : ''}${fmt(diff)} (${up ? '+' : ''}${((diff / hero.ref) * 100).toFixed(2)}%)` }
  }, [hero])

  return (
    <div className="lc-page" onClick={(e) => !(e.target as HTMLElement).closest('.marker-popover, #chart') && setPopover(null)}>
      <div className="head">
        <div className="head-left">
          <h1>{selected?.symbol ?? token}</h1>
          <div className="subtitle">{selected?.exchange ?? 'NSE'} · {token}</div>
        </div>
        <div className="head-right">
          <select value={token} onChange={(e) => go(e.target.value, interval)}>
            {!selected && <option value={token}>{token}</option>}
            {instruments?.map((i) => <option key={i.symbolToken} value={i.symbolToken}>{i.symbol} ({i.exchange})</option>)}
          </select>
          <div className="interval-tabs">
            {INTERVALS.map((iv) => (
              <Link key={iv.v} to={`?token=${token}&interval=${iv.v}`} className={interval === iv.v ? 'on' : ''}>{iv.l}</Link>
            ))}
          </div>
        </div>
      </div>

      <div className="price-hero">
        <div className={`ltp ${heroView ? (heroView.up ? 'up' : 'down') : ''}`}>{heroView?.ltp ?? '—'}</div>
        <div className={`change ${heroView ? (heroView.up ? 'up' : 'down') : ''}`}>{heroView?.chg ?? '—'}</div>
      </div>

      <div className="toolbar">
        <span className="lbl">Overlays:</span>
        {OVERLAYS.map(([k, l]) => (
          <label key={k}>
            <input type="checkbox" checked={overlays[k]} onChange={(e) => { setOverlays({ ...overlays, [k]: e.target.checked }); setPreset(null) }} /> {l}
          </label>
        ))}
        <span className="sep" />
        <span className="lbl">Panes:</span>
        {PANES.map(([k, l]) => (
          <label key={k}>
            <input type="checkbox" checked={panes[k]} onChange={(e) => { setPanes({ ...panes, [k]: e.target.checked }); setPreset(null) }} /> {l}
          </label>
        ))}
        <span className="sep" />
        <span className="lbl">Preset:</span>
        {Object.entries(PRESETS).map(([k, p]) => (
          <button key={k} type="button" className={`preset-btn${preset === k ? ' active' : ''}`} onClick={() => applyPreset(k)}>{p.label}</button>
        ))}
        <span className="sep" />
        <span className="lbl">Signals:</span>
        <select value={strategy} onChange={(e) => setStrategy(e.target.value)}>
          {STRATEGIES.map((g) => (
            <optgroup key={g.group} label={g.group}>
              {g.items.map(([v, l]) => <option key={v} value={v}>{l}</option>)}
            </optgroup>
          ))}
        </select>
      </div>

      <div className="chart-card">
        <div id="chart" ref={mainRef} />
        {/* Panes stay mounted when hidden so re-showing needs no reload. */}
        <div style={{ display: panes.rsi ? 'block' : 'none' }}>
          <div className="pane-label">RSI (14)</div>
          <div id="rsiChart" ref={rsiRef} />
        </div>
        <div style={{ display: panes.macd ? 'block' : 'none' }}>
          <div className="pane-label">MACD (12,26,9)</div>
          <div id="macdChart" ref={macdRef} />
        </div>
        <div style={{ display: panes.vol ? 'block' : 'none' }}>
          <div className="pane-label">Volume</div>
          <div id="volChart" ref={volRef} />
        </div>
      </div>

      <div className="status-bar">
        <div id="status" className={status === 'open' ? 'live' : 'off'}>
          <span className="dot" />
          <span>{status === 'open' ? 'Live' : status === 'connecting' ? 'Reconnecting…' : 'Disconnected'}</span>
        </div>
        <div>{loadError ? `Load failed: ${loadError}` : tickInfo}</div>
      </div>

      {popover && <Popover m={popover.m} x={popover.x} y={popover.y} />}
    </div>
  )
}

function Popover({ m, x, y }: { m: SignalMarker; x: number; y: number }) {
  const d = m.detail ?? {}
  return (
    <div className="marker-popover" style={{ display: 'block', left: x, top: y }}>
      <h4>{d.action ?? m.text} · {d.strategy ?? ''}</h4>
      {!!d.agreedStrategies?.length && (
        <div className="rationale" style={{ margin: '0 0 8px', padding: 0, border: 0, color: 'var(--ink)' }}>
          Agreed: <b>{d.agreedStrategies.join(', ')}</b>
        </div>
      )}
      {d.entry != null && <div className="row"><span className="k">Entry (avg)</span><span className="v">{fmt(+d.entry)}</span></div>}
      {d.stop != null && <div className="row"><span className="k">Stop (widest)</span><span className="v">{fmt(+d.stop)}</span></div>}
      {d.target != null && <div className="row"><span className="k">Target (nearest)</span><span className="v">{fmt(+d.target)}</span></div>}
      {d.rationale && <div className="rationale">{d.rationale}</div>}
    </div>
  )
}

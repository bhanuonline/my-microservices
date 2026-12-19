import { ReactNode, useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { Link, useParams, useSearchParams } from 'react-router-dom'
import { getAdxSeries, getHeatmapIndex, getHeatmapOverview, HmSignal, IndexDetail, StockRow, Verdict } from '../../api/heatmap'
import { useApi } from '../../hooks/useApi'
import { BEAR, BULL, Colour, f1, GREY, hmDate, money, VERDICT } from './hm'
import Segmented from './Segmented'
import './heatmap.css'

/** React port of templates/heatmap/detail.html — /app/heatmap/:code (?symbol= selects a company). */

type Op = '>' | '<'
type Ema = 'any' | 'a20' | 'a50' | 'a200' | 'stack' | 'b200' | 'dma' | 'bdma'
type Horizon = 'st' | 'lt'
type Sig = 'all' | 'buy' | 'hold' | 'sell'
type ColorBy = 'signal' | 'trend' | 'ema200'
type SortBy = 'score' | 'adx' | 'rsi'
type Filters = { op: Op; threshold: number; ema: Ema; horizon: Horizon; sig: Sig; colorBy: ColorBy; sortBy: SortBy }

type Row = StockRow & { d20: number | null; d50: number | null; d200: number | null; ddma: number | null; bullDi: boolean }

const pct = (a: number | null, b: number | null) => (a != null && b ? (a / b - 1) * 100 : null)
const enrich = (r: StockRow): Row => ({
  ...r,
  d20: pct(r.close, r.ema20),
  d50: pct(r.close, r.ema50),
  d200: pct(r.close, r.ema200),
  ddma: pct(r.close, r.sma200),
  bullDi: r.plusDi != null && r.minusDi != null && r.plusDi >= r.minusDi
})

const isBuy = (v: Verdict) => v === 'BUY' || v === 'STRONG_BUY'
const isSell = (v: Verdict) => v === 'SELL' || v === 'STRONG_SELL'
const adxLevel = (a: number) => (a < 25 ? 0 : a < 30 ? 1 : a < 40 ? 2 : 3)
const emaLevel = (d: number) => {
  const x = Math.abs(d)
  return x < 2 ? 0 : x < 5 ? 1 : x < 10 ? 2 : 3
}
const strengthOf = (a: number | null) => (a == null ? '—' : a < 20 ? 'Ranging' : a < 25 ? 'Developing' : a < 40 ? 'Trending' : 'Very strong')
const adxColor = (r: Row): Colour => (r.adx == null || r.adx < 20 ? GREY : (r.bullDi ? BULL : BEAR)[adxLevel(r.adx)])
const pctTxt = (d: number | null) => (d == null ? '' : `${d >= 0 ? '+' : '−'}${Math.abs(d).toFixed(1)}%`)
const pctCls = (d: number | null) => (d == null ? '' : d >= 0 ? 'up' : 'down')
const gt0 = (d: number | null) => d != null && d > 0
const lt0 = (d: number | null) => d != null && d < 0

function makeLogic(f: Filters) {
  const sigOf = (r: Row): HmSignal => (f.horizon === 'st' ? r.shortTerm : r.longTerm)
  const emaOk = (r: Row) => {
    switch (f.ema) {
      case 'a20': return gt0(r.d20)
      case 'a50': return gt0(r.d50)
      case 'a200': return gt0(r.d200)
      case 'stack': return r.stack === 'BULLISH'
      case 'b200': return lt0(r.d200)
      case 'dma': return gt0(r.ddma)
      case 'bdma': return lt0(r.ddma)
      default: return true
    }
  }
  const sigOk = (r: Row) => {
    const v = sigOf(r).verdict
    return f.sig === 'all' || (f.sig === 'buy' && isBuy(v)) || (f.sig === 'sell' && isSell(v)) || (f.sig === 'hold' && v === 'HOLD')
  }
  const matches = (r: Row) => {
    if (!r.hasData || r.adx == null) return false
    const adxOk = f.op === '>' ? r.adx > f.threshold : r.adx < f.threshold
    return adxOk && emaOk(r) && sigOk(r)
  }
  const colorFor = (r: Row): Colour => {
    if (!r.hasData) return ['#f1f5f9', '#64748b']
    if (f.colorBy === 'signal') return VERDICT[sigOf(r).verdict]
    if (f.colorBy === 'ema200') return r.d200 == null ? GREY : (r.d200 >= 0 ? BULL : BEAR)[emaLevel(r.d200)]
    return adxColor(r)
  }
  const sortKey = { score: (r: Row) => sigOf(r).score, adx: (r: Row) => r.adx ?? -1, rsi: (r: Row) => r.rsi14 ?? -1 }[f.sortBy]
  const sorted = (list: Row[]) => list.slice().sort((a, b) => sortKey(b) - sortKey(a))
  const horizonName = f.horizon === 'st' ? 'short-term' : 'long-term'
  return { sigOf, matches, colorFor, sorted, horizonName }
}

export default function HeatmapDetailPage() {
  const code = (useParams().code ?? '').toUpperCase().replace(/[^A-Z0-9_]/g, '')
  const fetcher = useCallback(() => getHeatmapIndex(code), [code])
  const { data, error } = useApi(fetcher)
  const { data: overview } = useApi(getHeatmapOverview)

  const errText = error ? (error.includes('404') ? 'Index not found' : error) : null

  return (
    <div className="hm-page">
      <header className="hm-header">
        <div className="hm-titles">
          <nav className="hm-crumb" aria-label="Breadcrumb">
            <Link to="/heatmap">Index Heatmap</Link>
            <span aria-hidden="true">/</span>
            <span>{data?.name ?? '…'}</span>
          </nav>
          <h1>
            <span>{data?.name ?? '…'}</span>{' '}
            {data && (
              <span className="hm-muted" style={{ fontSize: 16 }}>
                · {data.count} companies · daily{data.asOf ? ` · as of ${hmDate(data.asOf)}` : ''}
              </span>
            )}
          </h1>
        </div>
        {overview && (
          <nav className="hm-tabs" aria-label="Other indices">
            {overview.indices.map((ix) => (
              <Link key={ix.code} to={`/heatmap/${encodeURIComponent(ix.code)}`} className={ix.code === code ? 'on' : ''}
                aria-current={ix.code === code ? 'page' : undefined}>
                {ix.name}
              </Link>
            ))}
          </nav>
        )}
      </header>

      <div className="hm-note">
        Buy / Sell signals are a rule-based screen, not investment advice from a SEBI-registered adviser. Backtest the
        rules and size positions to your own risk before trading.
      </div>

      {errText && <div className="hm-error">Could not load this index: {errText}</div>}
      {data && !data.withData && (
        <div className="hm-error">
          No snapshot yet for this index. Go back to the overview and press Refresh, or wait for the post-market job.
        </div>
      )}

      {data ? <Detail key={data.code} d={data} /> : !errText && <div className="hm-empty">Loading…</div>}

      <Rules />
    </div>
  )
}

function Detail({ d }: { d: IndexDetail }) {
  const [params, setParams] = useSearchParams()
  const rows = useMemo(() => d.rows.map(enrich), [d])
  const [f, setF] = useState<Filters>({ op: '>', threshold: 20, ema: 'any', horizon: 'st', sig: 'all', colorBy: 'signal', sortBy: 'score' })
  const [thresholdText, setThresholdText] = useState('20')
  const set = <K extends keyof Filters>(k: K) => (v: Filters[K]) => setF((prev) => ({ ...prev, [k]: v }))
  const L = makeLogic(f)
  const panelRef = useRef<HTMLElement>(null)

  const selected = params.get('symbol') || rows.find((r) => r.hasData)?.symbol || null
  const select = (sym: string) => setParams({ symbol: sym }, { replace: true })

  const matched = rows.filter(L.matches)
  const tableRows = L.sorted(matched)
  const cnt = (p: (v: Verdict) => boolean) => matched.filter((r) => p(L.sigOf(r).verdict)).length

  const emaLabel: Record<Ema, string> = {
    any: 'any moving average', a20: 'close above EMA 20', a50: 'close above EMA 50', a200: 'close above EMA 200',
    stack: 'EMA 20 > 50 > 200', b200: 'close below EMA 200', dma: 'close above 200 DMA', bdma: 'close below 200 DMA'
  }
  const sigLabel: Record<Sig, string> = { all: 'all signals', buy: `${L.horizonName} buy`, hold: `${L.horizonName} hold`, sell: `${L.horizonName} sell` }

  const setThreshold = (n: number) => {
    set('threshold')(n)
    setThresholdText(String(n))
  }

  return (
    <>
      <section className="hm-card hm-filters" aria-label="Filters">
        <div className="hm-field">
          <span className="hm-field-label">ADX (14)</span>
          <div className="hm-row">
            <Segmented<Op> label="ADX comparison" options={[['>', '>', 'ADX greater than'], ['<', '<', 'ADX less than']]} value={f.op} onPick={set('op')} />
            <label>
              <span className="sr-only">ADX threshold</span>
              <input className="hm-num" type="number" min={0} max={100} step={1} value={thresholdText}
                onChange={(e) => {
                  setThresholdText(e.target.value)
                  const v = parseFloat(e.target.value)
                  set('threshold')(isNaN(v) ? 0 : v)
                }} />
            </label>
            <div className="hm-row">
              {[20, 25, 30, 40].map((n) => (
                <button key={n} type="button" className={`hm-chip${f.threshold === n ? ' on' : ''}`} aria-pressed={f.threshold === n} onClick={() => setThreshold(n)}>
                  {n}
                </button>
              ))}
            </div>
          </div>
        </div>
        <div className="hm-field">
          <span className="hm-field-label">Close vs EMA / 200 DMA (daily)</span>
          <Segmented<Ema>
            label="Moving average filter"
            options={[['any', 'Any'], ['a20', 'Above 20'], ['a50', 'Above 50'], ['a200', 'Above 200'], ['stack', '20 > 50 > 200'], ['b200', 'Below 200'], ['dma', 'Above 200 DMA'], ['bdma', 'Below 200 DMA']]}
            value={f.ema}
            onPick={set('ema')}
          />
        </div>
        <div className="hm-field">
          <span className="hm-field-label">Signal</span>
          <div className="hm-row">
            <Segmented<Horizon> label="Signal horizon" options={[['st', 'Short term'], ['lt', 'Long term']]} value={f.horizon} onPick={set('horizon')} />
            <Segmented<Sig> label="Signal type" options={[['all', 'All'], ['buy', 'Buy'], ['hold', 'Hold'], ['sell', 'Sell']]} value={f.sig} onPick={set('sig')} />
          </div>
        </div>
        <div className="hm-field">
          <span className="hm-field-label">Colour tiles by</span>
          <Segmented<ColorBy> label="Colour by" options={[['signal', 'Signal'], ['trend', 'ADX trend'], ['ema200', 'Distance from EMA 200']]} value={f.colorBy} onPick={set('colorBy')} />
        </div>
        <div className="hm-match">
          <span className="mono">
            {matched.length}
            <span className="hm-muted" style={{ fontSize: 15 }}> / {d.count}</span>
          </span>
          <span className="hm-muted small">ADX {f.op} {f.threshold} · {emaLabel[f.ema]} · {sigLabel[f.sig]}</span>
        </div>
      </section>

      <section className="hm-stats" aria-label="Summary of matching companies">
        <SummaryCard label="Match the filter" value={`${matched.length} of ${d.count}`} color="inherit" />
        <SummaryCard label={`Buy (${L.horizonName})`} value={cnt(isBuy)} color="#15803d" />
        <SummaryCard label="Of which strong buy" value={cnt((v) => v === 'STRONG_BUY')} color="#15803d" />
        <SummaryCard label="Hold" value={cnt((v) => v === 'HOLD')} color="inherit" />
        <SummaryCard label={`Sell (${L.horizonName})`} value={cnt(isSell)} color="#b91c1c" />
      </section>

      <div className="hm-split-layout">
        <section className="hm-card hm-heat" aria-label="Company heatmap">
          <div className="hm-heat-head">
            <h2>Heatmap <span className="hm-muted small">· faded tiles don’t match the filter</span></h2>
            <Legend f={f} />
          </div>
          <div className="hm-tiles">
            {rows.map((r) => (
              <Tile key={r.symbol} r={r} f={f} L={L} selected={selected === r.symbol} onClick={() => select(r.symbol)} />
            ))}
          </div>
          <p className="hm-foot">
            Big number = ADX(14). ▲ +DI above −DI, ▼ −DI above +DI. Dots: filled = close above that EMA, hollow = below.
            Bottom label = {L.horizonName} signal. 200 DMA = simple average of the last 200 daily closes.
          </p>
        </section>
        <aside className="hm-card hm-panel" aria-label="Selected company" aria-live="polite" ref={panelRef}>
          <Panel r={rows.find((x) => x.symbol === selected)} threshold={f.threshold} />
        </aside>
      </div>

      <section className="hm-card" aria-label="Matching companies" style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
        <div className="hm-heat-head">
          <h2>
            Matching companies{' '}
            <span className="hm-muted small">
              · sorted by {{ score: `${L.horizonName} signal score`, adx: 'ADX', rsi: 'RSI' }[f.sortBy]}, highest first
            </span>
          </h2>
          <div className="hm-row">
            <Segmented<SortBy> label="Sort table" options={[['score', 'Signal score'], ['adx', 'ADX'], ['rsi', 'RSI']]} value={f.sortBy} onPick={set('sortBy')} />
            <button type="button" className="hm-btn" onClick={() => exportCsv(d, tableRows)}>Export CSV</button>
          </div>
        </div>
        <div className="hm-table-wrap">
          <table className="hm-table">
            <thead>
              <tr>
                <th>Company</th><th className="r">Close</th><th className="r">ADX</th><th className="r">+DI / −DI</th><th className="r">RSI</th>
                <th className="r">EMA 20</th><th className="r">EMA 50</th><th className="r">EMA 200</th><th className="r">200 DMA</th>
                <th>Short term</th><th>Long term</th>
              </tr>
            </thead>
            <tbody>
              {tableRows.map((r) => (
                <TableRow key={r.symbol} r={r} onPick={() => {
                  select(r.symbol)
                  panelRef.current?.scrollIntoView({ behavior: 'smooth', block: 'start' })
                }} />
              ))}
            </tbody>
          </table>
        </div>
        {tableRows.length === 0 && (
          <p className="hm-empty">No company matches this filter. Try a lower ADX threshold, “Any” moving average or “All” signals.</p>
        )}
      </section>
    </>
  )
}

function SummaryCard({ label, value, color }: { label: string; value: number | string; color: string }) {
  return (
    <div className="hm-card hm-stat">
      <div className="hm-stat-label">{label}</div>
      <div className="mono" style={{ fontSize: 24, fontWeight: 600, color }}>{value}</div>
    </div>
  )
}

function Legend({ f }: { f: Filters }) {
  let title: string
  let keys: [Colour, string][]
  if (f.colorBy === 'signal') {
    title = f.horizon === 'st' ? 'Short-term signal' : 'Long-term signal'
    keys = [[VERDICT.STRONG_SELL, 'Strong sell'], [VERDICT.SELL, 'Sell'], [VERDICT.HOLD, 'Hold'], [VERDICT.BUY, 'Buy'], [VERDICT.STRONG_BUY, 'Strong buy']]
  } else if (f.colorBy === 'ema200') {
    title = 'Close vs EMA 200'
    keys = [[BEAR[3], '< −10%'], [BEAR[2], '−5'], [BEAR[1], '−2'], [BEAR[0], '0'], [BULL[0], '0'], [BULL[1], '+2'], [BULL[2], '+5'], [BULL[3], '> +10%']]
  } else {
    title = 'ADX ▼ bear · bull ▲'
    keys = [[BEAR[3], '40+'], [BEAR[2], '30'], [BEAR[1], '25'], [BEAR[0], '20'], [GREY, '< 20'], [BULL[0], '20'], [BULL[1], '25'], [BULL[2], '30'], [BULL[3], '40+']]
  }
  return (
    <div className="hm-scale">
      <span style={{ marginRight: 4 }}>{title}</span>
      {keys.map(([[bg, fg], label], i) => (
        <span key={i} className="k" style={{ background: bg, color: fg }}>{label}</span>
      ))}
    </div>
  )
}

function Tile({ r, f, L, selected, onClick }: { r: Row; f: Filters; L: ReturnType<typeof makeLogic>; selected: boolean; onClick: () => void }) {
  const [bg, fg] = L.colorFor(r)
  const ok = L.matches(r)
  const g = r.hasData ? L.sigOf(r) : null
  const [vbg, vfg] = g ? VERDICT[g.verdict] : GREY
  const sigStyle = f.colorBy === 'signal'
    ? { background: 'rgba(255,255,255,.85)', color: '#0f172a' }
    : { background: vbg, color: vfg, outline: '1px solid rgba(15,23,42,.12)' }
  const dot = (d: number | null) => <i className={`dot${d != null && d > 0 ? ' f' : ''}`} />
  const aria = g ? `${r.symbol}, ADX ${f1(r.adx)}, ${L.horizonName} ${g.label}${ok ? '' : ', does not match filter'}` : `${r.symbol}, no data`
  return (
    <button type="button" className={`hm-tile${ok ? '' : ' off'}${selected ? ' sel' : ''}`} style={{ background: bg, color: fg }} aria-label={aria} onClick={onClick}>
      <span className="t-top">
        <span className="t-sym">{r.symbol}</span>
        <span style={{ fontSize: 11, fontWeight: 700 }}>{r.hasData ? (r.bullDi ? '▲' : '▼') : ''}</span>
      </span>
      <span className="t-adx">{r.hasData ? f1(r.adx) : '—'}</span>
      {g ? (
        <>
          <span className="t-dots">
            <span>{dot(r.d20)}20</span>
            <span>{dot(r.d50)}50</span>
            <span>{dot(r.d200)}200</span>
          </span>
          <span className="t-sig" style={sigStyle}>{g.label.toUpperCase()}</span>
        </>
      ) : (
        <span className="t-dots">No data</span>
      )}
    </button>
  )
}

function VerdictBadge({ g }: { g: HmSignal }) {
  const [bg, fg] = VERDICT[g.verdict]
  return (
    <span className="hm-cell-badge" style={{ background: bg, color: fg }}>
      {g.label} <span className="mono">{g.score > 0 ? '+' : ''}{g.score}</span>
    </span>
  )
}

function TableRow({ r, onPick }: { r: Row; onPick: () => void }) {
  const [abg, afg] = adxColor(r)
  const rsiColor = r.rsi14 != null && r.rsi14 > 70 ? '#b91c1c' : r.rsi14 != null && r.rsi14 >= 50 ? '#15803d' : 'inherit'
  const ma = (v: number | null, d: number | null) => (
    <>
      {money(v)} <span className={`hm-pct ${pctCls(d)}`}>{pctTxt(d)}</span>
    </>
  )
  return (
    <tr>
      <td>
        <button type="button" className="sym" onClick={onPick}>
          {r.symbol}
          <small>{r.sector || ''}</small>
        </button>
      </td>
      <td className="r">{money(r.close)}</td>
      <td className="r">
        <span className="hm-cell-badge mono" style={{ background: abg, color: afg, minWidth: 48, textAlign: 'center' }}>{f1(r.adx)}</span>
      </td>
      <td className="r">
        <span className="up">{f1(r.plusDi)}</span> / <span className="down">{f1(r.minusDi)}</span>
      </td>
      <td className="r" style={{ color: rsiColor }}>{f1(r.rsi14)}</td>
      <td className="r">{ma(r.ema20, r.d20)}</td>
      <td className="r">{ma(r.ema50, r.d50)}</td>
      <td className="r">{ma(r.ema200, r.d200)}</td>
      <td className="r">{ma(r.sma200, r.ddma)}</td>
      <td><VerdictBadge g={r.shortTerm} /></td>
      <td><VerdictBadge g={r.longTerm} /></td>
    </tr>
  )
}

// ── Selected-company panel ─────────────────────────────────────────────

function Panel({ r, threshold }: { r: Row | undefined; threshold: number }) {
  if (!r) return <div className="hm-empty">Select a company tile.</div>
  if (!r.hasData) {
    return (
      <>
        <div>
          <div style={{ fontSize: 20, fontWeight: 800 }}>{r.symbol}</div>
          <div className="hm-muted small">{r.company || ''}</div>
        </div>
        <div className="hm-empty">No snapshot for this company yet. It may be missing from the instrument master or have too little history.</div>
      </>
    )
  }
  const [sbg, sfg] = adxColor(r)
  const plus = r.plusDi ?? 0
  const minus = r.minusDi ?? 0
  const diTotal = plus + minus || 1
  const green = '#15803d'
  const red = '#b91c1c'
  const stackTxt = { BULLISH: 'Bullish 20 > 50 > 200', BEARISH: 'Bearish 20 < 50 < 200', MIXED: 'Mixed' }[r.stack ?? 'MIXED'] ?? '—'

  return (
    <>
      <div className="hm-panel-head">
        <div>
          <div style={{ fontSize: 20, fontWeight: 800 }}>{r.symbol}</div>
          <div className="hm-muted small">{r.company || ''}{r.sector ? ` · ${r.sector}` : ''} · NSE · EQ</div>
        </div>
        <div style={{ textAlign: 'right' }}>
          <div className="mono" style={{ fontSize: 18, fontWeight: 600 }}>₹{money(r.close)}</div>
          <div className="hm-muted small">close · {hmDate(r.tradeDate)}</div>
        </div>
      </div>

      <div style={{ display: 'flex', alignItems: 'center', gap: 12, flexWrap: 'wrap' }}>
        <span className="hm-big">{f1(r.adx)}</span>
        <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
          <span className="hm-verdict" style={{ background: sbg, color: sfg }}>{strengthOf(r.adx)}</span>
          <span className="small" style={{ fontWeight: 700, color: r.bullDi ? green : red }}>
            {r.bullDi ? '▲ Bullish direction' : '▼ Bearish direction'}
          </span>
        </div>
      </div>

      <div>
        <div className="small" style={{ display: 'flex', justifyContent: 'space-between', marginBottom: 6 }}>
          <span>+DI <b className="mono up">{f1(r.plusDi)}</b></span>
          <span>−DI <b className="mono down">{f1(r.minusDi)}</b></span>
        </div>
        <div className="hm-di" aria-hidden="true">
          <div style={{ width: `${((plus / diTotal) * 100).toFixed(1)}%`, background: green }} />
          <div style={{ width: `${((minus / diTotal) * 100).toFixed(1)}%`, background: red }} />
        </div>
      </div>

      <SignalCard title="Short term" sub="Swing · 2–6 weeks" g={r.shortTerm} />
      <SignalCard title="Long term" sub="Positional · 6–12 months+" g={r.longTerm} />

      <div style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
        <b className="small">Indicators (daily)</b>
        <div className="hm-inds">
          <Ind k="RSI 14" v={f1(r.rsi14)} color={r.rsi14 != null && r.rsi14 > 70 ? red : r.rsi14 != null && r.rsi14 >= 50 ? green : undefined} />
          <Ind k="MACD" v={r.macdAboveSignal == null ? '—' : r.macdAboveSignal ? 'Above signal' : 'Below signal'} color={r.macdAboveSignal ? green : red} />
          <Ind k="Supertrend" v={r.supertrendBuy == null ? '—' : r.supertrendBuy ? 'Buy' : 'Sell'} color={r.supertrendBuy ? green : red} />
          <Ind k="ATR 14" v={r.atr14 == null || !r.close ? '—' : `₹${money(r.atr14)} · ${((r.atr14 / r.close) * 100).toFixed(1)}%`} />
          <Ind k="Volume" v={r.volumeRatio == null ? '—' : `${f1(r.volumeRatio)}× avg`} />
          <Ind k="52-wk high" v={r.high52w == null ? '—' : `−${f1(r.offHighPct)}%`} />
        </div>
      </div>

      <div style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
        <b className="small">Moving averages (daily)</b>
        <EmaRow label="EMA 20" v={r.ema20} d={r.d20} />
        <EmaRow label="EMA 50" v={r.ema50} d={r.d50} />
        <EmaRow label="EMA 200" v={r.ema200} d={r.d200} />
        <EmaRow label="200 DMA" v={r.sma200} d={r.ddma}
          extra={r.sma200Rising == null ? null : (
            <span className="small" style={{ color: r.sma200Rising ? green : red }}>{r.sma200Rising ? 'rising' : 'falling'}</span>
          )} />
        <span className={`hm-stack st-${r.stack || 'MIXED'}`}>{stackTxt}</span>
      </div>

      <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
        <b className="small">ADX · last 30 sessions</b>
        <Spark symbol={r.symbol} threshold={threshold} />
        <span className="hm-muted xsmall">Dashed line = your ADX threshold ({threshold})</span>
      </div>

      <div className="hm-row">
        <Link className="hm-btn primary" style={{ flex: '1 1 auto' }} to={`/live/adx?symbol=${encodeURIComponent(`${r.symbol}-EQ`)}&range=180`}>
          Open chart
        </Link>
        <WatchlistButton key={r.symbol} symbol={`${r.symbol}-EQ`} />
      </div>
    </>
  )
}

function SignalCard({ title, sub, g }: { title: string; sub: string; g: HmSignal }) {
  const [vbg, vfg] = VERDICT[g.verdict]
  const fill = Math.max(0, Math.min(100, ((g.score + g.max) / (2 * g.max)) * 100))
  const meterColor = g.score >= 3 ? '#15803d' : g.score <= -3 ? '#b91c1c' : '#64748b'
  return (
    <div className="hm-sig">
      <div className="hm-sig-head">
        <div>
          <div style={{ fontSize: 14, fontWeight: 800 }}>{title}</div>
          <div className="hm-muted small">{sub}</div>
        </div>
        <div style={{ display: 'flex', flexDirection: 'column', alignItems: 'flex-end', gap: 4 }}>
          <span className="hm-verdict" style={{ background: vbg, color: vfg }}>{g.label}</span>
          <span className="mono small">score {g.score > 0 ? '+' : ''}{g.score} / {g.max}</span>
        </div>
      </div>
      <div className="hm-meter" aria-hidden="true">
        <div style={{ height: '100%', width: `${fill}%`, background: meterColor }} />
      </div>
      <div>
        {g.reasons.map((x, i) => {
          const [ic, c] = x.points > 0 ? ['▲', '#15803d'] : x.points < 0 ? ['▼', '#b91c1c'] : ['•', '#64748b']
          return (
            <div key={i} className="hm-reason">
              <span className="ic" style={{ color: c }}>{ic}</span>
              <span className="tx">{x.text}</span>
              <span className="mono" style={{ fontWeight: 600, color: c }}>
                {x.points > 0 ? '+' : x.points < 0 ? '−' : ''}{Math.abs(x.points)}
              </span>
            </div>
          )
        })}
      </div>
      {g.note && <div className="hm-note">{g.note}</div>}
      <div className="hm-plan">
        {g.plan.map((p, i) => (
          <div key={i}><b>{p.label}</b><span>{p.value}</span></div>
        ))}
      </div>
    </div>
  )
}

const Ind = ({ k, v, color }: { k: string; v: string; color?: string }) => (
  <div>
    <span>{k}</span>
    <span style={{ color: color || 'inherit' }}>{v}</span>
  </div>
)

function EmaRow({ label, v, d, extra }: { label: string; v: number | null; d: number | null; extra?: ReactNode }) {
  return (
    <div className="hm-ema">
      <b>{label}</b>
      <span style={{ display: 'flex', gap: 12, alignItems: 'baseline' }}>
        <span className="mono">₹{money(v)}</span>
        <span className={`hm-pct mono ${pctCls(d)}`}>close {pctTxt(d)}</span>
        {extra}
      </span>
    </div>
  )
}

/** ADX over the last 30 sessions, fetched once per symbol (cached for the page's life). */
const sparkCache: Record<string, number[]> = {}

function Spark({ symbol, threshold }: { symbol: string; threshold: number }) {
  const [pts, setPts] = useState<number[] | null>(sparkCache[symbol] ?? null)
  useEffect(() => {
    if (sparkCache[symbol]) return setPts(sparkCache[symbol])
    let alive = true
    setPts(null)
    const from = new Date(Date.now() - 60 * 86400000).toLocaleDateString('en-CA', { timeZone: 'Asia/Kolkata' })
    getAdxSeries(`${symbol}-EQ`, from)
      .then((s) => s.slice(-30))
      .catch(() => [])
      .then((s) => {
        sparkCache[symbol] = s
        if (alive) setPts(s)
      })
    return () => {
      alive = false
    }
  }, [symbol])

  const y = (v: number) => (86 - (Math.min(60, Math.max(0, v)) / 60) * 82).toFixed(1)
  const step = pts && pts.length > 1 ? 300 / (pts.length - 1) : 0
  return (
    <svg className="hm-spark" viewBox="0 0 300 90" preserveAspectRatio="none" role="img" aria-label="ADX over the last 30 sessions">
      <line x1="0" x2="300" y1={y(threshold)} y2={y(threshold)} stroke="#94a3b8" strokeWidth="1" strokeDasharray="4 4" />
      {pts && pts.length >= 2 ? (
        <polyline points={pts.map((v, i) => `${(i * step).toFixed(1)},${y(v)}`).join(' ')} fill="none" stroke="#2563eb"
          strokeWidth="2.5" strokeLinejoin="round" strokeLinecap="round" vectorEffect="non-scaling-stroke" />
      ) : pts ? (
        <text x="150" y="50" textAnchor="middle" fontSize="12" fill="#64748b">No ADX history</text>
      ) : null}
    </svg>
  )
}

/** Same localStorage list the (Thymeleaf) watchlist page reads. */
function WatchlistButton({ symbol }: { symbol: string }) {
  const [text, setText] = useState('Add to watchlist')
  const add = () => {
    const KEY = 'angleapp-watchlist-v1'
    let list: { symbol: string }[] = []
    try {
      list = JSON.parse(localStorage.getItem(KEY) || '[]')
    } catch {
      /* ignore */
    }
    if (list.some((w) => w.symbol === symbol)) return setText('Already in watchlist')
    list.push({ symbol, interval: 'ONE_DAY', days: 300 } as { symbol: string })
    localStorage.setItem(KEY, JSON.stringify(list))
    setText('Added to watchlist')
  }
  return (
    <button type="button" className="hm-btn" style={{ flex: '1 1 auto' }} onClick={add}>{text}</button>
  )
}

function exportCsv(d: IndexDetail, list: Row[]) {
  const head = ['Symbol', 'Company', 'Sector', 'Date', 'Close', 'ADX', '+DI', '-DI', 'RSI', 'EMA20', 'EMA50', 'EMA200', '200DMA',
    'Stack', 'ST signal', 'ST score', 'LT signal', 'LT score']
  const q = (v: unknown) => {
    const s = v == null ? '' : String(v)
    return /[",\n]/.test(s) ? `"${s.replace(/"/g, '""')}"` : s
  }
  const lines = [head.join(',')].concat(
    list.map((r) =>
      [r.symbol, r.company, r.sector, r.tradeDate, r.close, r.adx, r.plusDi, r.minusDi, r.rsi14, r.ema20, r.ema50, r.ema200, r.sma200,
        r.stack, r.shortTerm.label, r.shortTerm.score, r.longTerm.label, r.longTerm.score].map(q).join(',')
    )
  )
  const a = document.createElement('a')
  a.href = URL.createObjectURL(new Blob([lines.join('\n')], { type: 'text/csv' }))
  a.download = `${d.code}-heatmap-${d.asOf || 'latest'}.csv`
  a.click()
  URL.revokeObjectURL(a.href)
}

function Rules() {
  return (
    <section className="hm-card" aria-label="How the signals work" style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
      <h2>How the signals work</h2>
      <p style={{ fontSize: 13 }}>
        Each rule adds or subtracts points. Score ≥ 5 = Strong buy · 3 to 4 = Buy · −2 to 2 = Hold · −3 to −4 = Sell · ≤ −5 =
        Strong sell. “Sell” means exit or avoid a long position. Short selling is only possible intraday or in F&amp;O.
      </p>
      <div className="hm-rules">
        <div className="hm-rulebook">
          <b style={{ fontSize: 14 }}>Short term · swing, 2–6 weeks</b>
          <span className="hm-muted">Max score 8. A buy is held back when RSI is above 75.</span>
          <div>
            <Rule t="Close above / below EMA 20" p="+1 / −1" />
            <Rule t="EMA 20 above / below EMA 50" p="+1 / −1" />
            <Rule t="ADX ≥ 20 with +DI / −DI leading (below 20: 0)" p="+2 / −2" />
            <Rule t="RSI 50–70 · 40–50 · above 70 or below 40" p="+1 · 0 · −1" />
            <Rule t="MACD above / below its signal line" p="+1 / −1" />
            <Rule t="Supertrend (10, 3) Buy / Sell" p="+1 / −1" />
            <Rule t="Volume ≥ 1.5× 20-day average, with / against the move" p="+1 / −1" />
          </div>
          <b>Exit and holding rules</b>
          <span>• Stop-loss 1.5 × ATR(14) below entry; target 2 × that risk (2 : 1)</span>
          <span>• Exit on 2 closes below EMA 20 or when Supertrend flips to Sell</span>
          <span>• Exit if the target isn’t reached in 20 sessions</span>
        </div>
        <div className="hm-rulebook">
          <b style={{ fontSize: 14 }}>Long term · positional, 6–12 months+</b>
          <span className="hm-muted">Max score 7.</span>
          <div>
            <Rule t="Close above / below 200 DMA" p="+2 / −2" />
            <Rule t="EMA 50 above / below EMA 200" p="+1 / −1" />
            <Rule t="200 DMA rising / falling (vs 20 sessions ago)" p="+1 / −1" />
            <Rule t="Bullish stack 20 > 50 > 200 / bearish stack / mixed" p="+1 / −1 / 0" />
            <Rule t="Within 15% of 52-week high · more than 30% below" p="+1 · −1" />
            <Rule t="ADX ≥ 25 with +DI / −DI leading" p="+1 / −1" />
          </div>
          <b>Exit and holding rules</b>
          <span>• Buy in 2–3 parts; add on dips to EMA 50</span>
          <span>• Exit on a weekly close below 200 DMA or a death cross (EMA 50 below EMA 200)</span>
          <span>• Once up 25%, trail the stop to a weekly close below EMA 50</span>
        </div>
      </div>
    </section>
  )
}

const Rule = ({ t, p }: { t: string; p: string }) => (
  <div className="rule"><span>{t}</span><span>{p}</span></div>
)

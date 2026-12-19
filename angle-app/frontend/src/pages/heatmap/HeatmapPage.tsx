import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { getHeatmapOverview, getHeatmapStatus, HeatmapOverview, IndexSummary, refreshHeatmap, RunStatus } from '../../api/heatmap'
import { apiErrorText } from '../../components/useSubmit'
import { useApi } from '../../hooks/useApi'
import { hmDate } from './hm'
import Segmented from './Segmented'
import './heatmap.css'

type Sort = 'breadth' | 'adx' | 'default'

/** React port of templates/heatmap/index.html. */
export default function HeatmapPage() {
  const { data, error, reload } = useApi(getHeatmapOverview)
  const [run, setRun] = useState<RunStatus | null>(null)

  // Show the run that was in progress when the page loaded.
  useEffect(() => {
    if (data) setRun(data.run)
  }, [data])

  // While a snapshot run is going, poll its status every 3 s; reload when it ends.
  useEffect(() => {
    if (!run?.running) return
    const t = window.setTimeout(async () => {
      const r = await getHeatmapStatus().catch(() => null)
      if (r && !r.running) reload()
      setRun(r ?? run)
    }, 3000)
    return () => window.clearTimeout(t)
  }, [run])

  const refresh = async () => {
    try {
      const r = await refreshHeatmap()
      if (r) setRun(r)
    } catch (e) {
      window.alert(apiErrorText(e))
    }
  }

  return (
    <div className="hm-page">
      <header className="hm-header">
        <div className="hm-titles">
          <div className="hm-eyebrow">AngleApp · Markets</div>
          <h1>Index Heatmap</h1>
          <p>
            Daily timeframe · ADX(14), +DI / −DI, EMA 20 · 50 · 200 and the 200-day moving average (200 DMA) for every
            index constituent
          </p>
        </div>
        <div className="hm-actions">
          <span className="hm-pill">{data ? (data.asOf ? `As of close · ${hmDate(data.asOf)}` : 'No snapshot yet') : 'As of —'}</span>
          <span className="hm-pill hm-pill-tf">1D</span>
          <button type="button" className="hm-btn primary" disabled={!!run?.running} onClick={refresh}>Refresh</button>
        </div>
      </header>

      <RunBanner run={run} />
      {error && !data && <div className="hm-error">Could not load the heatmap: {error}</div>}

      {data ? <Overview d={data} /> : !error && <div className="hm-empty">Loading…</div>}
    </div>
  )
}

function RunBanner({ run }: { run: RunStatus | null }) {
  if (run?.running) {
    return (
      <div className="hm-banner">
        Updating snapshot… {run.done} of {run.total} stocks done{run.failed ? ` · ${run.failed} failed` : ''}
      </div>
    )
  }
  if (run?.failed) {
    return (
      <div className="hm-banner">
        Last update: {run.failed} stock(s) had no data — {run.failedSymbols.slice(0, 8).join(', ')}
        {run.failed > 8 ? '…' : ''}
      </div>
    )
  }
  return null
}

function Overview({ d }: { d: HeatmapOverview }) {
  const [sort, setSort] = useState<Sort>('breadth')
  const s = d.stats
  const base = Math.max(1, s.withData)
  const p = (n: number) => Math.round((n * 100) / base)

  let list = d.indices.map((ix) => ({ ...ix, net: ix.withData ? (ix.bull - ix.bear) / ix.withData : 0 }))
  if (sort === 'breadth') list = [...list].sort((a, b) => b.net - a.net)
  if (sort === 'adx') list = [...list].sort((a, b) => (b.avgAdx ?? -1) - (a.avgAdx ?? -1))

  return (
    <>
      <section className="hm-stats" aria-label="Market breadth">
        <Stat label="Unique stocks tracked" value={s.uniqueStocks} of={`across ${d.indices.length} indices`}
          pct={s.uniqueStocks ? Math.round((s.withData * 100) / s.uniqueStocks) : 0} />
        <Stat label="Trending · ADX ≥ 20" value={s.trending} of={`${p(s.trending)}% of stocks`} pct={p(s.trending)} />
        <Stat label="Close above EMA 200" value={s.aboveEma200} of={`${p(s.aboveEma200)}% of stocks`} pct={p(s.aboveEma200)} />
        <Stat label="Close above 200 DMA" value={s.aboveDma} of={`${p(s.aboveDma)}% of stocks`} pct={p(s.aboveDma)} />
        <Stat label="Bullish EMA stack · 20 > 50 > 200" value={s.bullishStack} of={`${p(s.bullishStack)}% of stocks`} pct={p(s.bullishStack)} />
      </section>

      <div className="hm-toolbar">
        <h2>
          Indices <span className="hm-muted">· click an index to open its companies</span>
        </h2>
        <div className="hm-toolbar-right">
          <Segmented<Sort>
            label="Sort indices"
            options={[['breadth', 'Trend breadth'], ['adx', 'Avg ADX'], ['default', 'Index order']]}
            value={sort}
            onPick={setSort}
          />
          <div className="hm-legend">
            <span><i style={{ background: '#15803d' }} />Bullish trend</span>
            <span><i style={{ background: '#b91c1c' }} />Bearish trend</span>
            <span><i style={{ background: '#cbd5e1' }} />Ranging (ADX &lt; 20)</span>
          </div>
        </div>
      </div>

      <section className="hm-index-grid" aria-label="Indices">
        {list.length === 0 ? <div className="hm-empty">No indices configured yet.</div> : list.map((ix) => <IndexTile key={ix.code} ix={ix} />)}
      </section>

      <p className="hm-foot">
        Tile colour = net trend breadth (bullish-trending minus bearish-trending companies). “Trending” means ADX(14) ≥ 20;
        direction comes from +DI vs −DI. 200 DMA = simple average of the last 200 daily closes.
      </p>
    </>
  )
}

function Stat({ label, value, of, pct }: { label: string; value: number; of: string; pct: number }) {
  return (
    <div className="hm-card hm-stat">
      <div className="hm-stat-label">{label}</div>
      <div className="hm-stat-value">
        <span className="mono">{value}</span>
        <span className="hm-muted">{of}</span>
      </div>
      <div className="hm-bar">
        <div style={{ width: `${pct}%` }} />
      </div>
    </div>
  )
}

function tone(net: number) {
  if (net >= 0.3) return { cls: 'tone-bull2', badge: 'Strong bull', badgeCls: 'b-bull2' }
  if (net >= 0.1) return { cls: 'tone-bull1', badge: 'Bullish', badgeCls: 'b-bull1' }
  if (net <= -0.3) return { cls: 'tone-bear2', badge: 'Strong bear', badgeCls: 'b-bear2' }
  if (net <= -0.1) return { cls: 'tone-bear1', badge: 'Bearish', badgeCls: 'b-bear1' }
  return { cls: '', badge: 'Mixed', badgeCls: 'b-mixed' }
}

function IndexTile({ ix }: { ix: IndexSummary & { net: number } }) {
  const t = tone(ix.net)
  const w = (n: number) => (ix.withData ? ((n * 100) / ix.withData).toFixed(1) : '0')
  const ma = (label: string, v: number) => (
    <div>
      <span className="hm-muted xsmall">{label}</span>
      <span className="mono">{v}%</span>
    </div>
  )
  return (
    <Link className={`hm-index ${t.cls}`} to={`/heatmap/${encodeURIComponent(ix.code)}`}>
      <div className="hm-index-head">
        <div>
          <div className="hm-index-name">{ix.name}</div>
          <div className="hm-muted small">
            {ix.count} companies{ix.withData < ix.count ? ` · ${ix.withData} with data` : ''}
          </div>
        </div>
        <span className={`hm-badge ${t.badgeCls}`}>{ix.withData === 0 ? 'No data' : t.badge}</span>
      </div>
      <div className="hm-index-adx">
        <span className="mono">{ix.avgAdx ?? '—'}</span>
        <span className="hm-muted small">avg ADX</span>
      </div>
      <div>
        <div className="hm-split" aria-hidden="true">
          <div style={{ width: `${w(ix.bull)}%`, background: '#15803d' }} />
          <div style={{ width: `${w(ix.ranging)}%`, background: '#cbd5e1' }} />
          <div style={{ width: `${w(ix.bear)}%`, background: '#b91c1c' }} />
        </div>
        <div className="hm-split-labels">
          <span><b className="up">▲ {ix.bull}</b> bull</span>
          <span>{ix.ranging} ranging</span>
          <span><b className="down">▼ {ix.bear}</b> bear</span>
        </div>
      </div>
      <div className="hm-index-mas">
        {ma('> EMA 20', ix.pctAboveEma20)}
        {ma('> EMA 50', ix.pctAboveEma50)}
        {ma('> EMA 200', ix.pctAboveEma200)}
        {ma('> 200 DMA', ix.pctAboveDma)}
      </div>
      <div className="hm-index-sigs">
        <div>
          <span>Short-term signals</span>
          <span><b className="up">{ix.stBuy} buy</b> · <b className="down">{ix.stSell} sell</b></span>
        </div>
        <div>
          <span>Long-term signals</span>
          <span><b className="up">{ix.ltBuy} buy</b> · <b className="down">{ix.ltSell} sell</b></span>
        </div>
      </div>
    </Link>
  )
}

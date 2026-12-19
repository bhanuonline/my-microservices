import { FormEvent, useCallback, useState } from 'react'
import { useSearchParams } from 'react-router-dom'
import { getNews, Headline, NewsFilters, NewsOverview, refreshNews } from '../../api/news'
import { ActionButton, ActionProvider } from '../../components/actions'
import PageState from '../../components/PageState'
import { useApi } from '../../hooks/useApi'
import { fmtDayTime } from '../../lib/format'
import './news.css'

const SECTORS: [string, string][] = [
  ['', 'All sectors'],
  ['INDEX', 'Index (Nifty/Sensex)'],
  ['BANKING', 'Banking'],
  ['IT', 'IT'],
  ['OIL_GAS', 'Oil & Gas'],
  ['AUTO', 'Auto'],
  ['PHARMA', 'Pharma'],
  ['METALS', 'Metals'],
  ['FMCG', 'FMCG'],
  ['REALTY', 'Realty'],
  ['TELECOM', 'Telecom'],
  ['POWER', 'Power'],
  ['FINANCE', 'Finance/NBFC'],
  ['GLOBAL', 'Global'],
  ['GENERAL', 'General']
]

/**
 * React port of templates/news/headlines.html.
 * Filters live in the URL (?source=&sentiment=&sector=&hours=) like the old GET form,
 * so reload/bookmark keeps them. Polls every 5 min (the old page's meta refresh).
 */
export default function NewsPage() {
  const [params, setParams] = useSearchParams()
  const filters: NewsFilters = {
    source: params.get('source') ?? '',
    sentiment: params.get('sentiment') ?? '',
    sector: params.get('sector') ?? '',
    hours: Number(params.get('hours') ?? 24) || 24
  }
  const key = `${filters.source}|${filters.sentiment}|${filters.sector}|${filters.hours}`
  // New fetcher identity per filter combination → useApi re-fetches.
  const fetcher = useCallback(() => getNews(filters), [key])
  const { data, error, reload } = useApi(fetcher, { pollMs: 300_000 })

  const apply = (f: NewsFilters) => {
    const next = new URLSearchParams()
    if (f.source) next.set('source', f.source)
    if (f.sentiment) next.set('sentiment', f.sentiment)
    if (f.sector) next.set('sector', f.sector)
    if (f.hours !== 24) next.set('hours', String(f.hours))
    setParams(next)
  }

  return (
    <PageState data={data} error={error} reload={reload} what="news">
      {(d) => (
        <ActionProvider onDone={reload}>
          <News d={d} filters={filters} onApply={apply} />
        </ActionProvider>
      )}
    </PageState>
  )
}

function News({ d, filters, onApply }: { d: NewsOverview; filters: NewsFilters; onApply: (f: NewsFilters) => void }) {
  return (
    <>
      <div className="nh-head">
        <div>
          <h1>News Headlines</h1>
          <p className="sub">
            Live feed from Indian financial sources · AI-tagged sentiment · auto-refresh every {d.refreshSeconds}s
          </p>
        </div>
        <ActionButton run={refreshNews} variant="plain" className="nh-btn">
          🔄 Refresh
        </ActionButton>
      </div>

      <div className="nh-stats">
        <Stat label="Last 24h" value={d.total24h} />
        <Stat cls="bullish" label="Bullish" value={d.bullish} />
        <Stat cls="bearish" label="Bearish" value={d.bearish} />
        <Stat cls="neutral" label="Neutral" value={d.neutral} />
      </div>

      {/* key: reset the form's local state when the URL filters change (back/forward). */}
      <Filters key={JSON.stringify(filters)} initial={filters} sources={d.sources} onApply={onApply} />

      {d.headlines.length === 0 && (
        <div className="nh-empty">
          No headlines yet. If this is your first visit, wait ~5 min for the first RSS fetch, or click <b>🔄 Refresh</b>{' '}
          above.
        </div>
      )}

      {d.headlines.map((h) => (
        <HeadlineCard key={h.id} h={h} />
      ))}
    </>
  )
}

function Stat({ cls, label, value }: { cls?: string; label: string; value: number }) {
  return (
    <div className={`nh-stat ${cls ?? ''}`.trim()}>
      <div className="lbl">{label}</div>
      <div className="val">{value}</div>
    </div>
  )
}

function Filters({
  initial,
  sources,
  onApply
}: {
  initial: NewsFilters
  sources: { name: string }[]
  onApply: (f: NewsFilters) => void
}) {
  const [f, setF] = useState(initial)
  const submit = (e: FormEvent) => {
    e.preventDefault()
    onApply(f)
  }

  return (
    <form className="nh-filters" onSubmit={submit}>
      <label>
        Source
        <select value={f.source} onChange={(e) => setF({ ...f, source: e.target.value })}>
          <option value="">All sources</option>
          {sources.map((s) => (
            <option key={s.name} value={s.name}>
              {s.name}
            </option>
          ))}
        </select>
      </label>
      <label>
        Sentiment
        <select value={f.sentiment} onChange={(e) => setF({ ...f, sentiment: e.target.value })}>
          <option value="">All</option>
          <option value="BULLISH">Bullish only</option>
          <option value="BEARISH">Bearish only</option>
          <option value="NEUTRAL">Neutral only</option>
        </select>
      </label>
      <label>
        Sector
        <select value={f.sector} onChange={(e) => setF({ ...f, sector: e.target.value })}>
          {SECTORS.map(([v, label]) => (
            <option key={v} value={v}>
              {label}
            </option>
          ))}
        </select>
      </label>
      <label>
        Hours
        <input
          type="number"
          min={1}
          max={720}
          style={{ width: 80 }}
          value={f.hours}
          onChange={(e) => setF({ ...f, hours: Number(e.target.value) || 24 })}
        />
      </label>
      <button type="submit" className="nh-btn primary">
        Apply
      </button>
    </form>
  )
}

/** Feed URLs come from third-party RSS — only follow http(s), never javascript: etc. */
const safeUrl = (url: string) => (/^https?:\/\//i.test(url) ? url : undefined)

function HeadlineCard({ h }: { h: Headline }) {
  const tone = h.sentiment ? h.sentiment.toLowerCase() : 'untagged'
  return (
    <div className={`nh-card ${tone}`}>
      <div className="nh-card-top">
        <a className="nh-title" href={safeUrl(h.url)} target="_blank" rel="noopener noreferrer">
          {h.title}
        </a>
        <span className={`nh-badge ${tone}`}>{h.sentiment ?? '…'}</span>
      </div>
      <div className="nh-meta">
        <span className="nh-source">{h.sourceName}</span>
        {h.sector && <span className="nh-sector">{h.sector}</span>}
        <span className="nh-time">{fmtDayTime(h.publishedAt)}</span>
      </div>
      {h.rationale && <div className="nh-rationale">{h.rationale}</div>}
    </div>
  )
}

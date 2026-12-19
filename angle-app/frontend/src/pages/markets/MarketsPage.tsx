import { getMarkets, MarketQuote, MarketsOverview, refreshMarkets } from '../../api/markets'
import { ActionButton, ActionProvider } from '../../components/actions'
import PageState from '../../components/PageState'
import { useApi } from '../../hooks/useApi'
import { fmt2, signed2 } from '../../lib/format'
import './markets.css'

/**
 * React port of templates/markets/index.html.
 * Auto-refreshes on the server's page-refresh interval (was a <meta refresh>).
 */
export default function MarketsPage() {
  const { data, error, reload } = useApi(getMarkets, { pollMs: 60_000 })

  return (
    <PageState data={data} error={error} reload={reload} what="global markets">
      {(d) => (
        <ActionProvider onDone={reload}>
          <Markets d={d} />
        </ActionProvider>
      )}
    </PageState>
  )
}

function Markets({ d }: { d: MarketsOverview }) {
  return (
    <>
      <div className="mk-head">
        <div>
          <h1>Global Markets</h1>
          <p className="sub">
            Overnight sentiment for Indian markets · refresh every {d.refreshMinutes} min from Alpha Vantage
          </p>
        </div>
        <ActionButton run={refreshMarkets} variant="plain" className="mk-btn">
          🔄 Refresh now
        </ActionButton>
      </div>

      <div className="mk-impact">
        <b>📊 Impact analysis:</b> <span>{d.impact}</span>
      </div>

      <div className="mk-grid">
        {d.quotes.map((q) => (
          <QuoteCard key={q.symbol} q={q} />
        ))}
      </div>

      <div className="mk-footer">
        <small>
          Powered by Alpha Vantage free tier. Refresh limited to ~{d.refreshMinutes}-min cache. Only fetches during 9-4 IST
          to conserve daily API quota.
        </small>
      </div>
    </>
  )
}

function QuoteCard({ q }: { q: MarketQuote }) {
  const unavailable = q.price === 0
  const dir = unavailable ? 'unavailable' : q.change >= 0 ? 'up' : 'down'
  return (
    <div className={`mk-card ${q.category.toLowerCase()} ${dir}`}>
      <div className="mk-card-top">
        <div className="mk-icon">{q.icon}</div>
        <div className="mk-label">{q.label}</div>
      </div>
      <div className="mk-price">
        {q.currency === 'INR' ? '₹' : '$'}
        {fmt2(q.price)}
      </div>
      {!unavailable && (
        <div className="mk-change">
          <span>{signed2(q.change)}</span> (<span>{signed2(q.changePct)}%</span>)
        </div>
      )}
      {q.note && <div className="mk-note">{q.note}</div>}
      {unavailable && <div className="mk-stale">Data unavailable — awaiting first fetch</div>}
    </div>
  )
}

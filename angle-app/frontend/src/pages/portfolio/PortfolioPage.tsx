import { AiPick, generatePicks, getPortfolio, PortfolioOverview } from '../../api/portfolio'
import { ActionButton, ActionProvider } from '../../components/actions'
import PageState from '../../components/PageState'
import { useApi } from '../../hooks/useApi'
import { fmtDateTime } from '../../lib/format'
import './portfolio.css'

/** React port of templates/portfolio/index.html (AI stock picks + scorecard). */
export default function PortfolioPage() {
  const { data, error, reload } = useApi(getPortfolio)

  return (
    <PageState data={data} error={error} reload={reload} what="AI picks">
      {(d) => (
        <ActionProvider onDone={reload}>
          <Portfolio d={d} />
        </ActionProvider>
      )}
    </PageState>
  )
}

function Portfolio({ d }: { d: PortfolioOverview }) {
  return (
    <>
      <div className="pf-head">
        <div>
          <h1>AI Stock Picks</h1>
          <p className="sub">
            Medium-term recommendations from Claude. Every pick is tracked so you can see actual win rate over time.
          </p>
        </div>
        <ActionButton
          run={generatePicks}
          variant="plain"
          className="pf-btn pf-btn-primary"
          confirm={'Ask Claude to analyze your instruments and generate new picks?\n(Costs ~$0.05-0.15 in API credit)'}
        >
          🤖 Generate new picks
        </ActionButton>
      </div>

      <div className="pf-stats">
        <Stat label="Open" value={d.openCount} />
        <Stat cls="won" label="Target hit" value={d.wonCount} />
        <Stat cls="lost" label="Stop hit" value={d.lostCount} />
        <Stat cls="exp" label="Expired" value={d.expCount} />
        <Stat cls="wr" label="Win rate" value={`${d.winRate}%`} />
        <Stat cls="ret" label="Avg return" value={`${d.avgReturn}%`} />
      </div>

      {d.picks.length === 0 && (
        <div className="pf-empty">
          No picks yet. Click <b>🤖 Generate new picks</b> to ask Claude to analyze your watchlist.
        </div>
      )}

      {d.picks.map((p) => (
        <PickCard key={p.id} p={p} />
      ))}
    </>
  )
}

function Stat({ cls, label, value }: { cls?: string; label: string; value: number | string }) {
  return (
    <div className={`pf-stat ${cls ?? ''}`.trim()}>
      <div className="lbl">{label}</div>
      <div className="val">{value}</div>
    </div>
  )
}

const OUTCOME: Partial<Record<AiPick['status'], { cls: string; text: string }>> = {
  HIT_TARGET: { cls: 'win', text: '✅ Target hit at' },
  HIT_STOP: { cls: 'loss', text: '❌ Stop hit at' },
  EXPIRED: { cls: 'neutral', text: '⏱️ Expired at' }
}

function PickCard({ p }: { p: AiPick }) {
  const outcome = OUTCOME[p.status]
  return (
    <div className={`pf-card ${p.status.toLowerCase()}`}>
      <div className="pf-card-head">
        <span className={`pf-badge ${p.action.toLowerCase()}`}>{p.action}</span>
        <span className="pf-symbol">{p.symbol}</span>
        <span className="pf-exchange">{p.exchange}</span>
        <span className={`pf-conf ${p.confidence.toLowerCase()}`}>{p.confidence}</span>
        <span className="pf-spacer" />
        <span className={`pf-status ${p.status}`}>{p.status}</span>
      </div>

      <div className="pf-numbers">
        <span>
          Entry <b>{p.entryPrice}</b>
        </span>
        {p.targetPrice != null && (
          <span>
            Target <b>{p.targetPrice}</b>
          </span>
        )}
        {p.stopLoss != null && (
          <span>
            Stop <b>{p.stopLoss}</b>
          </span>
        )}
        {p.horizonDays != null && (
          <span>
            Horizon <b>{p.horizonDays}d</b>
          </span>
        )}
      </div>

      {p.rationale && <div className="pf-rationale">{p.rationale}</div>}

      {outcome && (
        <div className={`pf-outcome ${outcome.cls}`}>
          {outcome.text} {p.closedPrice} · {p.returnPercent}%
        </div>
      )}

      <div className="pf-meta">
        <span>{fmtDateTime(p.createdAt)}</span>
        {p.model && <span> · {p.model}</span>}
      </div>
    </div>
  )
}

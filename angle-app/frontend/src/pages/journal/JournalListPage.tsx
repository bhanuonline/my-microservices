import { FormEvent, useCallback, useState } from 'react'
import { Link, useLocation, useNavigate, useSearchParams } from 'react-router-dom'
import { deleteTrade, JournalFilters, JournalList, listTrades, Trade } from '../../api/journal'
import PageState from '../../components/PageState'
import { apiErrorText } from '../../components/useSubmit'
import { useApi } from '../../hooks/useApi'
import { fmt2, fmtShortDateTime } from '../../lib/format'
import './journal.css'

const SEGMENTS = ['NSE', 'BSE', 'NFO', 'BFO', 'MCX', 'CDS']
const OUTCOMES = ['WIN', 'LOSS', 'BREAKEVEN', 'OPEN']

/** React port of templates/journal/list.html. Filters live in the URL, like the old GET form. */
export default function JournalListPage() {
  const [params, setParams] = useSearchParams()
  const filters: JournalFilters = {
    outcome: params.get('outcome') ?? '',
    segment: params.get('segment') ?? '',
    q: params.get('q') ?? ''
  }
  const key = `${filters.outcome}|${filters.segment}|${filters.q}`
  const fetcher = useCallback(() => listTrades(filters), [key])
  const { data, error, reload } = useApi(fetcher)

  const apply = (f: JournalFilters) => {
    const next = new URLSearchParams()
    if (f.q) next.set('q', f.q)
    if (f.outcome) next.set('outcome', f.outcome)
    if (f.segment) next.set('segment', f.segment)
    setParams(next)
  }

  return (
    <PageState data={data} error={error} reload={reload} what="the journal">
      {(d) => <Journal d={d} filters={filters} onApply={apply} reload={reload} />}
    </PageState>
  )
}

function Journal({
  d,
  filters,
  onApply,
  reload
}: {
  d: JournalList
  filters: JournalFilters
  onApply: (f: JournalFilters) => void
  reload: () => void
}) {
  const location = useLocation()
  const [flash, setFlash] = useState<string | null>((location.state as { flash?: string } | null)?.flash ?? null)
  const noFilter = !filters.outcome && !filters.segment && !filters.q
  const stat = (outcome: string) => (filters.outcome === outcome ? ' active-filter' : '')

  const remove = async (t: Trade) => {
    if (!window.confirm('Delete this trade entry?')) return
    try {
      setFlash(await deleteTrade(t.id))
      reload()
    } catch (e) {
      setFlash(apiErrorText(e))
    }
  }

  return (
    <>
      <div className="jn-head">
        <div>
          <h1>Trade Journal</h1>
          <p className="sub">Log every trade, review your patterns, improve your edge.</p>
        </div>
        <Link to="/journal/new" className="jn-btn jn-btn-primary">+ New Entry</Link>
      </div>

      {flash && <div className="jn-flash">{flash}</div>}

      <div className="jn-stats">
        <Link to="/journal" className={`jn-stat${noFilter ? ' active-filter' : ''}`}>
          <div className="lbl">Total Trades</div>
          <div className="val">{d.total}</div>
        </Link>
        <Link to="/journal?outcome=WIN" className={`jn-stat win${stat('WIN')}`}>
          <div className="lbl">Wins</div>
          <div className="val">{d.wins}</div>
        </Link>
        <Link to="/journal?outcome=LOSS" className={`jn-stat loss${stat('LOSS')}`}>
          <div className="lbl">Losses</div>
          <div className="val">{d.losses}</div>
        </Link>
        <Link to="/journal?outcome=OPEN" className={`jn-stat open${stat('OPEN')}`}>
          <div className="lbl">Open</div>
          <div className="val">{d.opens}</div>
        </Link>
        <div className="jn-stat wr">
          <div className="lbl">Win Rate</div>
          <div className="val">{d.winRate}%</div>
        </div>
        <div className={`jn-stat pnl ${d.totalPnl >= 0 ? 'pnl-pos' : 'pnl-neg'}`}>
          <div className="lbl">Total P&amp;L</div>
          <div className="val mono">₹{fmt2(d.totalPnl)}</div>
        </div>
      </div>

      <Filters key={JSON.stringify(filters)} initial={filters} onApply={onApply} />

      {d.trades.length === 0 ? (
        <div className="jn-empty">
          No trades found. <Link to="/journal/new" className="jn-link">Log your first trade →</Link>
        </div>
      ) : (
        <TradeTable trades={d.trades} onDelete={remove} />
      )}
    </>
  )
}

function Filters({ initial, onApply }: { initial: JournalFilters; onApply: (f: JournalFilters) => void }) {
  const [f, setF] = useState(initial)
  const submit = (e: FormEvent) => {
    e.preventDefault()
    onApply(f)
  }
  // Selects apply immediately (the old page auto-submitted on change).
  const pick = (patch: Partial<JournalFilters>) => {
    const next = { ...f, ...patch }
    setF(next)
    onApply(next)
  }

  return (
    <form className="jn-filters" onSubmit={submit}>
      <input type="text" placeholder="Search symbol…" className="jn-search" value={f.q} onChange={(e) => setF({ ...f, q: e.target.value })} />
      <select className="jn-select" value={f.outcome} onChange={(e) => pick({ outcome: e.target.value })}>
        <option value="">All outcomes</option>
        {OUTCOMES.map((o) => (
          <option key={o} value={o}>{o}</option>
        ))}
      </select>
      <select className="jn-select" value={f.segment} onChange={(e) => pick({ segment: e.target.value })}>
        <option value="">All segments</option>
        {SEGMENTS.map((s) => (
          <option key={s} value={s}>{s}</option>
        ))}
      </select>
      <button type="submit" className="jn-btn">Search</button>
      <Link to="/journal" className="jn-btn jn-btn-ghost">Clear</Link>
    </form>
  )
}

function TradeTable({ trades, onDelete }: { trades: Trade[]; onDelete: (t: Trade) => void }) {
  const navigate = useNavigate()
  return (
    <div className="jn-table-wrap">
      <table className="jn-table">
        <thead>
          <tr>
            <th>Date</th>
            <th>Symbol</th>
            <th>Seg</th>
            <th>Type</th>
            <th>TF</th>
            <th className="num">Entry</th>
            <th className="num">Exit</th>
            <th className="num">Qty</th>
            <th className="num">P&amp;L</th>
            <th>Outcome</th>
            <th>Strategy</th>
            <th />
          </tr>
        </thead>
        <tbody>
          {trades.map((t) => (
            <tr key={t.id} className="jn-row" onClick={() => navigate(`/journal/${t.id}`)}>
              <td className="mono">{fmtShortDateTime(t.entryDateTime)}</td>
              <td className="bold">{t.symbol}</td>
              <td><span className="jn-seg">{t.segment}</span></td>
              <td><span className={`jn-type ${t.tradeType.toLowerCase()}`}>{t.tradeType}</span></td>
              <td className="muted">{t.timeframe}</td>
              <td className="num mono">{t.entryPrice}</td>
              <td className="num mono">{t.exitPrice ?? '—'}</td>
              <td className="num">{t.quantity}</td>
              {t.pnl != null ? (
                <td className={`num mono ${t.pnl >= 0 ? 'up' : 'dn'}`}>₹{fmt2(t.pnl)}</td>
              ) : (
                <td className="num muted">—</td>
              )}
              <td><span className={`jn-outcome ${t.outcome.toLowerCase()}`}>{t.outcome}</span></td>
              <td className="muted small">{t.strategy || '—'}</td>
              <td className="actions" onClick={(e) => e.stopPropagation()}>
                <Link to={`/journal/${t.id}/edit`} className="jn-act" title="Edit">✏️</Link>
                <button type="button" className="jn-act-del" title="Delete" onClick={() => onDelete(t)}>🗑</button>
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}

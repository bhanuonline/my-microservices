import { FormEvent, useCallback, useState } from 'react'
import { Link, useSearchParams } from 'react-router-dom'
import { deleteSignalRecord, getSignalHistory, HistoryFilters, SignalHistory, SignalRecord } from '../../api/signals'
import PageState from '../../components/PageState'
import { apiErrorText } from '../../components/useSubmit'
import { useApi } from '../../hooks/useApi'
import './signal-history.css'

/**
 * React port of templates/signals/history.html.
 * "Load" / "+ New Record" open the React signal calculator.
 */
export default function SignalHistoryPage() {
  const [params, setParams] = useSearchParams()
  const filters: HistoryFilters = {
    page: Number(params.get('page') ?? 0) || 0,
    market: params.get('market') ?? '',
    symbol: params.get('symbol') ?? '',
    from: params.get('from') ?? '',
    to: params.get('to') ?? ''
  }
  const key = JSON.stringify(filters)
  const fetcher = useCallback(() => getSignalHistory(filters), [key])
  const { data, error, reload } = useApi(fetcher)

  const go = (f: HistoryFilters) => {
    const next = new URLSearchParams()
    if (f.page) next.set('page', String(f.page))
    if (f.market) next.set('market', f.market)
    if (f.symbol) next.set('symbol', f.symbol)
    if (f.from) next.set('from', f.from)
    if (f.to) next.set('to', f.to)
    setParams(next)
  }

  return (
    <div className="sh-page">
      <PageState data={data} error={error} reload={reload} what="signal history">
        {(d) => <History d={d} filters={filters} go={go} reload={reload} />}
      </PageState>
    </div>
  )
}

function History({
  d,
  filters,
  go,
  reload
}: {
  d: SignalHistory
  filters: HistoryFilters
  go: (f: HistoryFilters) => void
  reload: () => void
}) {
  const remove = async (r: SignalRecord) => {
    if (!window.confirm('Delete this record? This cannot be undone.')) return
    try {
      await deleteSignalRecord(r.id)
      reload()
    } catch (e) {
      window.alert(`Delete failed: ${apiErrorText(e)}`)
    }
  }

  return (
    <>
      <div className="hist-topbar">
        <div>
          <h1>Signal History</h1>
          <div className="sub">{d.totalItems} record{d.totalItems !== 1 ? 's' : ''} saved</div>
        </div>
        <div style={{ flex: 1 }} />
        <Link to="/signals/calculator" className="btn btn-primary" style={{ textDecoration: 'none' }}>
          + New Record
        </Link>
      </div>

      <div className="lm-content">
        <Filters key={JSON.stringify(filters)} initial={filters} markets={d.markets} go={go} />

        {d.records.length > 0 ? (
          <div className="hist-table-wrap">
            <table className="hist-table">
              <thead>
                <tr>
                  <th>Date</th>
                  <th>Market</th>
                  <th>Symbol</th>
                  <th>Signal</th>
                  <th>Sum</th>
                  <th>Note</th>
                  <th>Actions</th>
                </tr>
              </thead>
              <tbody>
                {d.records.map((r) => {
                  const sig = r.overallSignal ?? 'NEUTRAL'
                  const sum = r.overallSum ?? 0
                  return (
                    <tr key={r.id}>
                      <td className="td-date">{r.tradeDate}</td>
                      <td className="td-mkt"><span className="hist-badge mkt">{r.market}</span></td>
                      <td className="td-sym">{r.symbol}</td>
                      <td className="td-sig"><span className={`sig-badge ${sig.toLowerCase()}`}>{sig}</span></td>
                      <td className="td-sum">
                        <span className={sum > 0 ? 'sum-pos' : sum < 0 ? 'sum-neg' : 'sum-zero'}>
                          {sum > 0 ? '+' : ''}{sum}
                        </span>
                      </td>
                      <td className="td-note">{r.note || '—'}</td>
                      <td className="td-act">
                        <Link to={`/signals/calculator?load=${r.id}`} className="act-btn load">Load</Link>{' '}
                        <button type="button" className="act-btn del" onClick={() => remove(r)}>Delete</button>
                      </td>
                    </tr>
                  )
                })}
              </tbody>
            </table>
          </div>
        ) : (
          <div className="hist-empty">
            <p>No records found.</p>
            <p style={{ marginTop: 8 }}>
              <Link to="/signals/calculator">Create your first signal record →</Link>
            </p>
          </div>
        )}

        {d.totalPages > 1 && <Pager d={d} filters={filters} go={go} />}
      </div>
    </>
  )
}

function Filters({ initial, markets, go }: { initial: HistoryFilters; markets: string[]; go: (f: HistoryFilters) => void }) {
  const [f, setF] = useState(initial)
  const set = (k: 'market' | 'symbol' | 'from' | 'to') => (e: { target: { value: string } }) => setF({ ...f, [k]: e.target.value })
  const submit = (e: FormEvent) => {
    e.preventDefault()
    go({ ...f, page: 0 })
  }
  return (
    <form className="filter-bar" onSubmit={submit}>
      <select value={f.market} onChange={set('market')}>
        <option value="">All markets</option>
        {markets.map((m) => (
          <option key={m} value={m}>{m}</option>
        ))}
      </select>
      <input type="text" placeholder="Symbol…" maxLength={64} value={f.symbol} onChange={set('symbol')} />
      <input type="date" title="From date" value={f.from} onChange={set('from')} />
      <input type="date" title="To date" value={f.to} onChange={set('to')} />
      <button type="submit" className="btn btn-primary">Search</button>
      <Link to="/signals/history" className="btn btn-ghost" style={{ textDecoration: 'none' }}>Clear</Link>
    </form>
  )
}

function Pager({ d, filters, go }: { d: SignalHistory; filters: HistoryFilters; go: (f: HistoryFilters) => void }) {
  const cur = d.currentPage
  const pages: number[] = []
  for (let i = Math.max(0, cur - 2); i <= Math.min(d.totalPages - 1, cur + 2); i++) pages.push(i)
  const to = (page: number) => () => go({ ...filters, page })
  return (
    <div className="pagination">
      <span className="pag-info">
        Showing page {cur + 1} of {d.totalPages} ({d.totalItems} total)
      </span>
      <div className="pag-controls">
        <button type="button" className="pag-btn" disabled={cur === 0} onClick={to(cur - 1)}>← Prev</button>
        {pages.map((i) =>
          i === cur ? (
            <span key={i} className="pag-btn active">{i + 1}</span>
          ) : (
            <button key={i} type="button" className="pag-btn" onClick={to(i)}>{i + 1}</button>
          )
        )}
        <button type="button" className="pag-btn" disabled={cur >= d.totalPages - 1} onClick={to(cur + 1)}>Next →</button>
      </div>
    </div>
  )
}

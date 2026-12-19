import { useCallback, useState } from 'react'
import { Link, useSearchParams } from 'react-router-dom'
import { AnalysisTrade, closeAnalysisTrade, getAnalysisTrades, getAnalysisTradeStats } from '../../api/live'
import PageState from '../../components/PageState'
import { apiErrorText } from '../../components/useSubmit'
import { useApi } from '../../hooks/useApi'
import './live-trades.css'

/** React port of templates/live/trades.html — trades saved from the Analysis page. */

const FILTERS: [string, string][] = [['ALL', 'All'], ['OPEN', '🟡 Open'], ['WIN', '🟢 Wins'], ['LOSS', '🔴 Losses']]

const fmt = (v: number | null | undefined) =>
  v == null ? '—' : Number(v).toLocaleString('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
const fmtTime = (iso: string | null) =>
  iso ? new Date(iso).toLocaleString('en-IN', { timeZone: 'Asia/Kolkata', day: '2-digit', month: 'short', hour: '2-digit', minute: '2-digit', hour12: true }) : '—'

function matches(t: AnalysisTrade, f: string) {
  if (f === 'OPEN') return t.status === 'OPEN'
  if (f === 'WIN') return !!t.status?.includes('TARGET')
  if (f === 'LOSS') return t.status === 'STOP_HIT'
  return true
}

export default function AnalysisTradesPage() {
  const [params, setParams] = useSearchParams()
  const filter = params.get('filter') ?? 'ALL'
  const fetcher = useCallback(() => Promise.all([getAnalysisTrades(), getAnalysisTradeStats()]), [])
  const { data, error, reload } = useApi(fetcher)
  const [closing, setClosing] = useState<number | null>(null)
  const [toast, setToast] = useState<{ text: string; kind: 'ok' | 'err' } | null>(null)

  const showToast = (text: string, kind: 'ok' | 'err') => {
    setToast({ text, kind })
    window.setTimeout(() => setToast(null), 3000)
  }

  return (
    <div className="tr-page">
      <div className="toolbar">
        <div className="page-title">Trade Journal</div>
        <button type="button" className="btn" onClick={reload}>↻ Refresh</button>
      </div>

      <PageState data={data} error={error} reload={reload} what="trades">
        {([trades, s]) => {
          const rows = trades.filter((t) => matches(t, filter))
          const pnl = s.totalProfitPoints
          return (
            <>
              <div className="stats">
                <Stat label="Total" value={s.totalTrades} />
                <Stat label="Open" value={s.openTrades} color="#f59e0b" />
                <Stat label="Win Rate" value={s.winRate || '—'} color="#16a34a" />
                <Stat label="Wins" value={s.wins} color="#16a34a" />
                <Stat label="Losses" value={s.losses} color="#dc2626" />
                <div className="stat-card">
                  <div className="stat-lbl">Total P&amp;L (pts)</div>
                  <div className={`stat-val mono ${pnl != null && pnl >= 0 ? 'pnl-pos' : 'pnl-neg'}`}>
                    {pnl != null ? `${pnl >= 0 ? '+' : ''}${Number(pnl).toFixed(2)}` : '—'}
                  </div>
                </div>
              </div>

              <div className="tabs">
                {FILTERS.map(([k, l]) => (
                  <div key={k} className={`tab${filter === k ? ' active' : ''}`}
                    onClick={() => setParams(k === 'ALL' ? {} : { filter: k }, { replace: true })}>{l}</div>
                ))}
              </div>

              <div>
                <table className="tbl">
                  <thead>
                    <tr>
                      <th>#</th><th>Symbol</th><th>Dir</th><th>Entry</th><th>Stop</th><th>T1</th><th>T2</th><th>Status</th><th>Close</th><th>P&amp;L</th><th>Action</th>
                    </tr>
                  </thead>
                  <tbody>
                    {rows.map((t) => {
                      const open = t.status === 'OPEN'
                      const win = t.status?.includes('TARGET')
                      const loss = t.status === 'STOP_HIT'
                      const p = t.profitPoints
                      return (
                        <tr key={t.id}>
                          <td className="mono" style={{ color: 'var(--faint)', fontSize: 11 }}>#{t.id}</td>
                          <td>
                            <b>{t.symbol}</b>
                            <br />
                            <span style={{ fontSize: 10, color: 'var(--faint)' }}>{t.exchange} · {t.intervalStack ?? ''}</span>
                          </td>
                          <td className={t.direction === 'LONG' ? 'dir-long' : 'dir-short'}>{t.direction}</td>
                          <td className="mono">₹{fmt(t.entryPrice)}<br /><span style={{ fontSize: 10, color: 'var(--faint)' }}>{fmtTime(t.entryTime)}</span></td>
                          <td className="mono" style={{ color: '#dc2626' }}>{t.stopLoss != null ? `₹${fmt(t.stopLoss)}` : '—'}</td>
                          <td className="mono" style={{ color: '#16a34a' }}>
                            {t.target1 != null ? `₹${fmt(t.target1)}` : '—'}<br /><small style={{ color: 'var(--faint)' }}>{t.target1Rr ?? ''}</small>
                          </td>
                          <td className="mono" style={{ color: '#16a34a' }}>
                            {t.target2 ? `₹${fmt(t.target2)}` : '—'}<br /><small style={{ color: 'var(--faint)' }}>{t.target2Rr ?? ''}</small>
                          </td>
                          <td><span className={`badge ${open ? 'b-open' : win ? 'b-win' : loss ? 'b-loss' : 'b-manual'}`}>{t.status?.replace('_', ' ') || '—'}</span></td>
                          <td className="mono">
                            {t.closePrice ? `₹${fmt(t.closePrice)}` : '—'}<br /><small style={{ color: 'var(--faint)' }}>{t.closeTime ? fmtTime(t.closeTime) : ''}</small>
                          </td>
                          <td className={`mono ${p == null ? '' : p >= 0 ? 'pnl-pos' : 'pnl-neg'}`}>{p != null ? `${p >= 0 ? '+' : ''}${fmt(p)} pts` : '—'}</td>
                          <td>
                            {open && (
                              <button type="button" className="btn" style={{ fontSize: 11, padding: '4px 10px' }} onClick={() => setClosing(t.id)}>Close</button>
                            )}
                          </td>
                        </tr>
                      )
                    })}
                  </tbody>
                </table>
                {!rows.length && (
                  <div className="empty">
                    <p>No trades{filter !== 'ALL' ? ' in this view' : ' yet'}.</p>
                    <p style={{ fontSize: 12 }}>Open <Link to="/live/analysis">Analysis page</Link>, get a suggestion, click <b>Save Trade</b>.</p>
                  </div>
                )}
              </div>
            </>
          )
        }}
      </PageState>

      {closing != null && (
        <CloseModal
          id={closing}
          onClose={() => setClosing(null)}
          onDone={() => {
            setClosing(null)
            showToast('Trade closed', 'ok')
            reload()
          }}
          onError={(t) => showToast(t, 'err')}
        />
      )}
      {toast && <div id="toast" className={toast.kind} style={{ display: 'block' }}>{toast.text}</div>}
    </div>
  )
}

function Stat({ label, value, color }: { label: string; value: string | number; color?: string }) {
  return (
    <div className="stat-card">
      <div className="stat-lbl">{label}</div>
      <div className="stat-val" style={color ? { color } : undefined}>{value}</div>
    </div>
  )
}

function CloseModal({ id, onClose, onDone, onError }: { id: number; onClose: () => void; onDone: () => void; onError: (t: string) => void }) {
  const [price, setPrice] = useState('')
  const [notes, setNotes] = useState('')
  const [busy, setBusy] = useState(false)
  const submit = async () => {
    if (!price) return onError('Enter close price')
    setBusy(true)
    try {
      await closeAnalysisTrade(id, price, notes)
      onDone()
    } catch (e) {
      onError(apiErrorText(e))
    } finally {
      setBusy(false)
    }
  }
  return (
    <div className="modal-backdrop open" onClick={(e) => e.target === e.currentTarget && onClose()}>
      <div className="modal">
        <h3>Manual Close Trade #{id}</h3>
        <div className="field">
          <label>Close Price (current LTP)</label>
          <input type="number" step="0.05" placeholder="e.g. 685.50" value={price} autoFocus onChange={(e) => setPrice(e.target.value)} />
        </div>
        <div className="field">
          <label>Notes (optional)</label>
          <textarea rows={2} placeholder="reason for manual close" value={notes} onChange={(e) => setNotes(e.target.value)} />
        </div>
        <div className="modal-footer">
          <button type="button" className="btn" onClick={onClose}>Cancel</button>
          <button type="button" className="btn primary" onClick={submit} disabled={busy}>Close Trade</button>
        </div>
      </div>
    </div>
  )
}

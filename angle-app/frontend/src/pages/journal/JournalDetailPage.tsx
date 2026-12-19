import { ReactNode, useCallback } from 'react'
import { Link, useLocation, useNavigate, useParams } from 'react-router-dom'
import { deleteTrade, getTrade, indicatorList, Trade } from '../../api/journal'
import PageState from '../../components/PageState'
import { apiErrorText } from '../../components/useSubmit'
import { useApi } from '../../hooks/useApi'
import { fmt2, fmtDateTime } from '../../lib/format'
import './journal.css'

/** React port of templates/journal/detail.html. */
export default function JournalDetailPage() {
  const id = Number(useParams().id)
  const fetcher = useCallback(() => getTrade(id), [id])
  const { data, error, reload } = useApi(fetcher)
  return (
    <PageState data={data} error={error} reload={reload} what="the trade">
      {(t) => <Detail t={t} />}
    </PageState>
  )
}

/** "1 : 2.00" — reward/risk from entry, stop and target. */
function riskReward(t: Trade): string {
  if (t.stopLoss == null || t.target == null) return '—'
  const risk = Math.abs(t.entryPrice - t.stopLoss)
  const reward = Math.abs(t.target - t.entryPrice)
  return risk > 0 ? `1 : ${(reward / risk).toFixed(2)}` : '—'
}

function Kv({ k, children, cls }: { k: string; children: ReactNode; cls?: string }) {
  return (
    <div className="jn-kv">
      <div className="k">{k}</div>
      <div className={`v ${cls ?? ''}`.trim()}>{children}</div>
    </div>
  )
}

function Detail({ t }: { t: Trade }) {
  const navigate = useNavigate()
  const flash = (useLocation().state as { flash?: string } | null)?.flash
  const indicators = indicatorList(t)

  const remove = async () => {
    if (!window.confirm('Delete this trade entry?')) return
    try {
      const msg = await deleteTrade(t.id)
      navigate('/journal', { state: { flash: msg } })
    } catch (e) {
      window.alert(apiErrorText(e))
    }
  }

  return (
    <>
      {flash && <div className="jn-flash">{flash}</div>}

      <div className="jn-head">
        <div className="jn-detail-title">
          <span className={`jn-type lg ${t.tradeType.toLowerCase()}`}>{t.tradeType}</span>
          <span className="symbol-lg">{t.symbol}</span>
          <span className="jn-seg">{t.segment}</span>
          <span className={`jn-outcome ${t.outcome.toLowerCase()}`}>{t.outcome}</span>
        </div>
        <div className="jn-head-actions">
          <Link to={`/journal/${t.id}/edit`} className="jn-btn">Edit</Link>
          <button type="button" className="jn-btn jn-btn-danger" onClick={remove}>Delete</button>
          <Link to="/journal" className="jn-btn jn-btn-ghost">← Journal</Link>
        </div>
      </div>

      {t.pnl != null ? (
        <div className={`jn-pnl-banner ${t.pnl >= 0 ? 'pnl-pos' : 'pnl-neg'}`}>
          <div className="pnl-val mono">₹{fmt2(t.pnl)}</div>
          <div className="pnl-pct">{t.pnlPercent}%</div>
          <div className="pnl-lbl">Net P&amp;L</div>
        </div>
      ) : (
        <div className="jn-pnl-banner open-pnl">
          <div className="pnl-val">—</div>
          <div className="pnl-lbl">Trade still OPEN</div>
        </div>
      )}

      <div className="jn-detail-grid">
        <div className="jn-card">
          <div className="jn-card-title">Entry &amp; Exit</div>
          <Kv k="Entry Price" cls="mono">{t.entryPrice}</Kv>
          <Kv k="Entry Time">{fmtDateTime(t.entryDateTime)}</Kv>
          <Kv k="Exit Price" cls="mono">{t.exitPrice ?? '—'}</Kv>
          {t.exitDateTime && <Kv k="Exit Time">{fmtDateTime(t.exitDateTime)}</Kv>}
        </div>

        <div className="jn-card">
          <div className="jn-card-title">Risk Management</div>
          <Kv k="Quantity" cls="mono">{t.quantity}</Kv>
          {t.lotSize != null && <Kv k="Lot Size" cls="mono">{t.lotSize}</Kv>}
          {t.stopLoss != null && <Kv k="Stop Loss" cls="mono dn">{t.stopLoss}</Kv>}
          {t.target != null && <Kv k="Target" cls="mono up">{t.target}</Kv>}
          {t.stopLoss != null && t.target != null && <Kv k="R:R Ratio" cls="mono">{riskReward(t)}</Kv>}
        </div>

        <div className="jn-card">
          <div className="jn-card-title">Setup</div>
          <Kv k="Timeframe">{t.timeframe}</Kv>
          {t.strategy && <Kv k="Strategy">{t.strategy}</Kv>}
          {t.marketCondition && <Kv k="Market Condition">{t.marketCondition}</Kv>}
          {t.emotionalState && <Kv k="Emotional State">{t.emotionalState}</Kv>}
        </div>

        <div className="jn-card">
          <div className="jn-card-title">Meta</div>
          <Kv k="Logged">{fmtDateTime(t.createdAt)}</Kv>
          {t.updatedAt && <Kv k="Updated">{fmtDateTime(t.updatedAt)}</Kv>}
        </div>
      </div>

      {indicators.length > 0 && (
        <div className="jn-card full-width">
          <div className="jn-card-title">Indicators Used</div>
          <div className="jn-tags">
            {indicators.map((i) => (
              <span key={i} className="jn-tag">{i}</span>
            ))}
          </div>
        </div>
      )}

      {t.reasonForEntry?.trim() && (
        <div className="jn-card full-width">
          <div className="jn-card-title">Reason for Entry</div>
          <p className="jn-text">{t.reasonForEntry}</p>
        </div>
      )}

      {t.notes?.trim() && (
        <div className="jn-card full-width">
          <div className="jn-card-title">Post-Trade Notes &amp; Learnings</div>
          <p className="jn-text">{t.notes}</p>
        </div>
      )}
    </>
  )
}

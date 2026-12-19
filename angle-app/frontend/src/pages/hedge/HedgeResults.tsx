import { ReactNode, useState } from 'react'
import { CartesianGrid, Legend, Line, LineChart, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import { HedgeResult, saveHedgeToJournal, StrategyAnalysis } from '../../api/hedge'
import { apiErrorText } from '../../components/useSubmit'

/* Results half of the hedge page (port of the render* functions in templates/hedge/compare.html). */

const INR = (n: number | null | undefined) => {
  if (n == null) return '—'
  const s = new Intl.NumberFormat('en-IN', { maximumFractionDigits: 0 }).format(Math.abs(n))
  return `${n < 0 ? '-₹' : '₹'}${s}`
}
const pct = (v: number | null | undefined) => (v != null ? `${(v * 100).toFixed(1)}%` : '—')
const cls = (n: number) => (n > 0 ? 'pnl-pos' : n < 0 ? 'pnl-neg' : 'pnl-zer')

function Stars({ s, m }: { s: number; m: number }) {
  return (
    <>
      <span className="hc-stars">{'★'.repeat(Math.max(0, s))}</span>
      <span className="hc-stars-empty">{'☆'.repeat(Math.max(0, m - s))}</span>
    </>
  )
}

type Legs = { putStrike: string; callStrike: string; putPremium: string }

export default function HedgeResults({
  d,
  saved,
  legs,
  onPickExpiry
}: {
  d: HedgeResult
  saved: HedgeResult | null
  legs: Legs
  onPickExpiry: (date: string) => void
}) {
  const [showCompare, setShowCompare] = useState(false)
  const [journalOpen, setJournalOpen] = useState(false)
  const winner = d.analyses.find((a) => a.recommended)

  return (
    <div>
      <div className="hc-result-section">
        <div className="hc-result-label">Market Conditions</div>
        <Indicators d={d} />
        <ExpiryChips dates={d.expiryDates} onPick={onPickExpiry} />
      </div>

      {winner && (
        <>
          <div className="hc-winner-card">
            <div className="hc-winner-icon">🏆</div>
            <div>
              <div className="hc-winner-title">Recommended — {d.indicatorSnapshot.regime.label}</div>
              <div className="hc-winner-name">{winner.displayName}</div>
              <div className="hc-winner-body">{winner.rationale}</div>
            </div>
          </div>
          <SummaryCard w={winner} dte={d.daysToExpiry} />
        </>
      )}

      <div className="hc-result-section">
        <div className="hc-result-label">Payoff Diagram at Expiry</div>
        <div className="hc-chart-wrap">
          <PayoffChart analyses={d.analyses} />
        </div>
      </div>

      <div className="hc-result-section">
        <div className="hc-result-label">Strategy Comparison</div>
        <div className="hc-table-wrap"><ComparisonTable analyses={d.analyses} /></div>
        {d.analyses.some((a) => a.hedgeNote) && (
          <div style={{ marginTop: 10 }}>
            {d.analyses.filter((a) => a.hedgeNote).map((a) => (
              <div key={a.strategy} className="hc-note"><b>{a.displayName}:</b> {a.hedgeNote}</div>
            ))}
          </div>
        )}
      </div>

      <div className="hc-result-section">
        <div className="hc-result-label">
          Time Decay <span style={{ fontWeight: 400, fontSize: 11.5, color: 'var(--ink-soft)' }}>— stock stays at entry price</span>
        </div>
        <div className="hc-table-wrap"><DecayTable analyses={d.analyses} /></div>
      </div>

      <div className="hc-result-section">
        <div className="hc-result-label">P&amp;L Scenarios at Expiry</div>
        <div className="hc-table-wrap"><ScenarioTable analyses={d.analyses} /></div>
      </div>

      {saved && (
        <div className="hc-actions" style={{ marginTop: 8 }}>
          <button type="button" className="hc-btn hc-btn-outline" onClick={() => setShowCompare((v) => !v)}>
            {showCompare ? 'Hide comparison' : 'Compare with Saved'}
          </button>
        </div>
      )}
      {saved && showCompare && (
        <div className="hc-result-section">
          <div className="hc-result-label" style={{ color: 'var(--accent,#6366f1)' }}>Snapshot Comparison</div>
          <div className="hc-table-wrap"><CompareTable s={saved} c={d} /></div>
        </div>
      )}

      <div className="hc-actions" style={{ marginTop: 8 }}>
        <button type="button" className="hc-btn hc-btn-primary" onClick={() => setJournalOpen(true)}>Save to Trade Journal</button>
      </div>

      {journalOpen && <JournalModal d={d} legs={legs} onClose={() => setJournalOpen(false)} />}
    </div>
  )
}

// ── Market conditions ───────────────────────────────────────────────────

function Indicators({ d }: { d: HedgeResult }) {
  const snap = d.indicatorSnapshot
  const sc = (s: number) => (s >= 2 ? 'score-good' : s === 1 ? 'score-mid' : 'score-bad')
  const inds = [
    { label: 'RSI (14)', value: snap.rsi != null ? Number(snap.rsi).toFixed(1) : 'N/A', sig: snap.rsiSignal, score: snap.rsiScore, max: 2 },
    { label: 'ADX (14)', value: snap.adx != null ? Number(snap.adx).toFixed(1) : 'N/A', sig: snap.adxSignal, score: snap.adxScore, max: 2 },
    { label: 'EMA-21', value: snap.ema21 != null ? Number(snap.ema21).toFixed(2) : 'N/A', sig: snap.ema21Signal, score: snap.ema21Score, max: 2 },
    { label: 'Total', value: `${snap.totalScore}/6`, sig: snap.regime.label, score: snap.totalScore, max: 6 }
  ]
  const r = snap.regime
  const hvCls = d.hv30Assessment === 'CHEAP' ? 'pnl-pos' : d.hv30Assessment === 'EXPENSIVE' ? 'pnl-neg' : ''
  return (
    <>
      <div className="hc-indicator-row">
        {inds.map((i) => (
          <div key={i.label} className="hc-ind-card">
            <div className="ind-label">{i.label}</div>
            <div className="ind-value">{i.value}</div>
            <div className="ind-signal">{i.sig}</div>
            <div className={`ind-score ${sc(i.score)}`}><Stars s={i.score} m={i.max} /> {i.score}/{i.max}</div>
          </div>
        ))}
      </div>
      <div style={{ display: 'flex', gap: 10, flexWrap: 'wrap', alignItems: 'center', marginTop: 10 }}>
        <div className={`hc-regime hc-regime-${r.name}`}>
          <span className="regime-label">Regime</span>
          <span className="regime-name">{r.label}</span>
          <span className="regime-desc">— {r.description}</span>
        </div>
        {d.hv30 > 0 && (
          <div className="hc-regime">
            <span className="regime-label">HV30</span>
            <span className={`regime-name ${hvCls}`}>{(d.hv30 * 100).toFixed(1)}%</span>
            <span className="regime-desc">— PUT premium is <b>{d.hv30Assessment}</b></span>
          </div>
        )}
      </div>
    </>
  )
}

function ExpiryChips({ dates, onPick }: { dates: string[]; onPick: (d: string) => void }) {
  if (!dates?.length) return null
  return (
    <div className="hc-expiry-row">
      NSE monthly expiries:{' '}
      {dates.map((d) => {
        const [y, m, day] = d.split('-').map(Number)
        const dt = new Date(y, m - 1, day)
        const diff = Math.round((dt.getTime() - Date.now()) / 86400000)
        return (
          <span key={d} className="hc-expiry-chip" title={`Set expiry to ${d}`} onClick={() => onPick(d)}>
            {dt.toLocaleDateString('en-IN', { day: 'numeric', month: 'short', year: 'numeric' })} ({diff}d)
          </span>
        )
      })}
    </div>
  )
}

function SummaryCard({ w, dte }: { w: StrategyAnalysis; dte: number }) {
  const bePct = Number(w.breakevenDistancePct)
  const theta = Number(w.dailyTheta)
  const thetaStr = Math.abs(theta) < 0.5 ? '~₹0/day' : `${theta > 0 ? '+' : ''}${INR(theta)}/day`
  return (
    <div className="hc-summary-grid">
      <SummaryItem label="Max Loss" value={INR(-Number(w.maxLoss))} valueCls="pnl-neg" sub="worst case" />
      <SummaryItem label="Breakeven" value={`₹${Number(w.breakeven).toFixed(2)}`}
        sub={`${bePct > 0 ? '+' : ''}${bePct.toFixed(1)}% from entry`} subCls={bePct > 0 ? 'pnl-neg' : 'pnl-pos'} />
      <SummaryItem label="Max Gain" value={w.maxGain == null ? 'Unlimited' : INR(Number(w.maxGain))} valueCls="pnl-pos"
        sub={`Risk/Reward: ${w.riskRewardRatio}`} />
      <SummaryItem label="Daily Theta" value={thetaStr} valueCls={cls(theta)} sub={`${dte} days to expiry`} />
    </div>
  )
}

function SummaryItem({ label, value, valueCls = '', sub, subCls = '' }: { label: string; value: string; valueCls?: string; sub: string; subCls?: string }) {
  return (
    <div className="hc-summary-item">
      <div className="hc-summary-label">{label}</div>
      <div className={`hc-summary-value ${valueCls}`}>{value}</div>
      <div className={`hc-summary-sub ${subCls}`}>{sub}</div>
    </div>
  )
}

// ── Payoff chart ────────────────────────────────────────────────────────

const CHART_COLORS = ['#6366f1', '#16a34a', '#f59e0b', '#ef4444']

function PayoffChart({ analyses }: { analyses: StrategyAnalysis[] }) {
  if (!analyses.length) return null
  // One row per price point: { label, [strategy]: netPnl, zero: 0 }
  const rows = analyses[0].chartScenarios.map((s, i) => {
    const row: Record<string, string | number> = { label: s.priceLabel, zero: 0 }
    analyses.forEach((a) => (row[a.strategy] = Number(a.chartScenarios[i]?.netPnl ?? 0)))
    return row
  })
  return (
    <ResponsiveContainer width="100%" height="100%">
      <LineChart data={rows} margin={{ top: 8, right: 16, bottom: 4, left: 8 }}>
        <CartesianGrid stroke="rgba(128,128,128,.1)" />
        <XAxis dataKey="label" tick={{ fontSize: 11 }} interval="preserveStartEnd" minTickGap={20} />
        <YAxis tickFormatter={(v) => INR(Number(v))} tick={{ fontSize: 11 }} width={80} />
        <Tooltip formatter={(v) => INR(Number(v))} />
        <Legend wrapperStyle={{ fontSize: 12 }} />
        {analyses.map((a, i) => (
          <Line key={a.strategy} type="monotone" dataKey={a.strategy} name={a.displayName} stroke={CHART_COLORS[i % CHART_COLORS.length]}
            strokeWidth={2} dot={{ r: 2 }} strokeDasharray={a.recommended ? undefined : '4 3'} isAnimationActive={false} />
        ))}
        <Line type="linear" dataKey="zero" name="Break-even" stroke="rgba(128,128,128,.4)" strokeWidth={1} strokeDasharray="2 4"
          dot={false} isAnimationActive={false} />
      </LineChart>
    </ResponsiveContainer>
  )
}

// ── Tables ──────────────────────────────────────────────────────────────

function StrategyHeads({ analyses, first, badge }: { analyses: StrategyAnalysis[]; first: ReactNode; badge: string }) {
  return (
    <thead>
      <tr>
        {first}
        {analyses.map((a) => (
          <th key={a.strategy} className={a.recommended ? 'hc-col-winner' : ''}>
            {a.displayName}
            {a.recommended && <> <span className="hc-badge-rec">{badge}</span></>}
          </th>
        ))}
      </tr>
    </thead>
  )
}

function premCell(v: number) {
  const n = Number(v)
  if (Math.abs(n) < 0.01) return <span className="prem-zero">₹0</span>
  if (n < 0) return <span className="prem-debit">-₹{Math.abs(n).toFixed(2)}/share</span>
  return <span className="prem-credit">+₹{n.toFixed(2)}/share</span>
}

function costCell(v: number) {
  const n = Number(v)
  if (Math.abs(n) < 1) return <span className="prem-zero">—</span>
  return n > 0 ? <span className="prem-debit">{INR(-n)} paid</span> : <span className="prem-credit">{INR(-n)} received</span>
}

function ComparisonTable({ analyses }: { analyses: StrategyAnalysis[] }) {
  const rows: { label: string; fn: (a: StrategyAnalysis) => ReactNode }[] = [
    { label: 'Position', fn: (a) => <small style={{ color: 'var(--ink-soft)' }}>{a.position}</small> },
    { label: 'Net Premium', fn: (a) => premCell(a.netPremiumPerShare) },
    { label: 'Total Cost', fn: (a) => costCell(a.totalPremiumCost) },
    {
      label: 'Breakeven',
      fn: (a) => {
        const p = Number(a.breakevenDistancePct)
        return (
          <>
            <span style={{ fontFamily: 'monospace' }}>₹{Number(a.breakeven).toFixed(2)}</span>
            <span className={p > 0 ? 'pnl-neg' : 'pnl-pos'} style={{ fontSize: 11, marginLeft: 4 }}>{p > 0 ? '+' : ''}{p.toFixed(1)}%</span>
          </>
        )
      }
    },
    { label: 'Max Gain', fn: (a) => (a.maxGain == null ? <span className="hc-unlimited">Unlimited</span> : <span className="pnl-pos">{INR(Number(a.maxGain))}</span>) },
    { label: 'Max Loss', fn: (a) => <span className="pnl-neg">{INR(-Number(a.maxLoss))}</span> },
    { label: 'Risk / Reward', fn: (a) => <span style={{ fontFamily: 'monospace', fontSize: 12 }}>{a.riskRewardRatio}</span> },
    {
      label: 'Daily Theta',
      fn: (a) => {
        const t = Number(a.dailyTheta)
        if (Math.abs(t) < 0.5) return <span className="pnl-zer">~₹0</span>
        return <span className={t > 0 ? 'pnl-pos' : 'pnl-neg'}>{t > 0 ? '+' : ''}{INR(t)}/day</span>
      }
    },
    {
      label: 'P(Profit)',
      fn: (a) => <span className={a.probabilityOfProfit >= 0.6 ? 'pnl-pos' : a.probabilityOfProfit < 0.4 ? 'pnl-neg' : ''}>{pct(a.probabilityOfProfit)}</span>
    },
    { label: 'Days to B/E', fn: (a) => (a.estimatedDaysToBreakeven > 0 ? `${a.estimatedDaysToBreakeven}d` : '—') },
    { label: 'Regime Fit', fn: (a) => <Stars s={a.regimeFitScore} m={5} /> }
  ]
  return (
    <table className="hc-table">
      <StrategyHeads analyses={analyses} first={<th>Metric</th>} badge="BEST FIT" />
      <tbody>
        {rows.map((row) => (
          <tr key={row.label}>
            <td className="hc-row-label">{row.label}</td>
            {analyses.map((a) => <td key={a.strategy}>{row.fn(a)}</td>)}
          </tr>
        ))}
      </tbody>
    </table>
  )
}

function DecayTable({ analyses }: { analyses: StrategyAnalysis[] }) {
  const base = analyses[0]?.timeDecay ?? []
  return (
    <table className="hc-table">
      <StrategyHeads analyses={analyses} first={<><th>Time</th><th>Days Left</th></>} badge="BEST" />
      <tbody>
        {base.map((row, i) => (
          <tr key={i}>
            <td className="hc-row-label">{row.label}</td>
            <td>{row.daysRemaining}d</td>
            {analyses.map((a) => {
              const n = Number(a.timeDecay[i]?.estimatedNetPnl ?? 0)
              return <td key={a.strategy} className={cls(n)}>{INR(n)}</td>
            })}
          </tr>
        ))}
      </tbody>
    </table>
  )
}

function ScenarioTable({ analyses }: { analyses: StrategyAnalysis[] }) {
  const base = analyses[0]?.scenarios ?? []
  return (
    <table className="hc-table">
      <StrategyHeads analyses={analyses} first={<><th>Price at Expiry</th><th>Move</th></>} badge="BEST FIT" />
      <tbody>
        {base.map((sc, i) => (
          <tr key={i}>
            <td className="hc-row-label" style={{ fontFamily: 'monospace' }}>₹{Number(sc.priceAtExpiry).toFixed(2)}</td>
            <td>{sc.priceLabel}</td>
            {analyses.map((a) => {
              const n = Number(a.scenarios[i]?.netPnl ?? 0)
              return <td key={a.strategy} className={cls(n)}>{INR(n)}</td>
            })}
          </tr>
        ))}
      </tbody>
    </table>
  )
}

function CompareTable({ s, c }: { s: HedgeResult; c: HedgeResult }) {
  const rows: { label: string; fn: (a: StrategyAnalysis) => ReactNode }[] = [
    { label: 'Max Loss', fn: (a) => INR(-Number(a.maxLoss)) },
    { label: 'Max Gain', fn: (a) => (a.maxGain == null ? 'Unlimited' : INR(Number(a.maxGain))) },
    { label: 'Breakeven', fn: (a) => `₹${Number(a.breakeven).toFixed(2)}` },
    { label: 'P(profit)', fn: (a) => pct(a.probabilityOfProfit) },
    { label: 'Regime Fit', fn: (a) => <Stars s={a.regimeFitScore} m={5} /> }
  ]
  return (
    <table className="hc-table">
      <thead>
        <tr>
          <th>Strategy</th>
          {s.analyses.map((a) => (
            <th key={a.strategy}>
              {a.displayName}
              <br />
              <small style={{ fontWeight: 400, color: 'var(--ink-soft)' }}>Saved vs Current</small>
            </th>
          ))}
        </tr>
      </thead>
      <tbody>
        {rows.map((row) => (
          <tr key={row.label}>
            <td className="hc-row-label">{row.label}</td>
            {s.analyses.map((sa) => {
              const ca = c.analyses.find((a) => a.strategy === sa.strategy)
              return (
                <td key={sa.strategy}>
                  {row.fn(sa)} <span style={{ color: 'var(--ink-soft)', margin: '0 4px' }}>→</span> {ca ? row.fn(ca) : '—'}
                </td>
              )
            })}
          </tr>
        ))}
      </tbody>
    </table>
  )
}

// ── Journal modal ───────────────────────────────────────────────────────

function JournalModal({ d, legs, onClose }: { d: HedgeResult; legs: Legs; onClose: () => void }) {
  const [strategy, setStrategy] = useState(d.analyses.find((a) => a.recommended)?.strategy ?? d.analyses[0]?.strategy ?? '')
  const [msg, setMsg] = useState<{ ok: boolean; text: string } | null>(null)

  const save = async () => {
    const a = d.analyses.find((x) => x.strategy === strategy)
    if (!a) return setMsg({ ok: false, text: 'Select a strategy.' })
    setMsg({ ok: true, text: 'Saving…' })
    try {
      const text = await saveHedgeToJournal({
        symbol: d.symbol,
        entryPrice: d.entryPrice,
        quantity: d.quantity,
        strategyName: a.displayName,
        regime: d.indicatorSnapshot.regime.label,
        rationale: a.rationale,
        putStrike: legs.putStrike || null,
        callStrike: legs.callStrike || null,
        putPremium: legs.putPremium || null,
        maxLoss: a.maxLoss,
        breakeven: a.breakeven
      })
      setMsg({ ok: true, text: `✓ ${text}` })
      window.setTimeout(onClose, 1500)
    } catch (e) {
      setMsg({ ok: false, text: apiErrorText(e) })
    }
  }

  return (
    <div className="hc-modal-bg" style={{ display: 'flex' }} onClick={(e) => e.target === e.currentTarget && onClose()}>
      <div className="hc-modal">
        <div className="hc-modal-title">Save to Trade Journal</div>
        <div style={{ marginBottom: 14, fontSize: 13, color: 'var(--ink-soft)' }}>
          {d.symbol} @ ₹{Number(d.entryPrice).toFixed(2)} — {d.quantity} shares | {d.indicatorSnapshot.regime.label}
        </div>
        <div style={{ marginBottom: 18 }}>
          <label style={{ display: 'block', fontSize: 11.5, fontWeight: 600, color: 'var(--ink-soft)', textTransform: 'uppercase', letterSpacing: '.04em', marginBottom: 8 }}>
            Strategy to save
          </label>
          <select value={strategy} onChange={(e) => setStrategy(e.target.value)}
            style={{ display: 'block', width: '100%', padding: '9px 10px', fontSize: 13.5, fontFamily: 'inherit', border: '1px solid var(--border)', borderRadius: 7, background: 'var(--bg)', color: 'var(--ink)', outline: 'none' }}>
            {d.analyses.map((a) => (
              <option key={a.strategy} value={a.strategy}>{a.displayName}{a.recommended ? ' (Recommended)' : ''}</option>
            ))}
          </select>
        </div>
        <div style={{ display: 'flex', gap: 10 }}>
          <button type="button" className="hc-btn" onClick={save}>Save</button>
          <button type="button" className="hc-btn hc-btn-outline" onClick={onClose}>Cancel</button>
        </div>
        {msg && <div style={{ marginTop: 10, fontSize: 13, color: msg.ok ? '#16a34a' : '#dc2626' }}>{msg.text}</div>}
      </div>
    </div>
  )
}

import { FormEvent, useState } from 'react'
import { Link } from 'react-router-dom'
import { BacktestForm, BacktestResult, getBacktestForm, runBacktest } from '../../api/admin'
import PageState from '../../components/PageState'
import { apiErrorText } from '../../components/useSubmit'
import { useApi } from '../../hooks/useApi'
import './backtest.css'

/** React port of templates/admin/backtest.html. Results are ephemeral (nothing saved). */

const DEFAULTS = {
  symbolToken: '', interval: 'FIVE_MINUTE', daysBack: '30', minAgreement: '3', trailingMode: 'PERCENT', trailingActivation: '0.30',
  expiryBars: '48', capital: '500000', riskPercent: '1.0', lotSize: '1', sizingMode: 'RISK_BASED', fixedLots: '1'
}
type FormState = typeof DEFAULTS

const dt = (iso: string | null) => (iso ? new Date(iso).toLocaleString('en-IN', { day: '2-digit', month: 'short', hour: '2-digit', minute: '2-digit', hour12: false }) : '—')
const upDown = (n: number) => (n > 0 ? 'up' : 'down')

export default function BacktestPage() {
  const { data, error, reload } = useApi(getBacktestForm)
  return (
    <div className="bt-page">
      <div className="bt-head">
        <div>
          <h1>Pipeline Backtest</h1>
          <p className="sub">Replay historical candles through the consensus + trailing pipeline. Measure real win rate before risking capital.</p>
        </div>
      </div>
      <PageState data={data} error={error} reload={reload} what="the backtest form">
        {(f) => <Backtest form={f} />}
      </PageState>
    </div>
  )
}

function Backtest({ form }: { form: BacktestForm }) {
  const [f, setF] = useState<FormState>({ ...DEFAULTS, symbolToken: form.instruments[0]?.symbolToken ?? '' })
  const [result, setResult] = useState<BacktestResult | null>(null)
  const [busy, setBusy] = useState(false)
  const [err, setErr] = useState<string | null>(null)
  const set = (k: keyof FormState) => (e: { target: { value: string } }) => setF({ ...f, [k]: e.target.value })

  if (!form.enabled) {
    return (
      <div className="bt-disabled-banner">
        <div className="bt-disabled-title">🚫 Backtest is disabled</div>
        <div className="bt-disabled-body">
          The Backtest feature is currently turned off. Go to the <Link to="/dashboard">dashboard</Link> and click the <b>OFF</b> button on the
          Backtest card to switch it back <b>ON</b>.
        </div>
      </div>
    )
  }

  const run = async (e: FormEvent) => {
    e.preventDefault()
    setBusy(true)
    setErr(null)
    const exchange = form.instruments.find((i) => i.symbolToken === f.symbolToken)?.exchange ?? 'NSE'
    try {
      setResult(await runBacktest({ ...f, exchange }))
    } catch (ex) {
      setErr(apiErrorText(ex))
    } finally {
      setBusy(false)
    }
  }

  return (
    <>
      <form className="bt-form" onSubmit={run}>
        <label>Instrument
          <select required value={f.symbolToken} onChange={set('symbolToken')}>
            {form.instruments.map((i) => <option key={i.symbolToken} value={i.symbolToken}>{i.symbol} ({i.symbolToken})</option>)}
          </select>
        </label>
        <label>Interval
          <select value={f.interval} onChange={set('interval')}>
            <option value="FIVE_MINUTE">5 min</option>
            <option value="FIFTEEN_MINUTE">15 min</option>
            <option value="ONE_HOUR">1 hour</option>
            <option value="ONE_DAY">Daily</option>
          </select>
        </label>
        <label>Days back<input type="number" min={5} max={365} value={f.daysBack} onChange={set('daysBack')} /></label>
        <label>Min agreement<input type="number" min={1} max={7} value={f.minAgreement} onChange={set('minAgreement')} /></label>
        <label>Trailing mode
          <select value={f.trailingMode} onChange={set('trailingMode')}>
            <option value="NONE">None</option>
            <option value="PERCENT">Percent (0.4%)</option>
          </select>
        </label>
        <label>Trail activation<input type="number" step="0.01" min={0} max={1} value={f.trailingActivation} onChange={set('trailingActivation')} /></label>
        <label>Expiry bars<input type="number" min={4} max={500} value={f.expiryBars} onChange={set('expiryBars')} /></label>
        <label>Capital (₹)<input type="number" min={10000} step={10000} value={f.capital} onChange={set('capital')} /></label>
        <label>Risk %<input type="number" step="0.1" min={0.1} max={5} value={f.riskPercent} onChange={set('riskPercent')} /></label>
        <label>Lot size
          <input type="number" min={1} value={f.lotSize} onChange={set('lotSize')} title="Units per contract. Nifty=75, BankNifty=15, cash equity=1" />
        </label>
        <label>Sizing mode
          <select value={f.sizingMode} onChange={set('sizingMode')}>
            <option value="RISK_BASED">Risk-based (capital × risk%)</option>
            <option value="FIXED_LOTS">Fixed lots per trade</option>
          </select>
        </label>
        <label>Fixed lots
          <input type="number" min={1} max={100} value={f.fixedLots} onChange={set('fixedLots')} title="Only used when sizing mode = FIXED_LOTS" />
        </label>
        <button type="submit" className="bt-btn primary" disabled={busy || !f.symbolToken}>{busy ? '⏳ Running…' : '▶️ Run backtest'}</button>
      </form>

      {err && (
        <div className="bt-disabled-banner">
          <div className="bt-disabled-title">🚫 Cannot run</div>
          <div className="bt-disabled-body">{err}</div>
        </div>
      )}

      {!result ? (
        <div className="bt-empty">Pick an instrument and click Run to backtest the pipeline. Nothing is saved to DB — results are ephemeral.</div>
      ) : (
        <Result r={result} />
      )}
    </>
  )
}

function Result({ r }: { r: BacktestResult }) {
  const stats: [string, string, string?][] = [
    ['Signals fired', String(r.signalsFired)],
    ['Target hit', String(r.wins), 'win'],
    ['Stop hit', String(r.losses), 'loss'],
    ['Trailed exit', String(r.trailed), 'trail'],
    ['Expired', String(r.expired)],
    ['Win rate', `${r.winRate}%`, 'highlight']
  ]
  return (
    <div className="bt-result">
      {r.warnings && <div className="bt-warn">{r.warnings}</div>}
      <h2>{r.symbol} · {r.interval} · {r.fromDate} → {r.toDate}</h2>
      <div className="bt-stats">
        {stats.map(([l, v, c]) => (
          <div key={l} className={`bt-stat${c ? ` ${c}` : ''}`}><div className="lbl">{l}</div><div className="val">{v}</div></div>
        ))}
        <div className="bt-stat"><div className="lbl">Avg return / trade</div><div className={`val ${upDown(r.avgReturn)}`}>{r.avgReturn}%</div></div>
        <div className="bt-stat highlight"><div className="lbl">Total return</div><div className={`val ${upDown(r.totalReturnPct)}`}>{r.totalReturnPct}%</div></div>
        <div className="bt-stat"><div className="lbl">Max drawdown</div><div className="val down">{r.maxDrawdownPct}%</div></div>
        <div className="bt-stat"><div className="lbl">Profit factor</div><div className="val">{r.profitFactor}</div></div>
        <div className="bt-stat"><div className="lbl">Expectancy ₹</div><div className={`val ${upDown(r.expectancy)}`}>₹{r.expectancy}</div></div>
        <div className="bt-stat"><div className="lbl">Final capital</div><div className="val">₹{r.finalCapital.toLocaleString('en-IN')}</div></div>
      </div>

      <h3>Trades ({r.trades.length})</h3>
      <table className="bt-trades">
        <thead>
          <tr>
            <th>#</th><th>Entry time</th><th>Action</th><th>Entry</th><th>Target</th><th>Stop</th>
            <th title="How many strategies agreed">Agreed</th><th>Strategies</th>
            <th title="Lots taken">Lots</th><th title="Total units (lots × lot size)">Units</th><th title="Notional value in ₹ = units × entry">Notional ₹</th>
            <th>Exit time</th><th>Exit</th><th>Reason</th><th>Return %</th><th>P&amp;L ₹</th>
          </tr>
        </thead>
        <tbody>
          {r.trades.map((t) => (
            <tr key={t.index} className={t.pnlRupees >= 0 ? 'win-row' : 'loss-row'}>
              <td>{t.index}</td>
              <td>{dt(t.entryAt)}</td>
              <td>{t.action}</td>
              <td>{t.entryPrice}</td>
              <td>{t.targetPrice}</td>
              <td>{t.stopPrice}</td>
              <td>{t.agreedStrategies}</td>
              <td title={t.agreedStrategyNames} style={{ maxWidth: 280, overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>{t.agreedStrategyNames}</td>
              <td>{t.lots}</td>
              <td>{t.units}</td>
              <td>{t.notional}</td>
              <td>{dt(t.exitAt)}</td>
              <td>{t.exitPrice ?? '—'}</td>
              <td>{t.exitReason}</td>
              <td>{t.returnPercent}%</td>
              <td>{t.pnlRupees}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}

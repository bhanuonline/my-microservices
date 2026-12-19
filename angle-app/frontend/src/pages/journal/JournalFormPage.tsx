import { FormEvent, ReactNode, useCallback, useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router-dom'
import {
  createTrade,
  getJournalOptions,
  getTrade,
  indicatorList,
  JournalOptions,
  Trade,
  TradeInput,
  updateTrade
} from '../../api/journal'
import PageState from '../../components/PageState'
import { apiErrorText } from '../../components/useSubmit'
import { useApi } from '../../hooks/useApi'
import { toDateTimeInput } from '../../lib/format'
import './journal.css'

/**
 * React port of templates/journal/form.html — /journal/new and /journal/:id/edit.
 * Saves via POST/PUT /api/journal; outcome and P&L are computed by the server.
 */
export default function JournalFormPage() {
  const params = useParams()
  const id = params.id ? Number(params.id) : null
  const fetcher = useCallback(
    () => Promise.all([getJournalOptions(), id != null ? getTrade(id) : Promise.resolve(null)]),
    [id]
  )
  const { data, error, reload } = useApi(fetcher)
  return (
    <PageState data={data} error={error} reload={reload} what="the form">
      {([options, trade]) => <TradeForm key={id ?? 'new'} options={options} trade={trade} />}
    </PageState>
  )
}

/** Form state: every input is a string while typing; converted on submit. */
type FormState = Record<
  | 'symbol' | 'segment' | 'tradeType' | 'timeframe'
  | 'entryPrice' | 'entryDateTime' | 'stopLoss' | 'target' | 'quantity' | 'lotSize'
  | 'exitPrice' | 'exitDateTime'
  | 'strategy' | 'marketCondition' | 'emotionalState' | 'reasonForEntry' | 'notes',
  string
>

const str = (v: number | string | null | undefined) => (v == null ? '' : String(v))

function initialState(t: Trade | null): FormState {
  return {
    symbol: str(t?.symbol),
    segment: str(t?.segment),
    tradeType: str(t?.tradeType),
    timeframe: str(t?.timeframe),
    entryPrice: str(t?.entryPrice),
    entryDateTime: toDateTimeInput(t?.entryDateTime),
    stopLoss: str(t?.stopLoss),
    target: str(t?.target),
    quantity: str(t?.quantity),
    lotSize: str(t?.lotSize),
    exitPrice: str(t?.exitPrice),
    exitDateTime: toDateTimeInput(t?.exitDateTime),
    strategy: str(t?.strategy),
    marketCondition: str(t?.marketCondition),
    emotionalState: str(t?.emotionalState),
    reasonForEntry: str(t?.reasonForEntry),
    notes: str(t?.notes)
  }
}

const num = (s: string) => (s.trim() === '' ? null : Number(s))
const int = (s: string) => (s.trim() === '' ? null : parseInt(s, 10))

function toInput(f: FormState, indicators: string[]): TradeInput {
  return {
    symbol: f.symbol,
    segment: f.segment,
    tradeType: f.tradeType,
    timeframe: f.timeframe,
    entryPrice: num(f.entryPrice),
    entryDateTime: f.entryDateTime,
    stopLoss: num(f.stopLoss),
    target: num(f.target),
    quantity: int(f.quantity),
    lotSize: int(f.lotSize),
    exitPrice: num(f.exitPrice),
    exitDateTime: f.exitDateTime || null,
    indicators,
    strategy: f.strategy,
    reasonForEntry: f.reasonForEntry,
    marketCondition: f.marketCondition,
    emotionalState: f.emotionalState,
    notes: f.notes
  }
}

function TradeForm({ options, trade }: { options: JournalOptions; trade: Trade | null }) {
  const navigate = useNavigate()
  const editing = trade != null
  const [f, setF] = useState<FormState>(() => initialState(trade))
  const [indicators, setIndicators] = useState<string[]>(() => (trade ? indicatorList(trade) : []))
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)

  const set = (k: keyof FormState) => (e: { target: { value: string } }) => setF((prev) => ({ ...prev, [k]: e.target.value }))
  const toggle = (ind: string) =>
    setIndicators((prev) => (prev.includes(ind) ? prev.filter((i) => i !== ind) : [...prev, ind]))

  const submit = async (e: FormEvent) => {
    e.preventDefault()
    setBusy(true)
    setError(null)
    try {
      const input = toInput(f, indicators)
      const saved = trade ? await updateTrade(trade.id, input) : await createTrade(input)
      navigate(`/journal/${saved.id}`, { state: { flash: editing ? 'Trade updated.' : 'Trade saved successfully.' } })
    } catch (err) {
      setError(apiErrorText(err))
      setBusy(false)
    }
  }

  return (
    <>
      <div className="jn-head">
        <div>
          <h1>{editing ? 'Edit Trade' : 'Log New Trade'}</h1>
          <p className="sub">Fill in trade details. Exit fields are optional for open trades.</p>
        </div>
        <Link to="/journal" className="jn-btn jn-btn-ghost">← Back to Journal</Link>
      </div>

      {error && <div className="jn-flash" style={{ borderColor: 'var(--bad)', color: 'var(--bad)' }}>{error}</div>}

      <form className="jn-form" onSubmit={submit}>
        <div className="jn-section">
          <div className="jn-section-title">Trade Basics</div>
          <div className="jn-grid">
            <Field label="Symbol *">
              <input type="text" value={f.symbol} onChange={set('symbol')} placeholder="e.g. NIFTY, BANKNIFTY, RELIANCE" required maxLength={64} />
            </Field>
            <Field label="Segment *">
              <Select value={f.segment} onChange={set('segment')} placeholder="Select segment" options={options.segments} required />
            </Field>
            <Field label="Trade Type *">
              <select value={f.tradeType} onChange={set('tradeType')} required>
                <option value="">Select type</option>
                <option value="BUY">BUY (Long)</option>
                <option value="SELL">SELL (Short)</option>
              </select>
            </Field>
            <Field label="Timeframe *">
              <Select value={f.timeframe} onChange={set('timeframe')} placeholder="Select TF" options={options.timeframes} required />
            </Field>
          </div>
        </div>

        <div className="jn-section">
          <div className="jn-section-title">Entry</div>
          <div className="jn-grid">
            <Field label="Entry Price *">
              <input type="number" value={f.entryPrice} onChange={set('entryPrice')} step="0.01" min="0" placeholder="0.00" required />
            </Field>
            <Field label="Entry Date & Time *">
              <input type="datetime-local" value={f.entryDateTime} onChange={set('entryDateTime')} required />
            </Field>
            <Field label="Stop Loss">
              <input type="number" value={f.stopLoss} onChange={set('stopLoss')} step="0.01" min="0" placeholder="0.00" />
            </Field>
            <Field label="Target">
              <input type="number" value={f.target} onChange={set('target')} step="0.01" min="0" placeholder="0.00" />
            </Field>
            <Field label="Quantity *">
              <input type="number" value={f.quantity} onChange={set('quantity')} min="1" placeholder="1" required />
            </Field>
            <Field label="Lot Size">
              <input type="number" value={f.lotSize} onChange={set('lotSize')} min="1" placeholder="e.g. 50 for NIFTY" />
            </Field>
          </div>
        </div>

        <div className="jn-section">
          <div className="jn-section-title">
            Exit <span className="optional">(leave blank if trade is still open)</span>
          </div>
          <div className="jn-grid">
            <Field label="Exit Price">
              <input type="number" value={f.exitPrice} onChange={set('exitPrice')} step="0.01" min="0" placeholder="0.00" />
            </Field>
            <Field label="Exit Date & Time">
              <input type="datetime-local" value={f.exitDateTime} onChange={set('exitDateTime')} />
            </Field>
          </div>
        </div>

        <div className="jn-section">
          <div className="jn-section-title">Setup &amp; Analysis</div>
          <div className="jn-grid">
            <Field label="Strategy">
              <input type="text" value={f.strategy} onChange={set('strategy')} placeholder="e.g. ORB, Breakout, Swing" maxLength={128} />
            </Field>
            <Field label="Market Condition">
              <Select value={f.marketCondition} onChange={set('marketCondition')} placeholder="Select condition" options={options.conditions} />
            </Field>
            <Field label="Emotional State">
              <Select value={f.emotionalState} onChange={set('emotionalState')} placeholder="Select state" options={options.emotions} />
            </Field>
          </div>

          <div className="jn-field mt-8">
            <label>Indicators Used</label>
            <div className="jn-checkgrid">
              {options.allIndicators.map((ind) => (
                <label key={ind} className="jn-check">
                  <input type="checkbox" checked={indicators.includes(ind)} onChange={() => toggle(ind)} />
                  <span>{ind}</span>
                </label>
              ))}
            </div>
          </div>

          <div className="jn-field mt-8">
            <label>Reason for Entry</label>
            <textarea rows={3} maxLength={1000} value={f.reasonForEntry} onChange={set('reasonForEntry')}
              placeholder="Why did you enter this trade? What was your setup?" />
          </div>
        </div>

        <div className="jn-section">
          <div className="jn-section-title">Post-Trade Review</div>
          <div className="jn-field">
            <label>Notes / Learnings</label>
            <textarea rows={4} maxLength={2000} value={f.notes} onChange={set('notes')}
              placeholder="What did you do well? What would you do differently? Key learnings?" />
          </div>
        </div>

        <div className="jn-actions">
          <button type="submit" className="jn-btn jn-btn-primary" disabled={busy}>
            {busy ? 'Saving…' : editing ? 'Update Trade' : 'Save Trade'}
          </button>
          <Link to={trade ? `/journal/${trade.id}` : '/journal'} className="jn-btn jn-btn-ghost">Cancel</Link>
        </div>
      </form>
    </>
  )
}

function Field({ label, children }: { label: string; children: ReactNode }) {
  return (
    <div className="jn-field">
      <label>{label}</label>
      {children}
    </div>
  )
}

function Select({
  value,
  onChange,
  placeholder,
  options,
  required
}: {
  value: string
  onChange: (e: { target: { value: string } }) => void
  placeholder: string
  options: string[]
  required?: boolean
}) {
  return (
    <select value={value} onChange={onChange} required={required}>
      <option value="">{placeholder}</option>
      {options.map((o) => (
        <option key={o} value={o}>{o}</option>
      ))}
    </select>
  )
}

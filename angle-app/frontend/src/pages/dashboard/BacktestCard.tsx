import { FormEvent, useState } from 'react'
import { DashboardSummary, saveBacktest, setBacktestEnabled } from '../../api/dashboard'
import { backendUrl } from '../../lib/backend'
import { ActionButton } from '../../components/actions'
import { I, Metric, ServiceCard, Svg } from './parts'

type Bt = DashboardSummary['backtestCard']

/**
 * Backtest card: view mode (Run / ⚙️ / ON-OFF) and edit mode (look-back form).
 * Port of fragments backtestCard + backtestCardEdit.
 */
export default function BacktestCard({ bt }: { bt: Bt }) {
  const [editing, setEditing] = useState(false)

  if (editing && bt.enabled) return <BacktestEdit bt={bt} onClose={() => setEditing(false)} />

  return (
    <ServiceCard
      name="Backtest"
      color="green"
      icon={I.backtest}
      className={bt.enabled ? undefined : 'bt-card-off'}
      badge={bt.enabled ? 'ok' : 'off'}
      badgeText={bt.enabled ? 'Ready' : 'Disabled'}
      actions={
        <>
          {bt.enabled ? (
            // /admin/backtest is still a Thymeleaf page → full navigation.
            <a className="card-btn primary" href={backendUrl(`/admin/backtest?daysBack=${bt.defaultDays}`)}>
              ▶️ Run
            </a>
          ) : (
            <span className="card-btn neutral" style={{ cursor: 'not-allowed', opacity: 0.6 }}>
              ▶️ Run (disabled)
            </span>
          )}
          {bt.enabled && (
            <button
              type="button"
              className="card-btn neutral"
              style={{ flex: '0 0 auto', padding: '5px 10px' }}
              onClick={() => setEditing(true)}
              title="Edit look-back range and default days"
            >
              ⚙️
            </button>
          )}
          <ActionButton
            run={() => setBacktestEnabled(!bt.enabled)}
            variant={bt.enabled ? 'success' : 'danger'}
            style={{ flex: '0 0 auto', minWidth: 56 }}
            title={bt.enabled ? 'Click to disable' : 'Click to enable'}
          >
            {bt.enabled ? 'ON' : 'OFF'}
          </ActionButton>
        </>
      }
    >
      <Metric k="Pipeline" v="Consensus + trail" tone="good" />
      <Metric k="Look-back" v={`${bt.lookBackMin}–${bt.lookBackMax} days`} />
      <Metric k="Default" v={`${bt.defaultDays} days`} />
    </ServiceCard>
  )
}

function BacktestEdit({ bt, onClose }: { bt: Bt; onClose: () => void }) {
  const [form, setForm] = useState({ lookBackMin: bt.lookBackMin, lookBackMax: bt.lookBackMax, defaultDays: bt.defaultDays })

  // The Save button is an ActionButton (toast + refresh); Enter in a field clicks it.
  const onSubmit = (e: FormEvent) => {
    e.preventDefault()
    ;(e.currentTarget.querySelector('[data-save] button') as HTMLButtonElement | null)?.click()
  }

  const field = (key: keyof typeof form, label: string) => (
    <label className="bt-edit-row">
      <span className="k">{label}</span>
      <input
        type="number"
        min={1}
        max={3650}
        value={form[key]}
        onChange={(e) => setForm({ ...form, [key]: Number(e.target.value) })}
      />
    </label>
  )

  return (
    <div className="lm-svc c-green">
      <div className="lm-svc-top">
        <div className="lm-svc-icon">
          <Svg markup={I.bias} />
        </div>
        <div className="lm-svc-name">Backtest — Edit</div>
        <span className="lm-svc-badge warn">
          <span className="dot" />
          Editing
        </span>
      </div>
      <form className="lm-svc-metrics" style={{ display: 'grid', gap: 8 }} onSubmit={onSubmit}>
        {field('lookBackMin', 'Look-back min (days)')}
        {field('lookBackMax', 'Look-back max (days)')}
        {field('defaultDays', 'Default days')}
        <div className="card-actions" style={{ marginTop: 4 }}>
          <span data-save style={{ display: 'contents' }}>
            <ActionButton
              variant="success"
              run={async () => {
                const msg = await saveBacktest(form)
                onClose()
                return msg
              }}
            >
              💾 Save
            </ActionButton>
          </span>
          <button type="button" className="card-btn neutral" onClick={onClose}>
            Cancel
          </button>
        </div>
      </form>
    </div>
  )
}

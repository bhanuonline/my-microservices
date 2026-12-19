import { FormEvent, useEffect, useRef, useState } from 'react'
import { Link } from 'react-router-dom'
import {
  AdminInstrument,
  createInstrument,
  deleteInstrument,
  getAdminInstruments,
  InstrumentInput,
  runSingleJob,
  seedFoInstruments,
  toggleInstrument,
  updateInstrument
} from '../../api/admin'
import { InstrumentHit, searchInstruments } from '../../api/live'
import { ActionButton, ActionProvider } from '../../components/actions'
import PageState from '../../components/PageState'
import { apiErrorText } from '../../components/useSubmit'
import { useApi } from '../../hooks/useApi'
import './admin-instruments.css'

/** React port of templates/admin/instruments.html. */

const EXCHANGES = ['NSE', 'BSE', 'NFO', 'MCX', 'CDS']
const INTERVALS: [string, string][] = [['ONE_MINUTE', '1M'], ['FIVE_MINUTE', '5M'], ['FIFTEEN_MINUTE', '15M'], ['THIRTY_MINUTE', '30M'], ['ONE_HOUR', '1H'], ['ONE_DAY', '1D']]
const BLANK: InstrumentInput = { symbol: '', broker: 'ANGEL', exchange: 'NSE', symbolToken: '', intervalType: 'FIVE_MINUTE', priority: 100, notes: '', enabled: true }

const Icon = ({ d }: { d: string }) => (
  <svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" dangerouslySetInnerHTML={{ __html: d }} />
)
const EDIT = '<path d="M11 4H4v16h16v-7"/><path d="M18.5 2.5a2.121 2.121 0 1 1 3 3L12 15l-4 1 1-4 9.5-9.5z"/>'
const BACKFILL = '<polyline points="23 4 23 10 17 10"/><path d="M20.49 15a9 9 0 1 1-2.12-9.36L23 10"/>'
const TRASH = '<polyline points="3 6 5 6 21 6"/><path d="M19 6l-2 14a2 2 0 0 1-2 2H9a2 2 0 0 1-2-2L5 6"/><path d="M10 11v6M14 11v6"/>'

export default function InstrumentsPage() {
  const { data, error, reload } = useApi(getAdminInstruments)
  const [editing, setEditing] = useState<AdminInstrument | 'new' | null>(null)

  return (
    <div className="ins-page">
      <ActionProvider onDone={reload}>
        <div className="head">
          <div>
            <h1>Instruments Management</h1>
            <p>Add, remove, or toggle instruments tracked by the bias engine.</p>
          </div>
          <div style={{ display: 'flex', gap: 10 }}>
            <Link className="btn ghost" to="/dashboard">← Dashboard</Link>
            <ActionButton variant="plain" className="btn ghost"
              confirm={'Seed the top 50 NSE F&O stocks?\n\nThis looks up each stock in the Angel scrip master and adds any that are not already in the DB.\n\nExisting instruments are NOT changed.'}
              run={async () => {
                const d = await seedFoInstruments()
                return `Seeded: ${d.addedCount} added, ${d.skippedCount} already in DB, ${d.notFoundCount} not found` +
                  (d.notFound?.length ? ` (${d.notFound.join(', ')})` : '')
              }}>
              🌱 Seed 50 F&amp;O Stocks
            </ActionButton>
            <button type="button" className="btn primary" onClick={() => setEditing('new')}>+ Add Instrument</button>
          </div>
        </div>

        <PageState data={data} error={error} reload={reload} what="instruments">
          {(list) => (
            <div className="card">
              <table>
                <thead>
                  <tr>
                    <th style={{ width: 40 }}>#</th><th>Symbol</th><th>Broker</th><th>Exchange</th><th>Token</th><th>Interval</th><th>Priority</th><th>Enabled</th>
                    <th style={{ textAlign: 'right' }}>Actions</th>
                  </tr>
                </thead>
                <tbody>
                  {list.map((i, n) => <Row key={i.id} i={i} n={n + 1} onEdit={() => setEditing(i)} onReload={reload} />)}
                  {!list.length && <tr><td colSpan={9} className="empty">No instruments yet. Click <b>+ Add Instrument</b> to create one.</td></tr>}
                </tbody>
              </table>
            </div>
          )}
        </PageState>

        {editing && (
          <EditModal row={editing === 'new' ? null : editing} onClose={() => setEditing(null)} onSaved={() => { setEditing(null); reload() }} />
        )}
      </ActionProvider>
    </div>
  )
}

function Row({ i, n, onEdit, onReload }: { i: AdminInstrument; n: number; onEdit: () => void; onReload: () => void }) {
  // Optimistic switch; reverts if the PUT fails.
  const [on, setOn] = useState(i.enabled)
  const [err, setErr] = useState<string | null>(null)
  useEffect(() => setOn(i.enabled), [i.enabled])
  const flip = async (next: boolean) => {
    setOn(next)
    setErr(null)
    try {
      await toggleInstrument(i.id, next)
      onReload()
    } catch (e) {
      setOn(!next)
      setErr(apiErrorText(e))
    }
  }
  return (
    <tr>
      <td className="mono">{n}</td>
      <td>
        <div className="sym-cell">
          <div className="sym-badge">{i.symbol.slice(0, 2).toUpperCase()}</div>
          <div>
            <div style={{ fontWeight: 600 }}>{i.symbol}</div>
            {i.notes && <div className="mono">{i.notes}</div>}
          </div>
        </div>
      </td>
      <td>{i.broker}</td>
      <td>{i.exchange}</td>
      <td className="mono">{i.symbolToken}</td>
      <td className="mono">{i.intervalType}</td>
      <td className="mono">{i.priority}</td>
      <td>
        <label className="switch" title={err ?? undefined}>
          <input type="checkbox" checked={on} onChange={(e) => flip(e.target.checked)} />
          <span className="switch-slider" />
        </label>
      </td>
      <td>
        <div className="row-actions" style={{ justifyContent: 'flex-end' }}>
          <button type="button" className="icon-btn" title="Edit" onClick={onEdit}><Icon d={EDIT} /></button>
          <ActionButton variant="plain" className="icon-btn" title="Backfill candles" style={{ color: 'var(--primary)' }}
            confirm={`Backfill candle history for "${i.symbol}"?\nThis fetches the last 730 days of daily candles and 30 days of intraday candles from Angel One.`}
            run={async () => `Backfill started for ${i.symbol} (run #${await runSingleJob(i.symbolToken)}) — progress on Candle Jobs`}>
            <Icon d={BACKFILL} />
          </ActionButton>
          <ActionButton variant="plain" className="icon-btn del" title="Delete" confirm={`Delete "${i.symbol}"?`} run={() => deleteInstrument(i.id)}>
            <Icon d={TRASH} />
          </ActionButton>
        </div>
      </td>
    </tr>
  )
}

function EditModal({ row, onClose, onSaved }: { row: AdminInstrument | null; onClose: () => void; onSaved: () => void }) {
  const [f, setF] = useState<InstrumentInput>(
    row
      ? { symbol: row.symbol, broker: row.broker, exchange: row.exchange, symbolToken: row.symbolToken, intervalType: row.intervalType, priority: row.priority, notes: row.notes ?? '', enabled: row.enabled }
      : BLANK
  )
  const [hits, setHits] = useState<InstrumentHit[]>([])
  const [err, setErr] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const timer = useRef<number>()

  useEffect(() => {
    const esc = (e: KeyboardEvent) => e.key === 'Escape' && onClose()
    document.addEventListener('keydown', esc)
    return () => document.removeEventListener('keydown', esc)
  }, [onClose])

  const onToken = (v: string) => {
    setF((x) => ({ ...x, symbolToken: v }))
    window.clearTimeout(timer.current)
    if (v.length < 2) return setHits([])
    timer.current = window.setTimeout(() => searchInstruments(v).then(setHits).catch(() => setHits([])), 250)
  }
  const pick = (h: InstrumentHit) => {
    setF((x) => ({
      ...x,
      symbolToken: h.token,
      symbol: x.symbol || h.symbol,
      exchange: EXCHANGES.includes(h.exchange) ? h.exchange : x.exchange
    }))
    setHits([])
  }

  const save = async (e: FormEvent) => {
    e.preventDefault()
    setBusy(true)
    setErr(null)
    // Edit keeps the current enabled state (the classic form re-enabled it), and
    // sends "" for empty notes so they can be cleared.
    const body: InstrumentInput = { ...f, symbol: f.symbol.trim(), symbolToken: f.symbolToken.trim(), notes: (f.notes ?? '').trim(), priority: Number(f.priority) || 100 }
    try {
      if (row) await updateInstrument(row.id, body)
      else await createInstrument(body)
      onSaved()
    } catch (ex) {
      setErr(apiErrorText(ex))
      setBusy(false)
    }
  }

  return (
    <div className="modal-backdrop open" onClick={(e) => e.target === e.currentTarget && onClose()}>
      <div className="modal">
        <h2>{row ? 'Edit Instrument' : 'Add Instrument'}</h2>
        <form onSubmit={save}>
          <div className="field">
            <label>Symbol name</label>
            <input required placeholder="Nifty 50" autoFocus value={f.symbol} onChange={(e) => setF({ ...f, symbol: e.target.value })} />
          </div>
          <div className="field">
            <label>Symbol token (type to search)</label>
            <input required autoComplete="off" placeholder="99926000 or NIFTY" value={f.symbolToken} onChange={(e) => onToken(e.target.value)}
              onBlur={() => window.setTimeout(() => setHits([]), 200)} />
            <div className={`autocomplete${hits.length ? ' open' : ''}`}>
              {hits.map((h) => (
                <div key={h.token} className="ac-item" onMouseDown={() => pick(h)}>
                  <div>
                    <div className="ac-sym">{h.symbol || '—'}</div>
                    <div className="ac-name">{h.name || ''} {h.exchange ? `· ${h.exchange}` : ''}</div>
                  </div>
                  <div className="ac-token">{h.token}</div>
                </div>
              ))}
            </div>
          </div>
          <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr 1fr', gap: 12 }}>
            <div className="field">
              <label>Broker</label>
              <select value={f.broker} onChange={(e) => setF({ ...f, broker: e.target.value })}>
                {['ANGEL', 'UPSTOX', 'KITE'].map((b) => <option key={b}>{b}</option>)}
              </select>
            </div>
            <div className="field">
              <label>Exchange</label>
              <select value={f.exchange} onChange={(e) => setF({ ...f, exchange: e.target.value })}>
                {EXCHANGES.map((x) => <option key={x}>{x}</option>)}
              </select>
            </div>
            <div className="field">
              <label>Interval</label>
              <select value={f.intervalType} onChange={(e) => setF({ ...f, intervalType: e.target.value })}>
                {INTERVALS.map(([v, l]) => <option key={v} value={v}>{l}</option>)}
              </select>
            </div>
          </div>
          <div style={{ display: 'grid', gridTemplateColumns: '1fr 2fr', gap: 12 }}>
            <div className="field">
              <label>Priority (lower = higher)</label>
              <input type="number" min={1} max={9999} value={f.priority} onChange={(e) => setF({ ...f, priority: Number(e.target.value) })} />
            </div>
            <div className="field">
              <label>Notes (optional)</label>
              <input placeholder="e.g. Front-month · rolls Sep 24" value={f.notes ?? ''} onChange={(e) => setF({ ...f, notes: e.target.value })} />
            </div>
          </div>
          {err && <div style={{ color: 'var(--bad)', fontSize: 13, marginTop: 8 }}>{err}</div>}
          <div className="actions">
            <button type="button" className="btn ghost" onClick={onClose}>Cancel</button>
            <button type="submit" className="btn primary" disabled={busy}>Save</button>
          </div>
        </form>
      </div>
    </div>
  )
}

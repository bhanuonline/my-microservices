import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { CacheStats, clearCache, clearCacheSymbol, getCacheStats, refreshCache } from '../../api/admin'
import { ActionButton, ActionProvider } from '../../components/actions'
import PageState from '../../components/PageState'
import Pager from '../../components/Pager'
import { useApi } from '../../hooks/useApi'
import './indicator-cache.css'

/** React port of templates/admin/indicator-cache.html. */

const INTERVALS = ['ONE_DAY', 'ONE_HOUR', 'THIRTY_MINUTE', 'FIFTEEN_MINUTE', 'FIVE_MINUTE', 'ONE_MINUTE']
const PAGE_SIZES: [number, string][] = [[5, '5 / page'], [10, '10 / page'], [25, '25 / page'], [9999, 'All']]

function relative(ms: number): { text: string; color: string } {
  if (ms <= 0) return { text: 'Expired', color: '#b91c1c' }
  if (ms < 60_000) return { text: `${Math.ceil(ms / 1000)}s`, color: '#b91c1c' }
  if (ms < 3_600_000) return { text: `${Math.ceil(ms / 60_000)}m`, color: '#d97706' }
  if (ms < 86_400_000) return { text: `${Math.floor(ms / 3_600_000)}h ${Math.ceil((ms % 3_600_000) / 60_000)}m`, color: '#1a7f4b' }
  return { text: `${Math.ceil(ms / 86_400_000)}d`, color: '#1a7f4b' }
}
const istDateTime = (iso: string) =>
  new Date(iso).toLocaleString('en-IN', { day: '2-digit', month: 'short', year: 'numeric', hour: '2-digit', minute: '2-digit', timeZone: 'Asia/Kolkata', hour12: false })
/** key = type|symbol|interval|days|date → symbol */
const keySymbol = (key: string) => key.split('|')[1] ?? key

export default function IndicatorCachePage() {
  const { data, error, reload } = useApi(getCacheStats)
  return (
    <div className="ic-page">
      <ActionProvider onDone={reload}>
        <PageState data={data} error={error} reload={reload} what="the indicator cache">
          {(d) => <Cache d={d} reload={reload} />}
        </PageState>
      </ActionProvider>
    </div>
  )
}

function Cache({ d, reload }: { d: CacheStats; reload: () => void }) {
  const [rf, setRf] = useState({ symbol: 'RELIANCE-EQ', interval: 'ONE_DAY', days: '300', date: '' })
  const [clearSym, setClearSym] = useState('')
  const [q, setQ] = useState('')
  const [pageSize, setPageSize] = useState(10)
  const [page, setPage] = useState(1)
  const [now, setNow] = useState(Date.now())

  useEffect(() => {
    const iv = window.setInterval(() => setNow(Date.now()), 1000) // live countdown
    return () => window.clearInterval(iv)
  }, [])

  const entries = Object.entries(d.keys).filter(([k]) => !q || k.toLowerCase().includes(q.toLowerCase()))
  const pages = Math.max(1, Math.ceil(entries.length / pageSize))
  const cur = Math.min(page, pages)
  const start = (cur - 1) * pageSize
  const shown = entries.slice(start, start + pageSize)
  const pill = (on: boolean, yes: string, no: string) => <span className={`pill ${on ? 'on' : 'off'}`}>{on ? yes : no}</span>

  return (
    <>
      <h1>Indicator Cache</h1>
      <p className="sub">
        Computed RSI / ADX / MACD values cached in memory. Status: {pill(d.enabled, 'ENABLED', 'DISABLED')} &nbsp;TTL: <b>{d.ttl}</b>
      </p>

      <div className="toolbar">
        <ActionButton variant="plain" className="danger" confirm="Clear all indicator cache entries?"
          run={async () => `Cache cleared (${await clearCache()} entries)`}>
          🗑 Clear All Entries
        </ActionButton>
        <button type="button" onClick={reload}>↻ Refresh</button>
        <Link to="/dashboard" style={{ marginLeft: 'auto' }}>← Dashboard</Link>
      </div>

      <div className="stats">
        <div className="stat"><div className="lbl">Cached Entries</div><div className="val">{d.size}</div></div>
        <div className="stat"><div className="lbl">TTL</div><div className="val" style={{ fontSize: 16 }}>{d.ttl}</div></div>
        <div className="stat"><div className="lbl">Cache Enabled</div><div className="val" style={{ fontSize: 16 }}>{pill(d.enabled, 'YES', 'NO')}</div></div>
      </div>

      <div className="section">
        <h2>Force Refresh</h2>
        <div className="refresh-form">
          <div>
            <label>Symbol</label>
            <input type="text" value={rf.symbol} onChange={(e) => setRf({ ...rf, symbol: e.target.value })} style={{ width: 140 }} />
          </div>
          <div>
            <label>Interval</label>
            <select value={rf.interval} onChange={(e) => setRf({ ...rf, interval: e.target.value })}>
              {INTERVALS.map((i) => <option key={i}>{i}</option>)}
            </select>
          </div>
          <div>
            <label>Days</label>
            <input type="number" value={rf.days} onChange={(e) => setRf({ ...rf, days: e.target.value })} style={{ width: 80 }} />
          </div>
          <div>
            <label>Date (optional — for day breakdown)</label>
            <input type="date" value={rf.date} onChange={(e) => setRf({ ...rf, date: e.target.value })} style={{ width: 160 }} />
          </div>
          <ActionButton variant="plain" run={async () => {
            if (!rf.symbol.trim()) throw new Error('Enter a symbol')
            const r = await refreshCache(rf.symbol.trim(), rf.interval, rf.days, rf.date)
            return `Refreshed — ${r.candleCount ? `${r.candleCount} candles` : `${r.rows} rows`}, TTL ${r.ttl}`
          }}>↻ Refresh</ActionButton>
        </div>
        <div>
          <label style={{ fontSize: 12, fontWeight: 600, color: 'var(--faint)' }}>Clear by symbol</label>
          <div style={{ display: 'flex', gap: 8, marginTop: 4 }}>
            <input type="text" placeholder="RELIANCE-EQ" value={clearSym} onChange={(e) => setClearSym(e.target.value)}
              style={{ padding: '6px 10px', borderRadius: 7, border: '1px solid var(--border)', background: 'var(--surface)', color: 'var(--ink)', fontSize: 13, width: 160 }} />
            <ActionButton variant="plain" run={async () => {
              const s = clearSym.trim()
              if (!s) throw new Error('Enter a symbol')
              return `Cleared ${await clearCacheSymbol(s)} entries for ${s}`
            }}>Clear Symbol</ActionButton>
          </div>
        </div>
      </div>

      <div className="section">
        <div style={{ display: 'flex', alignItems: 'center', gap: 12, marginBottom: 12, flexWrap: 'wrap' }}>
          <h2 style={{ margin: 0 }}>
            Live Cache Entries <span style={{ fontWeight: 400, color: 'var(--faint)', fontSize: 13 }}>({d.size} entries)</span>
          </h2>
          <input type="text" placeholder="Search by symbol or key…" value={q} onChange={(e) => { setQ(e.target.value); setPage(1) }}
            style={{ marginLeft: 'auto', padding: '6px 12px', borderRadius: 7, border: '1px solid var(--border)', background: 'var(--surface)', color: 'var(--ink)', fontSize: 13, width: 240 }} />
          <select value={pageSize} onChange={(e) => { setPageSize(Number(e.target.value)); setPage(1) }}
            style={{ padding: '6px 10px', borderRadius: 7, border: '1px solid var(--border)', background: 'var(--surface)', color: 'var(--ink)', fontSize: 13 }}>
            {PAGE_SIZES.map(([v, l]) => <option key={v} value={v}>{l}</option>)}
          </select>
        </div>

        {Object.keys(d.keys).length === 0 ? (
          <div className="empty">Cache is empty — entries appear here after the first indicator request.</div>
        ) : (
          <>
            <table>
              <thead>
                <tr><th>#</th><th>Cache Key</th><th>Expires At (IST)</th><th>Remaining</th><th>Action</th></tr>
              </thead>
              <tbody>
                {shown.map(([key, exp], i) => {
                  const r = relative(new Date(exp).getTime() - now)
                  const sym = keySymbol(key)
                  return (
                    <tr key={key}>
                      <td className="row-num">{start + i + 1}</td>
                      <td>{key}</td>
                      <td>{istDateTime(exp)}</td>
                      <td><span style={{ fontWeight: 700, color: r.color }}>{r.text}</span></td>
                      <td>
                        <ActionButton variant="plain" style={{ padding: '3px 10px', fontSize: 11 }}
                          run={async () => `Cleared ${await clearCacheSymbol(sym)} entries for ${sym}`}>Delete</ActionButton>
                      </td>
                    </tr>
                  )
                })}
              </tbody>
            </table>
            <Pager page={cur} pages={pages} onPage={setPage} />
            <div style={{ fontSize: 12, color: 'var(--faint)', marginTop: 6 }}>
              {entries.length === 0 ? 'No entries match' : `Showing ${start + 1}–${Math.min(start + pageSize, entries.length)} of ${entries.length} entries`}
            </div>
          </>
        )}
      </div>
    </>
  )
}

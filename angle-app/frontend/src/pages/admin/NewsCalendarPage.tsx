import { ReactNode } from 'react'
import { Link } from 'react-router-dom'
import { enableNews, getNewsOverview, NewsEventRow, NewsOverview, reloadNews, setNewsSeverity } from '../../api/admin'
import { ActionButton, ActionProvider } from '../../components/actions'
import PageState from '../../components/PageState'
import { useApi } from '../../hooks/useApi'
import './admin-news.css'

/** React port of templates/admin/news.html — the news blackout calendar. */

const when = (dt: string) => dt.replace('T', ' ').slice(0, 16)

export default function NewsCalendarPage() {
  const { data, error, reload } = useApi(getNewsOverview)
  return (
    <div className="an-news-page">
      <ActionProvider onDone={reload}>
        <PageState data={data} error={error} reload={reload} what="the news calendar">
          {(d) => <News d={d} />}
        </PageState>
      </ActionProvider>
    </div>
  )
}

function News({ d }: { d: NewsOverview }) {
  const s = d.snapshot
  return (
    <>
      <h1>News Blackout Calendar</h1>
      <p className="sub">
        Signals are skipped when a scheduled event's window is active. Master:{' '}
        <span className={`status-pill ${d.enabled ? 'on' : 'off'}`}>{d.enabled ? 'ENABLED' : 'DISABLED'}</span> · Block severity: <b>{d.severity}</b> ·
        Defaults: <b>{d.defaultBefore} / {d.defaultAfter}</b> min
      </p>

      <div className="toolbar">
        <ActionButton variant="plain" run={reloadNews}>🔄 Reload YAML</ActionButton>
        {d.enabled ? (
          <ActionButton variant="plain" className="btn ghost" run={() => enableNews(false)} confirm="Disable the news blackout? Signals will fire during events.">
            Disable
          </ActionButton>
        ) : (
          <ActionButton variant="plain" className="btn ghost" run={() => enableNews(true)}>Enable</ActionButton>
        )}
        <span style={{ display: 'inline-flex', gap: 4, alignItems: 'center', fontSize: 12 }}>
          Block from:
          {['LOW', 'MEDIUM', 'HIGH'].map((v) => (
            <ActionButton key={v} variant="plain" className={`btn ghost${d.severity === v ? ' active' : ''}`}
              style={d.severity === v ? { fontWeight: 800, borderColor: 'var(--ink)' } : undefined} run={() => setNewsSeverity(v)}>
              {v}
            </ActionButton>
          ))}
        </span>
        <Link className="btn ghost" to="/dashboard">← Dashboard</Link>
      </div>

      <div className="stats">
        <div className="stat"><div className="lbl">Total events</div><div className="val">{s.totalEvents}</div></div>
        <div className="stat"><div className="lbl">Active now</div><div className="val" style={{ color: 'var(--hi)' }}>{s.activeNow}</div></div>
        <div className="stat"><div className="lbl">Upcoming (7d)</div><div className="val">{s.upcoming7d}</div></div>
        <div className="stat"><div className="lbl">Loaded from</div><div className="val" style={{ fontSize: 11 }}>{s.loadedFrom}</div></div>
        <div className="stat"><div className="lbl">Load error</div><div className="val" style={{ fontSize: 11 }}>{s.error ?? '—'}</div></div>
      </div>

      <div className="section">
        <h2>⚠️ Active now <span className="count">({d.active.length})</span></h2>
        {!d.active.length && <div className="empty">No events currently blocking signals.</div>}
        {d.active.map((e, i) => (
          <div key={i} className="active-banner">
            <div>🔴 {e.name} · {e.severity}</div>
            <div style={{ fontWeight: 400, color: 'var(--ink)', fontSize: 12.5, marginTop: 4 }}>
              Window: {e.windowBefore} min before / {e.windowAfter} min after · at {when(e.dateTime)}
            </div>
          </div>
        ))}
      </div>

      <EventSection title="📅 Upcoming (next 7 days)" events={d.upcoming} empty="No events scheduled in the next 7 days." />
      <EventSection title="📜 All events in calendar" events={d.all} empty={<>Calendar is empty. Add events to <code>news-calendar.yml</code>.</>} />
    </>
  )
}

function EventSection({ title, events, empty }: { title: string; events: NewsEventRow[]; empty: ReactNode }) {
  return (
    <div className="section">
      <h2>{title} <span className="count">({events.length})</span></h2>
      {!events.length && <div className="empty">{empty}</div>}
      {events.map((e, i) => (
        <div key={i} className={`card ${e.severity}`}>
          <div><span className={`sev ${e.severity}`}>{e.severity}</span></div>
          <div>
            <div className="name">{e.name}</div>
            <div className="meta">
              <code>{when(e.dateTime)}</code> · window <b>{e.windowBefore}</b>/<b>{e.windowAfter}</b> min
              {e.affectedSymbols.length ? ` · symbols: ${e.affectedSymbols.join(',')}` : <span style={{ color: 'var(--faint)' }}> · all symbols</span>}
            </div>
          </div>
          <div />
        </div>
      ))}
    </div>
  )
}

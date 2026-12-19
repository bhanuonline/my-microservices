import { ReactNode } from 'react'
import { Link } from 'react-router-dom'
import { enableNews, getPipeline, pipelinePost, PipelineOverview, reloadNews } from '../../api/admin'
import { ActionButton, ActionProvider } from '../../components/actions'
import PageState from '../../components/PageState'
import { useApi } from '../../hooks/useApi'
import './admin-pipeline.css'

/** React port of templates/admin/pipeline.html — the 4 signal gates. Refreshes every 30 s. */

const pct = (n: number, of: number) => (of > 0 ? `${Math.round((n * 100) / of)}%` : '—')

export default function PipelinePage() {
  const { data, error, reload } = useApi(getPipeline, { pollMs: 30000 })
  return (
    <div className="pl-page">
      <ActionProvider onDone={reload}>
        <div className="refresh">Auto-refresh · 30s</div>
        <PageState data={data} error={error} reload={reload} what="the pipeline">
          {(d) => <Pipeline d={d} />}
        </PageState>
      </ActionProvider>
    </div>
  )
}

/** Enable/Disable pair + optional mode buttons, all hitting /api/<gate>/... */
function GateActions({ gate, enabled, modes, json }: { gate: string; enabled: boolean; modes?: { cur: string; values: string[]; label?: (v: string) => string }; json?: boolean }) {
  return (
    <div className="actions">
      <ActionButton variant="plain" className="btn enable" run={() => pipelinePost(`/${gate}/enable`, { on: true }, `${gate} enabled`)}
        style={enabled ? { opacity: 0.6 } : undefined}>Enable</ActionButton>
      <ActionButton variant="plain" className="btn disable" run={() => pipelinePost(`/${gate}/enable`, { on: false }, `${gate} disabled`)}
        confirm={`Disable the ${gate} gate? Signals will bypass it.`} style={!enabled ? { opacity: 0.6 } : undefined}>Disable</ActionButton>
      {modes?.values.map((v) => (
        <ActionButton key={v} variant="plain" className="btn ghost" style={modes.cur === v ? { fontWeight: 800, borderColor: 'var(--ink)' } : undefined}
          run={() => pipelinePost(`/${gate}/mode`, { value: v }, `${gate} mode → ${v}`)}>
          {modes.label ? modes.label(v) : v}
        </ActionButton>
      ))}
      {json && <a className="btn ghost" href={`/api/${gate}/status`} target="_blank" rel="noreferrer">JSON</a>}
    </div>
  )
}

function Card({ title, on, lead, children }: { title: string; on: boolean; lead: string; children: ReactNode }) {
  return (
    <div className="card">
      <h2>{title} <span className={`pill ${on ? 'on' : 'off'}`}>{on ? 'ENABLED' : 'DISABLED'}</span></h2>
      <p className="lead">{lead}</p>
      {children}
    </div>
  )
}

const Check = ({ on }: { on: boolean }) => <span className={`check ${on ? 'ok' : 'bad'}`}>{on ? '✅' : '⏸️'}</span>

function Pipeline({ d }: { d: PipelineOverview }) {
  const { regime: r, mtf, trailing: t, news: n, stats: s } = d
  return (
    <>
      <h1>Signal Pipeline Dashboard</h1>
      <p className="sub">
        Every signal must pass 4 gates before it saves. Toggle any gate off to bypass it. <strong>Open signals: {d.openCount}</strong> ·{' '}
        <span>Active trails: {d.activeTrails}</span>
      </p>

      {d.activeNews.map((e, i) => (
        <div key={i} className="warn-strip">
          <div className="title">⚠️ NEWS BLACKOUT ACTIVE — {e.name}</div>
          <div className="body">Severity: {e.severity} · scheduled at {e.dateTime.replace('T', ' ').slice(0, 16)}</div>
        </div>
      ))}

      <div className="grid">
        <Card title="🎯 Regime Detector" on={r.masterEnabled} lead="Time-of-day + India VIX + ADX trend regime gates.">
          <dl className="kv">
            <dt>Time gate</dt><dd><Check on={r.timeEnabled} /> Windows: {r.allowedWindows.join(', ')}</dd>
            <dt>Now (IST)</dt><dd>{r.nowIST}</dd>
            <dt>VIX gate</dt><dd><Check on={r.vixEnabled} /> current: {r.currentVix ?? '—'} / max: {r.vixMaxAllowed}</dd>
            <dt>ADX gate</dt><dd><Check on={r.adxEnabled} /> allowed: {r.allowedRegimes.join(', ')}</dd>
          </dl>
          <GateActions gate="regime" enabled={r.masterEnabled} json />
        </Card>

        <Card title="📈 Multi-Timeframe" on={mtf.enabled} lead="Signal must be confirmed by higher-TF direction.">
          <dl className="kv">
            <dt>Method</dt><dd>{mtf.method}</dd>
            <dt>Agreement</dt><dd>{mtf.agreementMode}</dd>
            <dt>Higher TFs</dt><dd>{mtf.higherTimeframes.join(', ')}</dd>
            <dt>EMA periods</dt><dd>{mtf.emaFast}/{mtf.emaSlow}</dd>
          </dl>
          <GateActions gate="mtf" enabled={mtf.enabled} json
            modes={{ cur: mtf.agreementMode, values: ['ALL', 'MAJORITY', 'ANY'], label: (v) => (v === 'ALL' ? 'Mode: ALL' : v) }} />
        </Card>

        <Card title="🪜 Trailing Stops" on={t.enabled} lead="Ratchets stop tighter as price moves favorably.">
          <dl className="kv">
            <dt>Mode</dt><dd>{t.mode}</dd>
            <dt>Activation</dt><dd>{Math.round(t.activationPercent * 100)}% of range</dd>
            <dt>Trail (%)</dt><dd>{t.percentDistance}%</dd>
            <dt>Trail (fixed)</dt><dd>{t.fixedDistance} pts</dd>
            <dt>ATR × K</dt><dd>{t.atrMultiplier}</dd>
            <dt>Ladder</dt><dd>{t.milestoneLadder.join(', ')}</dd>
            <dt>Active now</dt><dd>{d.activeTrails} signals being trailed</dd>
          </dl>
          <GateActions gate="trailing" enabled={t.enabled} json modes={{ cur: t.mode, values: ['PERCENT', 'MILESTONE', 'ATR'] }} />
        </Card>

        <Card title="📅 News Blackout" on={d.newsEnabled} lead="Blocks signals during scheduled market events.">
          <dl className="kv">
            <dt>Severity</dt><dd>≥ {d.newsSeverity}</dd>
            <dt>Calendar</dt><dd>{n.totalEvents} events</dd>
            <dt>Active now</dt>
            <dd>{n.activeNow === 0 ? <span className="check ok">✅ 0 blocking</span> : <span className="check bad">❌ {n.activeNow} blocking</span>}</dd>
            <dt>Upcoming 7d</dt><dd>{n.upcoming7d}</dd>
            <dt>Source</dt><dd>{n.loadedFrom}</dd>
            {n.error && <><dt>Error</dt><dd style={{ color: 'var(--down)' }}>{n.error}</dd></>}
          </dl>
          <div className="actions">
            <ActionButton variant="plain" className="btn enable" run={() => enableNews(true)}>Enable</ActionButton>
            <ActionButton variant="plain" className="btn disable" confirm="Disable the news blackout? Signals will fire during events." run={() => enableNews(false)}>Disable</ActionButton>
            <ActionButton variant="plain" className="btn ghost" run={reloadNews}>🔄 Reload</ActionButton>
            <Link className="btn primary" to="/admin/news">Manage calendar →</Link>
          </div>
        </Card>
      </div>

      <div className="stats-wrap">
        <h3>Today ({s.day}) — gate activity</h3>
        <div className="stats">
          <div className="stat attempted"><div className="lbl">Attempted</div><div className="val">{s.attempted}</div><div className="pct">candles evaluated</div></div>
          {([['Regime', s.regimeBlocked], ['Dedupe', s.dedupeBlocked], ['MTF', s.mtfBlocked], ['News', s.newsBlocked]] as const).map(([l, v]) => (
            <div key={l} className="stat blocked"><div className="lbl">{l}</div><div className="val">{v}</div><div className="pct">{pct(v, s.attempted)}</div></div>
          ))}
          <div className="stat passed"><div className="lbl">✅ Passed</div><div className="val">{s.passed}</div><div className="pct">{pct(s.passed, s.attempted)}</div></div>
        </div>
      </div>

      <div className="footer-links">
        <Link to="/dashboard">← Dashboard</Link>
        <Link to="/signals">Signal Feed</Link>
        <Link to="/admin/news">News Calendar</Link>
        <Link to="/live/chart">Live Chart</Link>
      </div>
    </>
  )
}

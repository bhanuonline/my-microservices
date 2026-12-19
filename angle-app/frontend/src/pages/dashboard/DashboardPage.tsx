import {
  clearCache,
  DashboardSummary,
  finalizeReport,
  forceWarm,
  BiasModule,
  getDashboardSummary,
  REPORT_TODAY_URL,
  resetCircuit,
  setBiasEnabled,
  toggleBiasModule,
  warmCache
} from '../../api/dashboard'
import { useApi } from '../../hooks/useApi'
import { backendUrl } from '../../lib/backend'
import { ActionButton, ActionProvider } from '../../components/actions'
import BacktestCard from './BacktestCard'
import HealthSummary from './HealthSummary'
import LogLevelsCard from './LogLevelsCard'
import { I, Metric, ServiceCard, Svg, fmtDateTime, fmtTime, inr, num, onOff, toneOf } from './parts'
import './dashboard.css'

/**
 * React port of templates/dashboard/welcome.html (GET /api/dashboard/summary).
 *
 * Polls every 30 s, like the Thymeleaf page's <meta refresh>, but without
 * reloading the page. Card buttons call the JSON side of the same endpoints
 * HTMX uses (DashboardActionApiController, BiasToggleController,
 * BacktestCardAdminController, LogLevelController), then re-fetch.
 */
export default function DashboardPage() {
  const { data, loading, error, reload } = useApi(getDashboardSummary, { pollMs: 30_000 })

  if (loading && !data) return <div className="state-box">Loading dashboard…</div>
  if (error && !data) {
    return (
      <div className="state-box error">
        Couldn't load the dashboard: {error}
        <br />
        <button type="button" onClick={reload}>Try again</button>
      </div>
    )
  }
  if (!data) return null
  return (
    <ActionProvider onDone={reload}>
      <Dashboard d={data} onRefresh={reload} stale={!!error} />
    </ActionProvider>
  )
}

function Dashboard({ d, onRefresh, stale }: { d: DashboardSummary; onRefresh: () => void; stale: boolean }) {
  const { app, broker, cache, warmer, market, config, trading, db, alerts, biasSub, reports, paper } = d

  return (
    <div className="lm-content">
      <div className="lm-welcome-row">
        <div className="lm-welcome">
          <h1>
            Welcome, <span>{d.user}</span> <span className="wave">👋</span>
          </h1>
          <p>Here's what's happening with your system today.</p>
        </div>
        <div className="lm-time-card">
          <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="var(--lm-primary)" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round">
            <circle cx="12" cy="12" r="9" />
            <path d="M12 7v5l3 2" />
          </svg>
          <div>
            <div className="lbl">Last updated</div>
            <div className="val">{fmtDateTime(d.generatedAt)}</div>
          </div>
        </div>
      </div>

      <HealthSummary h={d.healthCounts} />

      <div className="lm-overview-h">
        <h2>
          System Overview
          {stale && <span style={{ marginLeft: 10, fontSize: 12, color: 'var(--lm-warn)' }}>· refresh failed, showing last data</span>}
        </h2>
        <a
          className="lm-refresh-btn"
          href={backendUrl('/dashboard?classic')}
          title="Open the Thymeleaf version (for side-by-side checks)"
          style={{ marginLeft: 'auto', marginRight: 8 }}
        >
          Classic view
        </a>
        <button type="button" className="lm-refresh-btn" onClick={onRefresh}>
          <svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
            <path d="M21 12a9 9 0 1 1-3-6.7" />
            <polyline points="21 3 21 9 15 9" />
          </svg>
          Refresh
        </button>
      </div>

      <div className="lm-svc-grid">
        <ServiceCard name="App Service" color="blue" icon={I.app} badge={app.healthy ? 'ok' : 'warn'} badgeText={app.healthy ? 'Healthy' : 'Warning'}>
          <Metric k="Uptime" v={app.uptime} />
          <Metric k="Heap used" v={`${app.heapUsedMB} MB`} />
          <Metric k="Heap max" v={`${app.heapMaxMB} MB`} />
        </ServiceCard>

        <ServiceCard name="Broker Service" color="green" icon={I.broker} badge={broker.angelEnabled ? 'ok' : 'bad'} badgeText={broker.angelEnabled ? 'Connected' : 'Down'}>
          <Metric k="Angel" v={onOff(broker.angelEnabled, 'enabled', 'off')} tone={toneOf(broker.angelEnabled)} />
          <Metric k="Client code" v={broker.clientCode ?? '—'} />
          <Metric k="Upstox / Kite" v={`${onOff(broker.upstoxEnabled, 'on', 'off')} / ${onOff(broker.kiteEnabled, 'on', 'off')}`} tone="off" />
        </ServiceCard>

        <ServiceCard
          name="Cache Service"
          color="orange"
          icon={I.cache}
          badge="ok"
          badgeText="Active"
          actions={
            <>
              <ActionButton run={warmCache} variant="primary">🔥 Warm</ActionButton>
              <ActionButton run={clearCache} variant="danger" confirm="Clear entire candle cache?">🧹 Clear</ActionButton>
            </>
          }
        >
          <Metric k="Provider" v={cache.provider} />
          <Metric k="Hit rate" v={`${cache.hitRate}%`} tone="good" />
          <Metric k="Entries" v={`${cache.size} / ${cache.maxSize}`} />
        </ServiceCard>

        <ServiceCard
          name="Warmer Job"
          color="purple"
          icon={I.warmer}
          badge={warmer.circuitState === 'OPEN' ? 'bad' : warmer.consecutiveFailures > 0 ? 'warn' : 'ok'}
          badgeText={warmer.circuitState}
          actions={
            <>
              <ActionButton run={forceWarm} variant="primary">🔥 Force</ActionButton>
              <ActionButton run={resetCircuit} variant="neutral">🔧 Reset</ActionButton>
            </>
          }
        >
          <Metric k="Success rounds" v={warmer.successfulRounds} tone="good" />
          <Metric k="Failed" v={warmer.failedRounds} tone={warmer.failedRounds > 0 ? 'bad' : 'off'} />
          <Metric k="Avg duration" v={`${warmer.avgDurationMs}ms`} />
        </ServiceCard>

        <ServiceCard name="Market Calendar" color="pink" icon={I.market} badge={market.openToday ? 'ok' : 'off'} badgeText={market.openToday ? 'Open' : 'Closed'}>
          <Metric k="Instruments" v={market.instrumentCount} />
          <Metric k="Holidays" v={market.holidayCount} />
          <Metric k="Reason" v={market.closedReason ?? 'trading day'} tone="off" />
        </ServiceCard>

        <ServiceCard
          name="Bias Engine"
          color="cyan"
          icon={I.bias}
          badge={config.biasEnabled ? 'ok' : 'warn'}
          badgeText={config.biasEnabled ? 'Enabled' : 'Disabled'}
          actions={
            <>
              <ActionButton run={() => setBiasEnabled(true)} variant="success">ON</ActionButton>
              <ActionButton run={() => setBiasEnabled(false)} variant="danger">OFF</ActionButton>
            </>
          }
        >
          <Metric k="Refresh" v={`${config.refreshMinutes} min`} />
          <Metric k="Lookback" v={`${config.lookbackDays} days`} />
          <Metric k="Change alerts" v={onOff(config.changeAlertsEnabled)} tone={toneOf(config.changeAlertsEnabled)} />
        </ServiceCard>

        <ServiceCard name="Trading Config" color="blue" icon={I.trading} badge="ok" badgeText="Ready">
          <Metric k="Capital" v={inr(trading.capital)} />
          <Metric k="Risk %" v={`${trading.riskPercent}%`} />
          <Metric k="Max risk" v={inr(trading.maxRiskPerTrade)} />
        </ServiceCard>

        <ServiceCard name="Database" color="green" icon={I.db} badge={db.available ? 'ok' : 'bad'} badgeText={db.available ? 'Connected' : 'Down'}>
          <Metric k="Candle rows" v={db.available ? num(db.candleRowCount) : 'N/A'} />
          <Metric k="Retention" v={db.retentionEnabled ? `${db.retentionDays} days` : 'off'} tone={toneOf(db.retentionEnabled)} />
        </ServiceCard>

        <ServiceCard name="Alerts" color="orange" icon={I.alerts} badge={alerts.masterEnabled ? 'ok' : 'off'} badgeText={alerts.masterEnabled ? 'Active' : 'Off'}>
          <Metric k="Telegram" v={onOff(alerts.telegramEnabled)} tone={toneOf(alerts.telegramEnabled)} />
          <Metric k="WhatsApp" v={onOff(alerts.whatsappEnabled)} tone={toneOf(alerts.whatsappEnabled)} />
          <Metric k="On errors" v={onOff(alerts.onErrors, 'yes', 'no')} tone={toneOf(alerts.onErrors)} />
        </ServiceCard>

        <ServiceCard name="Bias Modules" color="purple" icon={I.modules} badge="ok" badgeText="Loaded">
          <ModuleToggle label="VIX" name="vix" on={biasSub.vixEnabled} />
          <ModuleToggle label="Correlated" name="correlated" on={biasSub.correlatedEnabled} />
          <ModuleToggle label="Breadth" name="breadth" on={biasSub.breadthEnabled} />
          <ModuleToggle label="Circuit brk" name="circuit" on={biasSub.circuitEnabled} />
        </ServiceCard>

        <ServiceCard
          name="Daily Reports"
          color="pink"
          icon={I.reports}
          badge={reports.enabled ? 'ok' : 'off'}
          badgeText={reports.enabled ? 'Scheduled' : 'Off'}
          actions={
            <>
              <ActionButton run={finalizeReport} variant="primary">📊 Finalize</ActionButton>
              <a className="card-btn neutral" href={REPORT_TODAY_URL} target="_blank" rel="noopener">📄 View</a>
            </>
          }
        >
          <Metric k="Output" v={reports.outputDir} />
          <Metric k="Auto write" v={onOff(reports.autoWriteAtClose, 'yes', 'no')} tone={toneOf(reports.autoWriteAtClose)} />
          <Metric k="Cron" v={reports.closeCron} small />
        </ServiceCard>

        <ServiceCard name="Paper Trading" color="cyan" icon={I.paper} badge={paper.autostartEnabled ? 'ok' : 'off'} badgeText={paper.autostartEnabled ? 'Active' : 'Standby'}>
          <Metric k="Autostart" v={onOff(paper.autostartEnabled)} tone={toneOf(paper.autostartEnabled)} />
          <Metric k="Sessions" v={paper.sessionCount} />
        </ServiceCard>

        <BacktestCard bt={d.backtestCard} />

        <LogLevelsCard logs={d.logs} />

        <Instruments list={d.instruments} />
      </div>

      <div className="lm-bottom">
        <div className="lm-panel">
          <div className="lm-panel-h">Recent bias changes</div>
          {d.recentChanges.length === 0 && <div className="lm-empty">No bias changes recorded yet.</div>}
          {d.recentChanges.map((c, i) => (
            <div key={`${c.at}-${c.symbol}-${i}`} className="lm-item">
              <div className="lm-item-icon info"><Svg markup='<polyline points="3 17 9 11 13 15 21 6"/>' /></div>
              <div className="lm-item-body">
                <div className="lm-item-title">{c.symbol}</div>
                <div className="lm-item-detail">{c.changes.join(' · ')}</div>
              </div>
              <div className="lm-item-when">{fmtTime(c.at)}</div>
            </div>
          ))}
        </div>

        <div className="lm-panel">
          <div className="lm-panel-h">Needs a decision</div>
          {d.systemAlerts.map((a) => (
            <div key={a.title} className="lm-item">
              <div className={`lm-item-icon ${a.kind}`}>
                <Svg markup='<circle cx="12" cy="12" r="9"/><path d="M12 8v5"/><circle cx="12" cy="16" r=".5"/>' />
              </div>
              <div className="lm-item-body">
                <div className="lm-item-title">{a.title}</div>
                <div className="lm-item-detail">{a.detail}</div>
              </div>
              <div className="lm-item-when">{a.when}</div>
            </div>
          ))}
        </div>
      </div>
    </div>
  )
}

function ModuleToggle({ label, name, on }: { label: string; name: BiasModule; on: boolean }) {
  return (
    <div className="lm-svc-metric">
      <span className="k">{label}</span>
      <ActionButton run={() => toggleBiasModule(name)} variant={on ? 'mini-on' : 'mini-off'}>
        {on ? 'ON' : 'OFF'}
      </ActionButton>
    </div>
  )
}

function Instruments({ list }: { list: DashboardSummary['instruments'] }) {
  return (
    <div className="lm-svc c-blue" style={{ gridColumn: 'span 2' }}>
      <div className="lm-svc-top">
        <div className="lm-svc-icon"><Svg markup={I.grid} /></div>
        <div className="lm-svc-name">Bias Instruments</div>
        <span className="lm-svc-badge ok">
          <span className="dot" />
          <span>{list.length} tracked</span>
        </span>
      </div>
      {list.length === 0 ? (
        <div style={{ color: 'var(--lm-faint)', fontSize: 12.5, padding: '8px 0' }}>No instruments configured in application.properties</div>
      ) : (
        <div className="lm-instruments">
          {list.map((i) => (
            // /bias/{token} is still a Thymeleaf page → full navigation.
            <a key={i.symbolToken} href={backendUrl(`/bias/${i.symbolToken}`)} className="lm-instrument">
              <div className="lm-instrument-mark">{i.symbol.substring(0, 2).toUpperCase()}</div>
              <div style={{ flex: 1, minWidth: 0 }}>
                <div className="lm-instrument-name">{i.symbol}</div>
                <div className="lm-instrument-sub">{i.exchange} · {i.intradayInterval}</div>
              </div>
            </a>
          ))}
        </div>
      )}
    </div>
  )
}

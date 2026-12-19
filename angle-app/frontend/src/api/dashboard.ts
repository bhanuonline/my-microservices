import { api } from './client'

// Mirrors DashboardStatusService.snapshot() + DashboardApiController.

export type Kind = 'ok' | 'info' | 'warn' | 'bad'

export type DashboardSummary = {
  user: string
  generatedAt: string
  app: { uptime: string; heapUsedMB: number; heapMaxMB: number; heapPercent: number; healthy: boolean }
  broker: { angelEnabled: boolean; clientCode: string | null; upstoxEnabled: boolean; kiteEnabled: boolean }
  cache: { provider: string; size: number; hits: number; misses: number; hitRate: number; ttlSeconds: number; maxSize: number }
  warmer: {
    enabled: boolean
    cron: string
    currentlyRunning: boolean
    totalRounds: number
    successfulRounds: number
    failedRounds: number
    consecutiveFailures: number
    lastRoundAt: string | null
    lastRoundDurationMs: number
    avgDurationMs: number
    circuitState: string
  }
  market: { openToday: boolean; closedReason: string | null; instrumentCount: number; holidayCount: number; calendarEnabled: boolean }
  config: { biasEnabled: boolean; refreshMinutes: number; lookbackDays: number; changeAlertsEnabled: boolean }
  trading: { capital: number; riskPercent: number; maxRiskPerTrade: number }
  db: { candleRowCount: number; available: boolean; retentionEnabled: boolean; retentionDays: number; error?: string }
  alerts: {
    masterEnabled: boolean
    telegramEnabled: boolean
    whatsappEnabled: boolean
    onTradeOpen: boolean
    onTradeClose: boolean
    onSessionEnd: boolean
    onErrors: boolean
  }
  biasSub: { vixEnabled: boolean; correlatedEnabled: boolean; breadthEnabled: boolean; timeframes: unknown; circuitEnabled: boolean }
  reports: { enabled: boolean; outputDir: string; autoWriteAtClose: boolean; closeCron: string }
  paper: { autostartEnabled: boolean; sessionCount: number }
  instruments: { symbol: string; symbolToken: string; exchange: string; intradayInterval: string }[]
  recentChanges: { at: string; symbol: string; changes: string[]; score: number }[]
  systemAlerts: { kind: Kind; title: string; detail: string; when: string }[]
  healthCounts: { total: number; healthy: number; warning: number; critical: number }
  backtestCard: { enabled: boolean; lookBackMin: number; lookBackMax: number; defaultDays: number }
  logs: { levels: Record<string, string>; packages: string[]; labels: Record<string, string>; choices: string[] }
}

export const getDashboardSummary = () =>
  api.get<DashboardSummary>('/dashboard/summary').then((r) => r.data)

// -------- Card actions --------
// Each returns a short message for the toast. The page re-fetches the summary
// afterwards, so none of these need to return card data.

type ActionResult = { ok: boolean; message?: string; error?: string }

/** DashboardActionApiController — cache / warmer / bias modules / reports. */
const action = (path: string, timeout?: number) =>
  api.post<ActionResult>(`/dashboard/action/${path}`, null, { timeout }).then((r) => r.data.message ?? 'Done')

/** A warm round fetches every instrument from the broker synchronously — allow 2 min. */
const WARM_TIMEOUT = 120_000

export const warmCache = () => action('cache/warm', WARM_TIMEOUT)
export const clearCache = () => action('cache/clear')
export const forceWarm = () => action('warmer/force', WARM_TIMEOUT)
export const resetCircuit = () => action('warmer/reset')
export const finalizeReport = () => action('reports/finalize')

export type BiasModule = 'vix' | 'correlated' | 'breadth' | 'circuit'
export const toggleBiasModule = (name: BiasModule) => action(`bias-module/${name}/toggle`)

/** BiasToggleController — JSON when called without HX-Request. */
export const setBiasEnabled = (on: boolean) =>
  api.post('/bias/enable', null, { params: { on } }).then(() => `Bias engine ${on ? 'enabled' : 'disabled'}`)

/** BacktestCardAdminController. */
export const setBacktestEnabled = (on: boolean) =>
  api.post('/backtest-card/enable', null, { params: { on } }).then(() => `Backtest ${on ? 'enabled' : 'disabled'}`)

export type BacktestSettings = { lookBackMin: number; lookBackMax: number; defaultDays: number }
export const saveBacktest = (s: BacktestSettings) =>
  api.post('/backtest-card/save', null, { params: s }).then(() => 'Backtest settings saved')

/** LogLevelController. */
export const setLogLevel = (pkg: string, level: string) =>
  api
    .post<{ effective: string }>('/log-level/set', null, { params: { pkg, level } })
    .then((r) => `${pkg} → ${r.data.effective}`)

/** Opened in a new tab (relative → goes through the Vite proxy in dev). */
export const REPORT_TODAY_URL = '/api/reports/today'

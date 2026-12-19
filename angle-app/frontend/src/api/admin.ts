import { api } from './client'

// Admin pages (migration wave 5). Everything under /api/admin/** needs ROLE_ADMIN
// (SecurityConfig, API chain); a non-admin gets 403 {error}.

// ── Indicator cache (IndicatorCacheAdminController) ──────────────────────

export type CacheStats = { enabled: boolean; ttl: string; size: number; keys: Record<string, string> }

export const getCacheStats = () => api.get<CacheStats>('/admin/cache/indicators/stats').then((r) => r.data)
export const clearCache = () => api.post<{ evicted: number }>('/admin/cache/indicators/clear').then((r) => r.data.evicted)
export const clearCacheSymbol = (symbol: string) =>
  api.post<{ evicted: number }>(`/admin/cache/indicators/clear/${encodeURIComponent(symbol)}`).then((r) => r.data.evicted)
export const refreshCache = (symbol: string, interval: string, days: string, date: string) =>
  api
    .post<{ key: string; rows?: number; candleCount?: number; ttl: string }>('/admin/cache/indicators/refresh', null, {
      params: { symbol, interval, days, ...(date ? { date } : {}) },
      timeout: 120000
    })
    .then((r) => r.data)

// ── News blackout calendar (NewsController) ──────────────────────────────

export type NewsEventRow = { name: string; dateTime: string; severity: string; windowBefore: number; windowAfter: number; affectedSymbols: string[] }
export type NewsOverview = {
  enabled: boolean
  severity: string
  defaultBefore: number
  defaultAfter: number
  snapshot: { totalEvents: number; lastLoadedAt: string | null; loadedFrom: string; error: string | null; activeNow: number; upcoming7d: number }
  active: NewsEventRow[]
  upcoming: NewsEventRow[]
  all: NewsEventRow[]
}

export const getNewsOverview = () => api.get<NewsOverview>('/admin/news/overview').then((r) => r.data)
export const reloadNews = () => api.post('/news/reload').then(() => 'Calendar reloaded from YAML')
export const enableNews = (on: boolean) => api.post('/news/enable', null, { params: { on } }).then(() => `News blackout ${on ? 'enabled' : 'disabled'}`)
export const setNewsSeverity = (value: string) =>
  api.post<{ ok: boolean; error?: string }>('/news/severity', null, { params: { value } }).then((r) => {
    if (!r.data.ok) throw new Error(r.data.error ?? 'Failed')
    return `Block severity set to ${value}`
  })

// ── Login audit (AuditLogApiController) ──────────────────────────────────

export type AuditRow = {
  id: number
  createdAt: string
  username: string
  success: boolean
  failureReason: string | null
  ipAddress: string | null
  userAgent: string | null
  suspicious: boolean
}
export type AuditPage = { rows: AuditRow[]; page: number; size: number; totalPages: number; totalElements: number; anySuspicious: boolean }
export type AuditFilter = { username?: string; success?: string; since?: string; page?: string; size?: string }

export const getAudit = (f: AuditFilter) => {
  const params = Object.fromEntries(Object.entries(f).filter(([, v]) => v != null && v !== ''))
  return api.get<AuditPage>('/admin/audit', { params }).then((r) => r.data)
}

// ── Users (UserAdminApiController) ───────────────────────────────────────

export type AdminUser = {
  id: number
  username: string
  email: string | null
  role: 'ROLE_ADMIN' | 'ROLE_USER' | string
  enabled: boolean
  locked: boolean
  lockedUntil: string | null
  failedLoginAttempts: number
  totpEnabled: boolean
  lastLoginAt: string | null
  passwordChangedAt: string | null
  createdAt: string | null
}
type Msg = { message: string }

export const getUsers = () => api.get<AdminUser[]>('/admin/users').then((r) => r.data)
export const getUser = (id: number) => api.get<AdminUser>(`/admin/users/${id}`).then((r) => r.data)
export const createUser = (b: { username: string; password: string; email: string; role: string; enabled: boolean }) =>
  api.post<Msg>('/admin/users', b).then((r) => r.data.message)
export const updateUser = (id: number, b: { email: string; role: string; enabled: boolean }) =>
  api.put<Msg>(`/admin/users/${id}`, b).then((r) => r.data.message)
export const resetUserPassword = (id: number, newPassword: string) =>
  api.post<Msg>(`/admin/users/${id}/password`, { newPassword }).then((r) => r.data.message)
export const setUserEnabled = (id: number, on: boolean) =>
  api.post<Msg>(`/admin/users/${id}/enable`, null, { params: { on } }).then((r) => r.data.message)
export const unlockUser = (id: number) => api.post<Msg>(`/admin/users/${id}/unlock`).then((r) => r.data.message)
export const resetUserTotp = (id: number) => api.post<Msg>(`/admin/users/${id}/2fa/reset`).then((r) => r.data.message)
export const deleteUser = (id: number) => api.delete<Msg>(`/admin/users/${id}`).then((r) => r.data.message)

// ── Instruments (InstrumentAdminController, /api/admin/instruments/**) ───

export type AdminInstrument = {
  id: number
  symbol: string
  broker: string
  exchange: string
  symbolToken: string
  intervalType: string
  enabled: boolean
  priority: number
  lotSize: number
  notes: string | null
}
export type InstrumentInput = Omit<AdminInstrument, 'id' | 'lotSize'>
export type SeedResult = { addedCount: number; skippedCount: number; notFoundCount: number; notFound: string[] }

export const getAdminInstruments = () => api.get<AdminInstrument[]>('/admin/instruments/data').then((r) => r.data)
export const createInstrument = (b: InstrumentInput) => api.post<AdminInstrument>('/admin/instruments', b).then((r) => r.data)
export const updateInstrument = (id: number, b: InstrumentInput) => api.put<AdminInstrument>(`/admin/instruments/${id}`, b).then((r) => r.data)
export const toggleInstrument = (id: number, enabled: boolean) =>
  api.put(`/admin/instruments/${id}/toggle`, null, { params: { enabled } }).then(() => (enabled ? 'Enabled' : 'Disabled'))
export const deleteInstrument = (id: number) => api.delete(`/admin/instruments/${id}`).then(() => 'Deleted')
export const seedFoInstruments = () => api.post<SeedResult>('/admin/instruments/bulk-seed', null, { timeout: 120000 }).then((r) => r.data)

// ── Candle jobs (CandleJobController, /api/jobs/**) ──────────────────────
// Not under /api/admin: the classic /jobs page is open to any signed-in user too.

export type JobStatus = {
  status: 'IDLE' | 'RUNNING' | 'COMPLETED' | 'FAILED' | 'CANCELLED' | string
  runId: number | null
  startedAt: string | null
  totalCount: number
  doneCount: number
  failedCount: number
  candlesSaved: number
  currentStock: string | null
  pctComplete: number
  elapsedSec: number
}
export type JobRun = {
  id: number
  jobName: string
  triggerType: string
  triggeredBy: string | null
  targetToken: string | null
  startedAt: string
  endedAt: string | null
  status: string
  errorMessage: string | null
  totalCount: number
  doneCount: number
  failedCount: number
  totalSaved: number
  candleFrom: string | null
  candleTo: string | null
}
export type JobRunDetail = {
  id: number
  symbolToken: string
  symbol: string | null
  status: string
  candlesSaved: number
  errorMsg: string | null
  durationMs: number | null
  candleFrom: string | null
  candleTo: string | null
}
type JobStart = { ok?: boolean; runId?: number; reason?: string }

/** 409 (already running) and 400 come back as data, not exceptions. */
const startJob = (url: string, params?: Record<string, string | number>) =>
  api.post<JobStart>(url, null, { params, validateStatus: (s) => s < 500 }).then((r) => {
    if (r.status === 409) throw new Error('A job is already running — see Candle Jobs')
    if (!r.data.ok) throw new Error(r.data.reason || 'Could not start the job')
    return r.data.runId!
  })

export const getJobStatus = () => api.get<JobStatus>('/jobs/status').then((r) => r.data)
export const getJobHistory = () => api.get<JobRun[]>('/jobs/history').then((r) => r.data)
export const getJobDetail = (runId: number) => api.get<JobRunDetail[]>(`/jobs/history/${runId}/detail`).then((r) => r.data)
export const runAllJobs = (interval: string) => startJob('/jobs/run', { interval })
export const runSingleJob = (token: string, interval?: string, lookbackDays?: number) =>
  startJob(`/jobs/run/${encodeURIComponent(token)}`, { ...(interval ? { interval } : {}), ...(lookbackDays ? { lookbackDays } : {}) })
export const retryJob = (runId: number) => startJob(`/jobs/retry/${runId}`)
export const cancelJob = () =>
  api.post<{ ok: boolean; reason?: string; message?: string }>('/jobs/cancel').then((r) => {
    if (!r.data.ok) throw new Error(r.data.reason ?? 'Nothing to cancel')
    return r.data.message ?? 'Cancel requested'
  })

// ── Signal pipeline (PipelineController + regime / mtf / trailing gates) ──

export type PipelineOverview = {
  regime: {
    masterEnabled: boolean; adxEnabled: boolean; vixEnabled: boolean; timeEnabled: boolean; nowIST: string
    allowedRegimes: string[]; allowedWindows: string[]; currentVix: number | null; vixMaxAllowed: number
  }
  mtf: { enabled: boolean; method: string; agreementMode: string; higherTimeframes: string[]; emaFast: number; emaSlow: number }
  trailing: {
    enabled: boolean; mode: string; activationPercent: number; fixedDistance: number; percentDistance: number; atrMultiplier: number; milestoneLadder: string[]
  }
  news: NewsOverview['snapshot']
  newsEnabled: boolean
  newsSeverity: string
  stats: { day: string; attempted: number; regimeBlocked: number; mtfBlocked: number; newsBlocked: number; dedupeBlocked: number; passed: number }
  openCount: number
  activeTrails: number
  activeNews: { name: string; severity: string; dateTime: string }[]
}

export const getPipeline = () => api.get<PipelineOverview>('/admin/pipeline').then((r) => r.data)

/** POST a gate toggle; these endpoints answer {ok:false, error} with HTTP 200 on bad input. */
export const pipelinePost = (path: string, params: Record<string, string | boolean>, done: string) =>
  api.post<{ ok?: boolean; error?: string }>(path, null, { params }).then((r) => {
    if (r.data?.ok === false) throw new Error(r.data.error ?? 'Failed')
    return done
  })

// ── Pipeline backtest (BacktestController, /api/backtest/**) ─────────────

export type BacktestForm = { enabled: boolean; instruments: { symbol: string; symbolToken: string; exchange: string }[] }
export type BacktestTrade = {
  index: number; entryAt: string; action: string; entryPrice: number; targetPrice: number; stopPrice: number
  agreedStrategies: number; agreedStrategyNames: string; lots: number; units: number; notional: number
  exitAt: string | null; exitPrice: number | null; exitReason: string; returnPercent: number; pnlPoints: number; pnlRupees: number
}
export type BacktestResult = {
  symbol: string; interval: string; fromDate: string; toDate: string; totalCandles: number
  signalsFired: number; wins: number; losses: number; expired: number; trailed: number
  winRate: number; avgReturn: number; totalReturnPct: number; maxDrawdownPct: number
  finalCapital: number; profitFactor: number; expectancy: number
  trades: BacktestTrade[]; warnings: string | null
}
export type BacktestParams = Record<string, string | number>

export const getBacktestForm = () => api.get<BacktestForm>('/backtest/form').then((r) => r.data)
export const runBacktest = (p: BacktestParams) =>
  api.post<BacktestResult>('/backtest/pipeline', null, { params: p, timeout: 300000 }).then((r) => r.data)

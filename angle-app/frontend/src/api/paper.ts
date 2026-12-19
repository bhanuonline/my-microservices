import { api } from './client'

// PaperTradingController — /api/paper/**

export type Direction = 'ENTER_LONG' | 'ENTER_SHORT'
export type SessionStatus = 'RUNNING' | 'STOPPED' | 'COMPLETED' | string

export type PaperTrade = {
  direction: Direction
  entryTime: string
  entryPrice: number
  exitTime: string | null
  exitPrice: number | null
  stopLoss: number | null
  target: number | null
  exitReason: string | null
  pnl: number | null
}

export type PaperPosition = {
  direction: Direction
  entryTime: string
  entry: number
  stop: number | null
  target: number | null
  rationale: string | null
}

export type SessionSnapshot = {
  sessionId: string
  strategyName: string
  sourceName: string
  status: SessionStatus
  startedAt: string
  lastCandleAt: string | null
  candleCount: number
  totalTrades: number
  winners: number
  losers: number
  netPnl: number | null
  lastIntent: { action: string } | null
  openPosition: PaperPosition | null
  trades: PaperTrade[] | null
}

/** Body for POST /api/paper/sessions — fields depend on sourceType. */
export type CreateSession = {
  strategyName: string
  sourceType: string
  candlesPerSecond?: number
  symbolToken?: string
  exchange?: string
  interval?: string
  warmupCandles?: number
  pollIntervalSeconds?: number
  from?: string
  to?: string
}

export type ManualEntry = { direction: Direction; entry: number; stop?: number; target?: number; rationale?: string }

export const getStrategies = () => api.get<string[]>('/paper/strategies').then((r) => r.data)
export const listSessions = () => api.get<SessionSnapshot[]>('/paper/sessions').then((r) => r.data)
export const getSession = (id: string) => api.get<SessionSnapshot>(`/paper/sessions/${id}`).then((r) => r.data)
export const createSession = (b: CreateSession) => api.post<SessionSnapshot>('/paper/sessions', b).then((r) => r.data)
export const stopSession = (id: string) => api.post<SessionSnapshot>(`/paper/sessions/${id}/stop`).then((r) => r.data)
export const manualEnter = (id: string, b: ManualEntry) =>
  api.post<SessionSnapshot>(`/paper/sessions/${id}/enter`, b).then((r) => r.data)
export const manualExit = (id: string, exitPrice: number) =>
  api.post<SessionSnapshot>(`/paper/sessions/${id}/exit`, { exitPrice }).then((r) => r.data)

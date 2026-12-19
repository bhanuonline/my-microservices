import { api } from './client'

// SignalFeedController (/api/signals/overview) + SignalRecordApiController (/api/signal-records)

export type SignalStatus = 'OPEN' | 'HIT_TARGET' | 'HIT_STOP' | 'EXPIRED'

export type Signal = {
  id: number
  createdAt: string
  symbolToken: string
  symbol: string
  exchange: string
  intervalType: string
  action: string // BUY / SELL
  entry: number
  stop: number
  target: number
  agreedStrategies: string | null
  agreedCount: number
  status: SignalStatus
  closedAt: string | null
  closedPrice: number | null
  profitPoints: number | null
  profitPercent: number | null
  source: 'CONSENSUS' | 'AI' | 'ORB' | string
  aiConfidence: string | null
  aiRationale: string | null
  originalStop: number | null
  trailUpdates: number
  adx: number | null
  plusDi: number | null
  minusDi: number | null
  rsi: number | null
  atr: number | null
  macdLine: number | null
  macdSignal: number | null
  macdHistogram: number | null
}

export type SignalFilters = { token: string; status: string; source: string; hours: string }

export type SignalOverview = {
  signals: Signal[]
  instruments: { symbolToken: string; symbol: string }[]
  selToken: string
  selStatus: string
  selSource: string
  hours: number
  autoRefresh: number // seconds
  statsOpen: number
  statsWon: number
  statsLost: number
  statsExp: number
  winRate: number
  aiTotal: number
  aiAgreeRate: number
}

const blankToUndef = (s: string) => (s ? s : undefined)

export const getSignalOverview = (f: SignalFilters) =>
  api
    .get<SignalOverview>('/signals/overview', {
      params: {
        token: blankToUndef(f.token),
        status: blankToUndef(f.status),
        source: blankToUndef(f.source),
        hours: blankToUndef(f.hours)
      }
    })
    .then((r) => r.data)

export type SignalRecord = {
  id: number
  market: string
  symbol: string
  tradeDate: string // yyyy-MM-dd
  note: string | null
  overallSignal: string | null
  overallSum: number | null
}

export type HistoryFilters = { page: number; market: string; symbol: string; from: string; to: string }

export type SignalHistory = {
  records: SignalRecord[]
  totalPages: number
  totalItems: number
  currentPage: number
  markets: string[]
}

export const getSignalHistory = (f: HistoryFilters) =>
  api
    .get<SignalHistory>('/signal-records', {
      params: {
        page: f.page || undefined,
        market: blankToUndef(f.market),
        symbol: blankToUndef(f.symbol),
        from: blankToUndef(f.from),
        to: blankToUndef(f.to)
      }
    })
    .then((r) => r.data)

export const deleteSignalRecord = (id: number) => api.delete(`/signal-records/${id}`).then(() => 'Record deleted.')

// ── Signal calculator (SignalRecordApiController) ───────────────────────

export type SignalRecordFull = { id: number; market: string; symbol: string; tradeDate: string; note: string; stateJson: string | null }

export type SignalRecordInput = {
  market: string
  symbol: string
  tradeDate: string
  note: string
  overallSignal: string
  overallSum: number
  stateJson: string
}

export const getSignalRecord = (id: number) => api.get<SignalRecordFull>(`/signal-records/${id}`).then((r) => r.data)
export const getSignalMarkets = () => api.get<string[]>('/signal-records/markets').then((r) => r.data)
export const createSignalRecord = (b: SignalRecordInput) =>
  api.post<{ id: number }>('/signal-records', b).then((r) => r.data.id)
export const updateSignalRecord = (id: number, b: SignalRecordInput) =>
  api.put<{ id: number }>(`/signal-records/${id}`, b).then((r) => r.data.id)

import { api } from './client'

// TradeJournalApiController — /api/journal/**

export type Outcome = 'WIN' | 'LOSS' | 'BREAKEVEN' | 'OPEN'

export type Trade = {
  id: number
  symbol: string
  segment: string
  tradeType: 'BUY' | 'SELL'
  entryPrice: number
  entryDateTime: string // LocalDateTime, no zone
  exitPrice: number | null
  exitDateTime: string | null
  stopLoss: number | null
  target: number | null
  quantity: number
  lotSize: number | null
  timeframe: string
  indicatorsUsed: string | null // csv
  strategy: string | null
  reasonForEntry: string | null
  marketCondition: string | null
  emotionalState: string | null
  outcome: Outcome
  pnl: number | null
  pnlPercent: number | null
  notes: string | null
  createdAt: string
  updatedAt: string | null
}

export type JournalFilters = { outcome: string; segment: string; q: string }

export type JournalList = {
  trades: Trade[]
  total: number
  wins: number
  losses: number
  opens: number
  winRate: number
  totalPnl: number
}

export type JournalOptions = {
  segments: string[]
  timeframes: string[]
  conditions: string[]
  emotions: string[]
  allIndicators: string[]
}

/** What the form sends. Empty number fields are null. */
export type TradeInput = {
  symbol: string
  segment: string
  tradeType: string
  entryPrice: number | null
  entryDateTime: string
  exitPrice: number | null
  exitDateTime: string | null
  stopLoss: number | null
  target: number | null
  quantity: number | null
  lotSize: number | null
  timeframe: string
  indicators: string[]
  strategy: string
  reasonForEntry: string
  marketCondition: string
  emotionalState: string
  notes: string
}

export const listTrades = (f: JournalFilters) =>
  api
    .get<JournalList>('/journal', {
      params: { outcome: f.outcome || undefined, segment: f.segment || undefined, q: f.q || undefined }
    })
    .then((r) => r.data)

export const getTrade = (id: number) => api.get<Trade>(`/journal/${id}`).then((r) => r.data)
export const getJournalOptions = () => api.get<JournalOptions>('/journal/options').then((r) => r.data)
export const createTrade = (t: TradeInput) => api.post<Trade>('/journal', t).then((r) => r.data)
export const updateTrade = (id: number, t: TradeInput) => api.put<Trade>(`/journal/${id}`, t).then((r) => r.data)
export const deleteTrade = (id: number) => api.delete(`/journal/${id}`).then(() => 'Trade deleted.')

export const indicatorList = (t: Trade) => (t.indicatorsUsed ? t.indicatorsUsed.split(',').filter(Boolean) : [])

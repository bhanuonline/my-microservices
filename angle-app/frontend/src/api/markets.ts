import { api } from './client'

// MarketsController — GET /api/markets/overview, POST /api/markets/refresh

export type MarketQuote = {
  category: string
  symbol: string
  label: string
  icon: string
  currency: string
  price: number
  change: number
  changePct: number
  note: string | null
}

export type MarketsOverview = {
  quotes: MarketQuote[]
  impact: string
  refreshSeconds: number
  refreshMinutes: number
  enabled: boolean
}

export const getMarkets = () => api.get<MarketsOverview>('/markets/overview').then((r) => r.data)

/** Re-fetches every quote from Alpha Vantage — can take a while. */
export const refreshMarkets = () =>
  api
    .post<{ refreshed: number }>('/markets/refresh', null, { timeout: 120_000 })
    .then((r) => `Refreshed ${r.data.refreshed} quotes`)

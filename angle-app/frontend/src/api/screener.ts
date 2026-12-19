import { api } from './client'

// FoScreenerController — GET /api/screener[?refresh=true]

export type ScreenerRow = {
  symbol: string
  symbolToken: string
  exchange: string
  lotSize: number
  lastClose: number | null
  ema50: number | null
  ema200: number | null
  rsi: number | null
  adx: number | null
  atr: number | null
  trendBias: string | null // BULLISH / BEARISH / NEUTRAL
  score: number // 0-6
  openSignals: number
  error: string | null
  adxStrong: boolean
  aboveEma200: boolean
  emaCross: boolean
  rsiHealthy: boolean
  hasSignal: boolean
}

export type ScreenerOverview = {
  rows: ScreenerRow[]
  ready: number
  decent: number
  weak: number
  errors: number
  lastScannedAt: string | null
  stale: boolean
}

export const getScreener = () => api.get<ScreenerOverview>('/screener').then((r) => r.data)

/** Full re-scan of every instrument (broker calls) — allow 3 min. */
export const rescan = () =>
  api
    .get<ScreenerOverview>('/screener', { params: { refresh: true }, timeout: 180_000 })
    .then((r) => `Scanned ${r.data.rows.length} instruments`)

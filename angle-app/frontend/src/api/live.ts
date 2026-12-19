import { api } from './client'

// Live-data pages (migration wave 4).
//   LiveChartController       — /api/live/chart/instruments, /api/live/candles-with-indicators
//   AdxSeriesController       — /api/stocks/indicators/adx-series
//   InstrumentController      — /api/instruments/search (autocomplete)

export type ChartInstrument = { symbolToken: string; symbol: string; exchange: string }

export type ChartCandle = { time: number; open: number; high: number; low: number; close: number; volume: number }
export type ChartPoint = { time: number; value: number; color?: string; bullish?: boolean }

export type SignalMarker = {
  id?: string
  time: number
  position: 'aboveBar' | 'belowBar' | 'inBar'
  color: string
  shape: 'arrowUp' | 'arrowDown' | 'circle' | 'square'
  text: string
  detail?: {
    action?: string
    strategy?: string
    agreedStrategies?: string[]
    entry?: number
    stop?: number
    target?: number
    rationale?: string
  }
}

export type CandlesWithIndicators = {
  candles: ChartCandle[]
  indicators: Partial<Record<'ema9' | 'ema20' | 'ema50' | 'vwap' | 'superTrend' | 'rsi14' | 'macd' | 'macdSignal' | 'macdHistogram', ChartPoint[]>>
  signals: SignalMarker[]
}

export const getChartInstruments = () => api.get<ChartInstrument[]>('/live/chart/instruments').then((r) => r.data)

export const getCandlesWithIndicators = (token: string, interval: string, strategy: string, limit = 300) =>
  api
    .get<CandlesWithIndicators>('/live/candles-with-indicators', { params: { token, interval, strategy, limit }, timeout: 60000 })
    .then((r) => r.data)

// ── ADX ────────────────────────────────────────────────────────────────

export type AdxPoint = {
  date: string
  close: number | null
  adx: number | null
  plusDi: number | null
  minusDi: number | null
  strength: string | null
  direction: string | null
  live?: boolean
}

export type AdxSeries = { symbol: string; period: number; source: string; series: AdxPoint[]; latest: AdxPoint }

export const getAdxSeriesFull = (symbol: string, from: string, to: string, period: number) =>
  api.get<AdxSeries>('/stocks/indicators/adx-series', { params: { symbol, from, to, period }, timeout: 60000 }).then((r) => r.data)

// ── Instrument autocomplete ────────────────────────────────────────────

export type InstrumentHit = { token: string; symbol: string; name: string; exchange: string; expiry: string | null }

export const searchInstruments = (q: string) =>
  api.get<InstrumentHit[]>('/instruments/search', { params: { q } }).then((r) => r.data)

// ── Stock analysis (StockAnalysisController) ──────────────────────────
// Response is large and loosely typed; pages read only what they show.

export type AnalysisResult = {
  symbol: string
  exchange?: string
  status?: 'OK' | 'ERROR' | string
  error?: string
  price?: { ltp?: number; change?: number; changePercent?: number }
  conclusion?: { primaryBias?: string; confidence?: string; tradeSetup?: string }
  tradeSuggestion?: { direction?: string; timing?: string }
  market?: { status?: string; sessionProgress?: string; nextCandleAt?: string }
  [k: string]: any
}

export type WatchItem = { symbol: string; interval: string; days: number }

export const bulkAnalysis = (symbols: WatchItem[], live: boolean) =>
  api
    .post<{ results: AnalysisResult[] }>('/stocks/analysis/bulk', { live, breakdown: false, symbols }, { timeout: 120000 })
    .then((r) => r.data.results ?? [])

/** Single-symbol analysis. Errors come back as { status: 'ERROR', error, suggestions? } (any 4xx). */
export const getAnalysis = (symbol: string, interval: string, days: string, live: boolean, breakdown: boolean) =>
  api
    .get<AnalysisResult>('/stocks/analysis', {
      params: { symbol, interval, days, live, breakdown },
      timeout: 120000,
      validateStatus: (st) => st < 500
    })
    .then((r) => (r.status >= 400 && r.data?.status !== 'ERROR' ? { symbol, status: 'ERROR', error: `HTTP ${r.status}` } : r.data))

export const saveAnalysisTrade = (body: { symbol: string; exchange?: string; intervalStack: string; entryPrice: number | null; analysis: AnalysisResult }) =>
  api.post('/analysis/trades', body).then((r) => r.data)

// ── ORB (OrbController, OrbConfigController) ──────────────────────────

export type OrbCell = {
  minutes: number
  signal: string
  combinedSignal?: string
  orHigh?: number | null
  orLow?: number | null
  orClosesAtEpochMs?: number | null
  ltp?: number | null
  breakoutPrice?: number | null
  breakoutAt?: number | null
  adx?: number | null
  plusDi?: number | null
  minusDi?: number | null
  macdLine?: number | null
  macdSignal?: number | null
  macdHistogram?: number | null
  rsi?: number | null
  atr?: number | null
}
export type OrbRow = { symbolToken: string; name: string; exchange: string; sessionOpen: string; sessionClose: string; cells: OrbCell[] }

export type OrbConfig = {
  enabled: boolean
  orbCadence: string
  adxCadence: string
  adxThreshold: string
  combinationMode: string
  cadenceChoices: string[]
  thresholdChoices: string[]
  modeChoices: string[]
  slMultiplier: string
  tgtMultiplier: string
}

export const getOrb = () => api.get<OrbRow[]>('/live/orb').then((r) => r.data)
export const getOrbConfig = () => api.get<OrbConfig>('/orb/config').then((r) => r.data)
export const setOrbConfig = (key: string, value: string) =>
  api.post<{ settings: OrbConfig }>('/orb/config/set', null, { params: { key, value } }).then((r) => r.data.settings)
export const resetOrbConfig = () => api.post<{ settings: OrbConfig }>('/orb/config/reset').then((r) => r.data.settings)

// ── Analysis trade journal (AnalysisTradeController) ──────────────────

export type AnalysisTrade = {
  id: number
  symbol: string
  exchange: string
  intervalStack: string | null
  direction: 'LONG' | 'SHORT' | string
  entryPrice: number
  entryTime: string | null
  stopLoss: number | null
  target1: number | null
  target1Rr: string | null
  target2: number | null
  target2Rr: string | null
  status: string
  closePrice: number | null
  closeTime: string | null
  profitPoints: number | null
}
export type AnalysisTradeStats = {
  totalTrades: number
  openTrades: number
  winRate: string | null
  wins: number
  losses: number
  totalProfitPoints: number | null
}

export const getAnalysisTrades = () => api.get<AnalysisTrade[]>('/analysis/trades').then((r) => r.data)
export const getAnalysisTradeStats = () => api.get<AnalysisTradeStats>('/analysis/trades/stats').then((r) => r.data)
export const closeAnalysisTrade = (id: number, closePrice: string, notes: string) =>
  api.put(`/analysis/trades/${id}/close`, null, { params: { closePrice, notes } }).then((r) => r.data)

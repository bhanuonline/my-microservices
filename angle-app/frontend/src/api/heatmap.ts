import { api } from './client'

// HeatmapController — /api/heatmap/**; AdxSeriesController — /api/stocks/indicators/adx-series

type Num = number | null

export type RunStatus = {
  running: boolean
  total: number
  done: number
  failed: number
  startedAt: string | null
  finishedAt: string | null
  failedSymbols: string[]
}

export type IndexSummary = {
  code: string
  name: string
  count: number
  withData: number
  avgAdx: Num
  bull: number
  bear: number
  ranging: number
  pctAboveEma20: number
  pctAboveEma50: number
  pctAboveEma200: number
  pctAboveDma: number
  stBuy: number
  stSell: number
  ltBuy: number
  ltSell: number
}

export type HeatmapOverview = {
  asOf: string | null // yyyy-MM-dd
  stats: { uniqueStocks: number; withData: number; trending: number; aboveEma200: number; aboveDma: number; bullishStack: number }
  indices: IndexSummary[]
  run: RunStatus | null
}

export type Verdict = 'STRONG_BUY' | 'BUY' | 'HOLD' | 'SELL' | 'STRONG_SELL'

export type HmSignal = {
  score: number
  max: number
  verdict: Verdict
  label: string
  reasons: { points: number; text: string }[]
  note: string | null
  plan: { label: string; value: string }[]
}

export type StockRow = {
  symbol: string
  company: string | null
  sector: string | null
  hasData: boolean
  tradeDate: string | null
  close: Num
  adx: Num
  plusDi: Num
  minusDi: Num
  ema20: Num
  ema50: Num
  ema200: Num
  sma200: Num
  sma200Rising: boolean | null
  rsi14: Num
  macdAboveSignal: boolean | null
  supertrendBuy: boolean | null
  atr14: Num
  volumeRatio: Num
  high52w: Num
  offHighPct: Num
  stack: 'BULLISH' | 'BEARISH' | 'MIXED' | null
  shortTerm: HmSignal
  longTerm: HmSignal
}

export type IndexDetail = {
  code: string
  name: string
  asOf: string | null
  count: number
  withData: number
  rows: StockRow[]
}

export const getHeatmapOverview = () => api.get<HeatmapOverview>('/heatmap/indices').then((r) => r.data)
export const getHeatmapIndex = (code: string) =>
  api.get<IndexDetail>(`/heatmap/indices/${encodeURIComponent(code)}`).then((r) => r.data)
export const getHeatmapStatus = () => api.get<RunStatus>('/heatmap/status').then((r) => r.data)
/** Starts a snapshot run; returns its status (also when one is already running). */
export const refreshHeatmap = () =>
  api
    .post<RunStatus>('/heatmap/refresh', undefined, { validateStatus: (s) => s < 500 })
    .then((r) => (r.data && typeof r.data === 'object' && 'running' in r.data ? r.data : null))

/** Last ~60 days of daily ADX for a cash symbol ("RELIANCE-EQ"). */
export const getAdxSeries = (symbol: string, from: string) =>
  api
    .get<{ series: { adx: number }[] }>('/stocks/indicators/adx-series', { params: { symbol, from } })
    .then((r) => r.data.series.map((p) => Number(p.adx)))

import { api } from './client'

// HedgeComparisonController — /api/hedge/** (same handlers as /hedge/** used by the classic page)

export type HedgeInstrument = { symbolToken: string; displayName: string; nseSymbol: string }

export type Regime = { name: string; label: string; description: string }

export type IndicatorSnapshot = {
  rsi: number | null
  rsiScore: number
  rsiSignal: string
  adx: number | null
  adxScore: number
  adxSignal: string
  ema21: number | null
  ema21Score: number
  ema21Signal: string
  totalScore: number
  regime: Regime
}

export type Scenario = { priceLabel: string; priceAtExpiry: number; netPnl: number }
export type DecayRow = { label: string; daysRemaining: number; estimatedNetPnl: number }

export type StrategyAnalysis = {
  strategy: string
  displayName: string
  position: string
  netPremiumPerShare: number
  totalPremiumCost: number
  breakeven: number
  maxGain: number | null // null = unlimited
  maxLoss: number
  scenarios: Scenario[]
  chartScenarios: Scenario[]
  regimeFitScore: number
  recommended: boolean
  rationale: string
  hedgeNote: string | null
  probabilityOfProfit: number
  estimatedDaysToBreakeven: number
  timeDecay: DecayRow[]
  riskRewardRatio: string
  breakevenDistancePct: number
  dailyTheta: number
}

export type HedgeResult = {
  symbol: string
  entryPrice: number
  quantity: number
  indicatorSnapshot: IndicatorSnapshot
  analyses: StrategyAnalysis[]
  hv30: number
  hv30Assessment: string
  expiryDates: string[]
  daysToExpiry: number
}

export type HedgeRequest = {
  symbolToken: string
  entryPrice: number
  quantity: number
  putStrike: number
  putPremium: number
  callStrike: number
  callPremium: number
  futurePrice: number
  daysToExpiry: number
}

export type HedgeJournal = {
  symbol: string
  entryPrice: number
  quantity: number
  strategyName: string
  regime: string
  rationale: string
  putStrike: string | null
  callStrike: string | null
  putPremium: string | null
  maxLoss: number
  breakeven: number
}

const LIVE = { timeout: 30_000 } // Angel LTP calls

export const getHedgeInstruments = () => api.get<HedgeInstrument[]>('/hedge/instruments').then((r) => r.data)
export const getExpiries = (underlying: string) =>
  api.get<{ expiries: string[] }>('/hedge/expiries', { params: { underlying } }).then((r) => r.data.expiries ?? [])
export const getStrikes = (underlying: string, expiry: string) =>
  api.get<{ strikes: string[] }>('/hedge/strikes', { params: { underlying, expiry } }).then((r) => r.data.strikes ?? [])
export const getLtp = (token: string) =>
  api.get<{ ltp: number }>(`/hedge/ltp/${encodeURIComponent(token)}`, LIVE).then((r) => Number(r.data.ltp))
export const getFuturesPrice = (underlying: string) =>
  api.get<{ ltp: number }>('/hedge/futures-price', { ...LIVE, params: { underlying } }).then((r) => Number(r.data.ltp))
export const getOptionPremium = (underlying: string, strike: string, type: 'PE' | 'CE', expiry: string) =>
  api
    .get<{ ltp: number }>('/hedge/option-premium', { ...LIVE, params: { underlying, strike, type, expiry } })
    .then((r) => Number(r.data.ltp))
export const compareHedges = (req: HedgeRequest) =>
  api.post<HedgeResult>('/hedge/compare', req, { timeout: 60_000 }).then((r) => r.data)
export const saveHedgeToJournal = (req: HedgeJournal) =>
  api.post<{ message: string }>('/hedge/journal', req).then((r) => r.data.message)

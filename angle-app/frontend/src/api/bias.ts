import { api } from './client'
import type { SessionSnapshot } from './paper'

// BiasController — /api/bias/overview[/{token}]; AiSignalController — /api/ai/signal

type Num = number | null

export type Direction = 'BULLISH' | 'BEARISH' | 'NEUTRAL' | string

export type BiasSheet = {
  asOf: string
  symbol: string
  symbolToken: string
  exchange: string
  marketContext: {
    currentPrice: Num
    previousClose: Num
    previousDayHigh: Num
    previousDayLow: Num
    dayOpen: Num
    gapPoints: Num
    gapPercent: Num
  }
  vix: { value: Num; change: Num; changePct: Num; regime: string | null }
  breadth: {
    label: string
    advances: number
    declines: number
    unchanged: number
    ratio: Num
    regime: string | null
  } | null
  multiTfBias: { interval: string; bias: Direction | null; reason: string | null; analystConfidence: Num }[]
  trendFilters: {
    ema9: Num
    ema20: Num
    ema50: Num
    ema9AboveEma20: boolean | null
    priceAboveEma50: boolean | null
    vwap: Num
    priceAboveVwap: boolean | null
    adx14: Num
    adxStrength: string | null
    atr14: Num
    atrPercentOfPrice: Num
    rsi14: Num
    macdHistogram: Num
    macdBullish: boolean | null
    superTrendLine: Num
    superTrendBullish: boolean | null
    currentVolume: Num
    avgVolume20: Num
    volumeRatio: Num
    volumeBullish: boolean | null
  }
  structure: {
    bias: Direction | null
    lastEvent: { type: string; direction: string; brokenLevel: number } | null
    latestSwingHigh: { price: number } | null
    latestSwingLow: { price: number } | null
  }
  zones: {
    activeBullishOBs: unknown[]
    activeBearishOBs: unknown[]
    activeBullishFvgs: unknown[]
    activeBearishFvgs: unknown[]
    unsweptBSL: { price: number }[]
    unsweptSSL: { price: number }[]
    recentSweeps: unknown[]
  }
  correlated: {
    symbol: string
    currentPrice: Num
    dayChangePercent: Num
    mainChangePercent: Num
    divergencePercent: Num
    diverging: boolean
    signal: string
  } | null
  consolidated: {
    dimensionScores: Record<string, number>
    totalScore: number
    strength: string
    recommendation: string
    confidencePercent: number
  }
  tradePlan: {
    action: 'ENTER_LONG' | 'ENTER_SHORT' | string
    entry: Num
    stop: Num
    target: Num
    riskPoints: Num
    rewardPoints: Num
    riskRewardRatio: Num
    positionSize: {
      capital: number
      riskPercent: number
      maxRiskAmount: Num
      perLotRiskAmount: Num
      lotSize: number
      recommendedLots: number
      totalRiskIfTaken: Num
      warning: string | null
    }
    optionSuggestion: {
      type: 'CE' | 'PE' | string
      strike: Num
      underlying: string
      spotPrice: Num
      atmStrike: Num
      distanceFromAtm: number
      suggestedExpiry: string | null
      daysToExpiry: number
      symbol: string | null
      rationale: string | null
    } | null
    rationale: string | null
  } | null
}

export type Ticker = {
  symbol: string
  symbolToken: string
  exchange: string
  price: Num
  changePercent: Num
  recommendation: string | null
  score: number
}

export type BiasOverview = {
  sheet: BiasSheet
  refreshSeconds: number // 0 in historical mode
  currentToken: string
  tickers: Ticker[]
  recentChanges: { at: string; symbol: string; changes: string[]; score: number }[]
  activeSessions: SessionSnapshot[]
  historical: boolean
  asOfDisplay: string | null
}

export type AiOpinion = {
  action: string
  confidence: string
  rationale: string
  keyPoints: string[]
  model: string
  cached: boolean
  error?: string
}

export const getBiasOverview = (token: string | undefined, asOf: string | null) =>
  api
    .get<BiasOverview>(token ? `/bias/overview/${encodeURIComponent(token)}` : '/bias/overview', {
      params: { asOf: asOf || undefined }
    })
    .then((r) => r.data)

/** Calls the LLM — can take a while. */
export const getAiOpinion = (token: string) =>
  api.get<AiOpinion>('/ai/signal', { params: { token }, timeout: 120_000 }).then((r) => {
    if (r.data.error) throw new Error(r.data.error)
    return r.data
  })

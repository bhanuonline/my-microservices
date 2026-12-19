import { api } from './client'

// PortfolioController — GET /api/ai-picks/overview, POST /api/ai-picks/generate

export type PickStatus = 'OPEN' | 'HIT_TARGET' | 'HIT_STOP' | 'EXPIRED'

export type AiPick = {
  id: number
  createdAt: string
  symbolToken: string
  symbol: string
  exchange: string
  action: string // BUY / HOLD / AVOID
  entryPrice: number
  targetPrice: number | null
  stopLoss: number | null
  confidence: string // HIGH / MEDIUM / LOW
  horizonDays: number | null
  rationale: string | null
  model: string | null
  status: PickStatus
  closedAt: string | null
  closedPrice: number | null
  returnPercent: number | null
}

export type PortfolioOverview = {
  picks: AiPick[]
  openCount: number
  wonCount: number
  lostCount: number
  expCount: number
  winRate: number
  avgReturn: number
}

export const getPortfolio = () => api.get<PortfolioOverview>('/ai-picks/overview').then((r) => r.data)

type GenerateResult = {
  ok: boolean
  message: string | null
  universeSize: number
  parsedPicks: number
  savedPicks: number
  skippedByConfidence: number
  skippedByDedupe: number
}

/** Runs Claude over the watchlist — slow (and costs API credit), so allow 3 min. */
export const generatePicks = () =>
  api.post<GenerateResult>('/ai-picks/generate', null, { timeout: 180_000 }).then((r) => {
    const d = r.data
    if (!d.ok) throw new Error(d.message || 'Generation failed')
    return (
      `Saved ${d.savedPicks} new picks · scanned ${d.universeSize}, parsed ${d.parsedPicks}, ` +
      `skipped ${d.skippedByConfidence} (confidence) / ${d.skippedByDedupe} (dedupe)`
    )
  })

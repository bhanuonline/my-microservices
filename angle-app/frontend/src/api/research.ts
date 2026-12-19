import { api } from './client'

// SymbolResearchController — GET /api/research?symbol=HDFCBANK-EQ

export type ResearchReport = {
  symbol: string
  action: string // BUY / SELL / HOLD
  confidence: number // 0-100
  entry: number | null
  stop: number | null
  target: number | null
  reasoning: string
  toolsUsed: string[] | null
  model: string
  durationMs: number
  generatedAt: string
}

/** Claude agent with tool calls — usually 5–10 s, allow 2 min. */
export const research = (symbol: string) =>
  api.get<ResearchReport>('/research', { params: { symbol }, timeout: 120_000 }).then((r) => r.data)

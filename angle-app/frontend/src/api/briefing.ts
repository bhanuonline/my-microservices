import { api } from './client'

// BriefingController — GET /api/briefing/overview, POST /api/briefing/generate

export type Briefing = {
  id: number
  forDate: string // yyyy-MM-dd
  generatedAt: string
  bias: string // BULLISH / BEARISH / NEUTRAL / CAUTIOUS
  summary: string
  keyDrivers: string | null
  model: string | null
}

export type BriefingOverview = { latest: Briefing | null; history: Briefing[] }

export const getBriefing = () => api.get<BriefingOverview>('/briefing/overview').then((r) => r.data)

/** Claude call — allow 2 min. */
export const generateBriefing = () =>
  api
    .post<{ ok: boolean; forDate: string; bias: string; message?: string }>('/briefing/generate', null, { timeout: 120_000 })
    .then((r) => {
      if (!r.data.ok) throw new Error(r.data.message || 'Generation failed')
      return `Briefing for ${r.data.forDate}: ${r.data.bias}`
    })

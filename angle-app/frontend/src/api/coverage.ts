import { api } from './client'

// CandleCoverageController — GET /api/coverage

export type CoverageStatus = 'OK' | 'STALE' | 'OLD' | 'MISSING'

export type CoverageRow = {
  symbol: string
  symbolToken: string
  exchange: string
  intervalType: string // ONE_DAY … ONE_MINUTE, or ALL when the instrument has no candles
  enabled: boolean
  firstDate: string | null // yyyy-MM-dd
  latestDate: string | null
  candleCount: number
  daysBehind: number // 9999 = no data
  status: CoverageStatus
}

export type CoverageOverview = {
  rows: CoverageRow[]
  total: number
  ok: number
  stale: number
  old: number
  missing: number
  today: string
}

export const getCoverage = () => api.get<CoverageOverview>('/coverage').then((r) => r.data)

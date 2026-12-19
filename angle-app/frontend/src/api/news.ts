import { api } from './client'

// NewsHeadlineController — GET /api/news/overview, POST /api/news/refresh

export type Sentiment = 'BULLISH' | 'BEARISH' | 'NEUTRAL'

export type Headline = {
  id: number
  title: string
  url: string
  sourceName: string
  sourceCategory: string
  publishedAt: string
  fetchedAt: string
  sentiment: Sentiment | null
  sector: string | null
  rationale: string | null
  aiTagged: boolean
}

export type NewsFilters = {
  source: string
  sentiment: string
  sector: string
  hours: number
}

export type NewsOverview = {
  headlines: Headline[]
  total24h: number
  bullish: number
  bearish: number
  neutral: number
  sources: { name: string }[]
  refreshSeconds: number
  enabled: boolean
}

export const getNews = (f: NewsFilters) =>
  api
    .get<NewsOverview>('/news/overview', {
      // Empty strings are left out, same as the Thymeleaf form's "All" options.
      params: { source: f.source || undefined, sentiment: f.sentiment || undefined, sector: f.sector || undefined, hours: f.hours }
    })
    .then((r) => r.data)

/** Fetches every RSS feed and AI-tags new headlines — slow, allow 3 min. */
export const refreshNews = () =>
  api
    .post<{ inserted: number; tagged: number }>('/news/refresh', null, { timeout: 180_000 })
    .then((r) => `Fetched ${r.data.inserted} new. Tagged ${r.data.tagged}.`)

/* Shared helpers for the heatmap pages (port of static/js/heatmap-common.js). */
import type { Verdict } from '../../api/heatmap'

export type Colour = [bg: string, fg: string]

export const money = (v: number | null | undefined) =>
  v == null ? '—' : Number(v).toLocaleString('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
export const f1 = (v: number | null | undefined) => (v == null ? '—' : Number(v).toFixed(1))
export const hmDate = (iso: string | null | undefined) =>
  iso ? new Date(`${iso}T00:00:00`).toLocaleDateString('en-IN', { day: 'numeric', month: 'short', year: 'numeric' }) : '—'

// Heat scales [background, text]; the dark steps use white text for contrast.
export const BULL: Colour[] = [['#dcfce7', '#14532d'], ['#86efac', '#14532d'], ['#15803d', '#ffffff'], ['#14532d', '#ffffff']]
export const BEAR: Colour[] = [['#fee2e2', '#7f1d1d'], ['#fca5a5', '#7f1d1d'], ['#b91c1c', '#ffffff'], ['#7f1d1d', '#ffffff']]
export const GREY: Colour = ['#e2e8f0', '#334155']
export const VERDICT: Record<Verdict, Colour> = { STRONG_BUY: BULL[3], BUY: BULL[1], HOLD: GREY, SELL: BEAR[1], STRONG_SELL: BEAR[3] }

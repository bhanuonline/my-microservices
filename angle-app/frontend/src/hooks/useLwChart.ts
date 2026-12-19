import { createChart, DeepPartial, IChartApi, ChartOptions } from 'lightweight-charts'
import { RefObject, useEffect, useRef, useState } from 'react'

/** Theme-aware base colours, read from the app's CSS variables. */
export function lwThemeOptions(el: HTMLElement): DeepPartial<ChartOptions> {
  const css = getComputedStyle(el)
  const v = (name: string, fallback: string) => css.getPropertyValue(name).trim() || fallback
  return {
    layout: { background: { color: 'transparent' }, textColor: v('--muted', '#64748b') },
    grid: { vertLines: { color: 'rgba(148,163,184,.12)' }, horzLines: { color: 'rgba(148,163,184,.12)' } },
    rightPriceScale: { borderColor: v('--border', '#262838') },
    timeScale: { borderColor: v('--border', '#262838') }
  }
}

/**
 * Create a lightweight-charts instance in `ref` once, sized to its container
 * (autoSize), and remove it on unmount. `setup` adds series; whatever it
 * returns is handed back so callers can setData later.
 *
 *   const { chart, parts } = useLwChart(ref, { height: 320 }, (c) => ({ line: c.addLineSeries() }))
 */
export function useLwChart<P>(
  ref: RefObject<HTMLDivElement>,
  options: DeepPartial<ChartOptions>,
  setup: (chart: IChartApi) => P
): { chart: IChartApi | null; parts: P | null } {
  const [state, setState] = useState<{ chart: IChartApi | null; parts: P | null }>({ chart: null, parts: null })
  const setupRef = useRef(setup)
  const optsRef = useRef(options)

  useEffect(() => {
    const el = ref.current
    if (!el) return
    const base = lwThemeOptions(el)
    const o = optsRef.current
    const chart = createChart(el, {
      ...base,
      ...o,
      autoSize: true,
      layout: { ...base.layout, ...o.layout },
      grid: { ...base.grid, ...o.grid },
      rightPriceScale: { ...base.rightPriceScale, ...o.rightPriceScale },
      timeScale: { ...base.timeScale, ...o.timeScale }
    })
    setState({ chart, parts: setupRef.current(chart) })
    return () => {
      setState({ chart: null, parts: null })
      chart.remove()
    }
  }, [ref])

  return state
}

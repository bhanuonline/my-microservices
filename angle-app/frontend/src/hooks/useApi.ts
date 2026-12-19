import { useCallback, useEffect, useRef, useState } from 'react'

type Options = {
  /** Re-fetch every N ms (silently — `loading` stays false after the first load). */
  pollMs?: number
}

/**
 * Fetch on mount, optional polling, manual `reload()`.
 *
 *   const { data, loading, error, reload } = useApi(getDashboardSummary, { pollMs: 30_000 })
 *
 * Pass a stable fetcher (a module-level function, or useCallback) — a new
 * function identity triggers a new fetch.
 */
export function useApi<T>(fetcher: () => Promise<T>, { pollMs }: Options = {}) {
  const [data, setData] = useState<T | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [loading, setLoading] = useState(true)
  const alive = useRef(true)

  const load = useCallback(
    (silent: boolean) => {
      if (!silent) setLoading(true)
      return fetcher()
        .then((d) => {
          if (!alive.current) return
          setData(d)
          setError(null)
        })
        .catch((e) => {
          if (alive.current) setError(e?.response?.data?.error ?? e?.message ?? 'Request failed')
        })
        .finally(() => {
          if (alive.current) setLoading(false)
        })
    },
    [fetcher]
  )

  useEffect(() => {
    alive.current = true
    load(false)
    const id = pollMs ? window.setInterval(() => load(true), pollMs) : undefined
    return () => {
      alive.current = false
      if (id) window.clearInterval(id)
    }
  }, [load, pollMs])

  const reload = useCallback(() => load(true), [load])
  return { data, loading, error, reload }
}

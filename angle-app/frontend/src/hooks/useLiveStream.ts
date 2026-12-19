import { useEffect, useRef, useState } from 'react'

export type StreamStatus = 'connecting' | 'open' | 'closed'

type Handlers = Partial<Record<'hello' | 'tick' | 'candle', (data: any) => void>>

/**
 * Subscribe to Spring's SSE feed (GET /api/live/stream → LiveStreamService).
 *
 *   const status = useLiveStream(['99926000'], { tick: (t) => ... })
 *
 * EventSource sends the session cookie automatically (same origin), so no
 * token plumbing is needed. The browser reconnects on its own after drops.
 * Handlers are read through a ref, so passing inline functions is fine.
 * Ready for the live/* pages (migration wave 4).
 */
export function useLiveStream(tokens: string[], handlers: Handlers): StreamStatus {
  const [status, setStatus] = useState<StreamStatus>('connecting')
  const handlersRef = useRef(handlers)
  handlersRef.current = handlers
  const key = tokens.join(',')

  useEffect(() => {
    const qs = key ? '?' + key.split(',').map((t) => `token=${encodeURIComponent(t)}`).join('&') : ''
    const es = new EventSource(`/api/live/stream${qs}`, { withCredentials: true })
    setStatus('connecting')
    es.onopen = () => setStatus('open')
    es.onerror = () => setStatus(es.readyState === EventSource.CLOSED ? 'closed' : 'connecting')
    for (const name of ['hello', 'tick', 'candle'] as const) {
      es.addEventListener(name, (e) => {
        const fn = handlersRef.current[name]
        if (!fn) return
        try {
          fn(JSON.parse((e as MessageEvent).data))
        } catch {
          fn((e as MessageEvent).data)
        }
      })
    }
    return () => es.close()
  }, [key])

  return status
}

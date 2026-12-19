import { useRef, useState } from 'react'
import { useLiveStream } from '../../hooks/useLiveStream'
import './live-ticker.css'

/** React port of templates/live/ticker.html — every tick on GET /api/live/stream. */

type Tick = { token: string; name?: string; ltp: number; ts: number; change?: number; changePct?: number }
type Card = Tick & { dir: '' | 'up' | 'down'; flash: '' | 'flash-up' | 'flash-down' }

const fmt = (n: number) => new Intl.NumberFormat('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 }).format(n)
const fmtSigned = (n: number) => (n > 0 ? '+' : '') + fmt(n)

export default function LiveTickerPage() {
  const [cards, setCards] = useState<Record<string, Card>>({})
  const flashTimers = useRef<Record<string, number>>({})

  const status = useLiveStream([], {
    tick: (t: Tick) => {
      if (!t || !t.token) return
      setCards((prev) => {
        const old = prev[t.token]
        const dir: Card['dir'] = !old ? '' : t.ltp > old.ltp ? 'up' : t.ltp < old.ltp ? 'down' : old.dir
        const flash: Card['flash'] = !old ? '' : t.ltp > old.ltp ? 'flash-up' : t.ltp < old.ltp ? 'flash-down' : old.flash
        // Keep a name that resolved earlier if this tick lacks one.
        const name = t.name && t.name !== t.token ? t.name : old?.name
        return { ...prev, [t.token]: { ...t, name, dir, flash } }
      })
      window.clearTimeout(flashTimers.current[t.token])
      flashTimers.current[t.token] = window.setTimeout(
        () => setCards((prev) => (prev[t.token] ? { ...prev, [t.token]: { ...prev[t.token], flash: '' } } : prev)),
        700
      )
    }
  })

  const pill = status === 'open' ? { cls: 'on', text: 'Connected' } : status === 'closed' ? { cls: 'off', text: 'Disconnected' } : { cls: '', text: 'Connecting…' }
  const tokens = Object.keys(cards) // numeric token keys iterate in ascending order

  return (
    <div className="lt-page">
      <div className="head">
        <div>
          <h1>Live Ticker</h1>
          <p>Real-time prices pushed via Server-Sent Events. No polling.</p>
        </div>
        <div className={`status-pill ${pill.cls}`}>
          <span className="dot" />
          <span>{pill.text}</span>
        </div>
      </div>

      <div className="grid">
        {tokens.length === 0 ? (
          <div className="waiting">Waiting for first tick… (during market hours the grid populates within seconds)</div>
        ) : (
          tokens.map((tok) => {
            const c = cards[tok]
            const chgCls = c.change == null ? '' : c.change > 0 ? 'up' : c.change < 0 ? 'down' : ''
            return (
              <div key={tok} className={`card ${c.dir} ${c.flash}`}>
                <div className="sym">{c.name ?? 'Unknown'}</div>
                <div className="name">token {tok}</div>
                <div className={`ltp ${c.dir}`}>{fmt(c.ltp)}</div>
                <div className="chg-row">
                  {c.change != null && c.changePct != null && (
                    <span className={`chg ${chgCls}`}>{fmtSigned(c.change)} ({fmtSigned(c.changePct)}%)</span>
                  )}
                </div>
                <div className="meta">
                  <span>updated just now</span>
                  <span className="n">{new Date(c.ts).toLocaleTimeString()}</span>
                </div>
              </div>
            )
          })
        )}
      </div>

      <div className="footer-note">
        Backed by <code>GET /api/live/stream</code> — an SSE endpoint that fans out ticks + closed candles from Angel's WebSocket feed.
        Rows appear on the first tick per instrument. Cards flash green/red on price change.
      </div>
    </div>
  )
}

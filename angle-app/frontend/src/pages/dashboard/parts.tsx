import { ReactNode } from 'react'

/* Small building blocks that reproduce the dashboard.css markup (lm-*). */

export const I = {
  app: '<rect x="2" y="3" width="20" height="14" rx="2"/><line x1="8" y1="21" x2="16" y2="21"/><line x1="12" y1="17" x2="12" y2="21"/>',
  broker: '<path d="M2 12 L12 3 L22 12"/><path d="M4 10v10h16V10"/>',
  cache: '<ellipse cx="12" cy="5" rx="8" ry="3"/><path d="M4 5v14a8 3 0 0 0 16 0V5"/>',
  warmer: '<path d="M12 2v2M12 20v2M4 12H2M22 12h-2M5 5l1.5 1.5M17.5 17.5L19 19M5 19l1.5-1.5M17.5 6.5L19 5"/><circle cx="12" cy="12" r="5"/>',
  market: '<rect x="3" y="4" width="18" height="18" rx="2"/><line x1="16" y1="2" x2="16" y2="6"/><line x1="8" y1="2" x2="8" y2="6"/><line x1="3" y1="10" x2="21" y2="10"/>',
  bias: '<circle cx="12" cy="12" r="3"/><path d="M19.4 15a1.7 1.7 0 0 0 .3 1.9l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.7 1.7 0 0 0-1.9-.3 1.7 1.7 0 0 0-1 1.5V21a2 2 0 1 1-4 0v-.1a1.7 1.7 0 0 0-1-1.6 1.7 1.7 0 0 0-1.9.3l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1a1.7 1.7 0 0 0 .3-1.9 1.7 1.7 0 0 0-1.5-1H3a2 2 0 1 1 0-4h.1a1.7 1.7 0 0 0 1.5-1"/>',
  trading: '<line x1="12" y1="1" x2="12" y2="23"/><path d="M17 5H9.5a3.5 3.5 0 0 0 0 7h5a3.5 3.5 0 0 1 0 7H6"/>',
  db: '<ellipse cx="12" cy="5" rx="8" ry="3"/><path d="M4 5v6a8 3 0 0 0 16 0V5"/><path d="M4 11v6a8 3 0 0 0 16 0v-6"/>',
  alerts: '<path d="M6 8a6 6 0 0 1 12 0c0 7 3 9 3 9H3s3-2 3-9"/><path d="M10.3 21a1.8 1.8 0 0 0 3.4 0"/>',
  modules: '<rect x="3" y="3" width="7" height="7"/><rect x="14" y="3" width="7" height="7"/><rect x="14" y="14" width="7" height="7"/><rect x="3" y="14" width="7" height="7"/>',
  reports: '<path d="M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z"/><path d="M14 2v6h6M16 13H8M16 17H8M10 9H8"/>',
  paper: '<path d="M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z"/><polyline points="14 2 14 8 20 8"/><line x1="9" y1="13" x2="15" y2="13"/><line x1="9" y1="17" x2="15" y2="17"/>',
  backtest: '<path d="M3 3v18h18"/><path d="M7 17l3-6 4 4 4-8"/>',
  logs: '<path d="M4 4h16v4H4z"/><path d="M4 10h16v4H4z"/><path d="M4 16h16v4H4z"/><circle cx="7" cy="6" r=".5" fill="currentColor"/><circle cx="7" cy="12" r=".5" fill="currentColor"/><circle cx="7" cy="18" r=".5" fill="currentColor"/>',
  grid: '<rect x="3" y="3" width="18" height="18" rx="2"/><line x1="3" y1="9" x2="21" y2="9"/><line x1="9" y1="21" x2="9" y2="9"/>'
}

export function Svg({ markup, width = 2 }: { markup: string; width?: number }) {
  return (
    <svg
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth={width}
      strokeLinecap="round"
      strokeLinejoin="round"
      dangerouslySetInnerHTML={{ __html: markup }}
    />
  )
}

export type Badge = 'ok' | 'warn' | 'bad' | 'off'
export type Tone = 'good' | 'bad' | 'off' | ''

export function Metric({ k, v, tone = '', small }: { k: string; v: ReactNode; tone?: Tone; small?: boolean }) {
  return (
    <div className="lm-svc-metric">
      <span className="k">{k}</span>
      <span className={`v ${tone}`.trim()} style={small ? { fontSize: 10.5 } : undefined}>
        {v}
      </span>
    </div>
  )
}

export function ServiceCard(props: {
  name: string
  color: 'blue' | 'green' | 'orange' | 'purple' | 'pink' | 'cyan'
  icon: string
  badge: Badge
  badgeText: ReactNode
  span2?: boolean
  /** Extra class on the card (e.g. bt-card-off). */
  className?: string
  /** Buttons rendered in the card's .card-actions row. */
  actions?: ReactNode
  children: ReactNode
}) {
  return (
    <div
      className={`lm-svc c-${props.color} ${props.className ?? ''}`.trim()}
      style={props.span2 ? { gridColumn: 'span 2' } : undefined}
    >
      <div className="lm-svc-top">
        <div className="lm-svc-icon">
          <Svg markup={props.icon} />
        </div>
        <div className="lm-svc-name">{props.name}</div>
        <span className={`lm-svc-badge ${props.badge}`}>
          <span className="dot" />
          <span>{props.badgeText}</span>
        </span>
      </div>
      <div className="lm-svc-metrics">{props.children}</div>
      {props.actions && <div className="card-actions">{props.actions}</div>}
    </div>
  )
}

export const onOff = (b: boolean, on = 'ON', off = 'OFF') => (b ? on : off)
export const toneOf = (b: boolean): Tone => (b ? 'good' : 'off')
export const inr = (n: number) => '₹' + n.toLocaleString('en-IN')
export const num = (n: number) => n.toLocaleString('en-IN')

export function fmtDateTime(iso: string) {
  const d = new Date(iso)
  return d.toLocaleString('en-GB', { day: '2-digit', month: 'short', year: 'numeric', hour: '2-digit', minute: '2-digit', hour12: false })
}
export function fmtTime(iso: string) {
  return new Date(iso).toLocaleTimeString('en-GB', { hour: '2-digit', minute: '2-digit', hour12: false })
}

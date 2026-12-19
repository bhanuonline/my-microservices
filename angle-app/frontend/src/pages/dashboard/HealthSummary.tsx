import { DashboardSummary } from '../../api/dashboard'
import { Svg } from './parts'

type Hc = DashboardSummary['healthCounts']

const KPI = [
  { cls: 'total', tag: 'TOTAL', label: 'Total Services', color: 'var(--lm-faint)', value: (h: Hc) => h.total,
    icon: '<rect x="3" y="3" width="7" height="9" rx="1.5"/><rect x="14" y="3" width="7" height="5" rx="1.5"/><rect x="14" y="12" width="7" height="9" rx="1.5"/><rect x="3" y="16" width="7" height="5" rx="1.5"/>',
    trend: { pts: '0,30 25,25 50,28 75,20 100,22 125,15 150,18 175,10 200,12', stroke: 'var(--lm-primary)' } },
  { cls: 'healthy', tag: 'HEALTHY', label: 'Healthy', color: 'var(--lm-good)', value: (h: Hc) => h.healthy,
    icon: '<polyline points="20 6 9 17 4 12"/>',
    trend: { pts: '0,25 25,20 50,22 75,15 100,17 125,10 150,12 175,8 200,10', stroke: 'var(--lm-good)' } },
  { cls: 'warn', tag: 'WARN', label: 'Warning', color: 'var(--lm-warn)', value: (h: Hc) => h.warning,
    icon: '<path d="M12 2 L2 21 H22 Z"/><line x1="12" y1="10" x2="12" y2="14"/><line x1="12" y1="17" x2="12" y2="17.01"/>',
    trend: { pts: '0,20 25,18 50,25 75,20 100,15 125,18 150,10 175,15 200,12', stroke: 'var(--lm-warn)' } },
  { cls: 'bad', tag: 'CRITICAL', label: 'Critical', color: 'var(--lm-bad)', value: (h: Hc) => h.critical,
    icon: '<circle cx="12" cy="12" r="9"/><line x1="9" y1="9" x2="15" y2="15"/><line x1="15" y1="9" x2="9" y2="15"/>',
    trend: null }
]

const C = 314 // ≈ 2π·50, same constant as the Thymeleaf donut

function Donut({ h }: { h: Hc }) {
  const seg = (n: number) => (h.total ? (n * C) / h.total : 0)
  const arcs = [
    { n: h.healthy, color: 'var(--lm-good)', offset: 0 },
    { n: h.warning, color: 'var(--lm-warn)', offset: -seg(h.healthy) },
    { n: h.critical, color: 'var(--lm-bad)', offset: -seg(h.healthy + h.warning) }
  ]
  return (
    <div className="lm-donut-card">
      <div className="lm-donut-ring">
        <svg width="120" height="120" viewBox="0 0 120 120" style={{ transform: 'rotate(-90deg)' }}>
          <circle cx="60" cy="60" r="50" fill="none" stroke="var(--lm-hair)" strokeWidth="10" />
          {arcs.map((a) => (
            <circle key={a.color} cx="60" cy="60" r="50" fill="none" stroke={a.color} strokeWidth="10"
              strokeLinecap="round" strokeDasharray={`${seg(a.n)} ${C}`} strokeDashoffset={a.offset} />
          ))}
        </svg>
        <div className="lm-donut-mid">
          <b>{h.total}</b>
          <span>services</span>
        </div>
      </div>
      <div className="lm-donut-legend">
        <div className="lm-donut-key"><i style={{ background: 'var(--lm-good)' }} />Healthy <b>{h.healthy}</b></div>
        <div className="lm-donut-key"><i style={{ background: 'var(--lm-warn)' }} />Warning <b>{h.warning}</b></div>
        <div className="lm-donut-key"><i style={{ background: 'var(--lm-bad)' }} />Critical <b>{h.critical}</b></div>
      </div>
    </div>
  )
}

export default function HealthSummary({ h }: { h: Hc }) {
  return (
    <div className="lm-kpi-row">
      {KPI.map((k) => (
        <div key={k.cls} className={`lm-kpi ${k.cls}`}>
          <div className="lm-kpi-top">
            <div className="lm-kpi-icon"><Svg markup={k.icon} /></div>
            <span style={{ fontSize: 11, color: k.color, fontWeight: 600 }}>{k.tag}</span>
          </div>
          <div className="lm-kpi-label">{k.label}</div>
          <div className="lm-kpi-value" style={k.cls === 'total' ? undefined : { color: k.color }}>{k.value(h)}</div>
          {k.trend && (
            <svg className="lm-kpi-trend" viewBox="0 0 200 40" preserveAspectRatio="none">
              <polyline points={k.trend.pts} fill="none" stroke={k.trend.stroke} strokeWidth="2" />
            </svg>
          )}
        </div>
      ))}
      <Donut h={h} />
    </div>
  )
}

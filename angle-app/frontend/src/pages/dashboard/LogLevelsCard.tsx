import { DashboardSummary, setLogLevel } from '../../api/dashboard'
import { ActionButton } from '../../components/actions'
import { I, Svg } from './parts'

type Logs = DashboardSummary['logs']

const ORB = 'com.angle.trading.orb'

/**
 * Runtime log levels, one row per managed package, one button per level.
 * Port of fragments loggingCard. Changes apply immediately and reset on restart.
 */
export default function LogLevelsCard({ logs }: { logs: Logs }) {
  return (
    <div className="lm-svc c-orange">
      <div className="lm-svc-top">
        <div className="lm-svc-icon">
          <Svg markup={I.logs} />
        </div>
        <div className="lm-svc-name">Log Levels</div>
        <span className="lm-svc-badge ok">
          <span className="dot" />
          <span>Runtime</span>
        </span>
      </div>

      <div className="lm-svc-metrics log-rows">
        {logs.packages.map((pkg) => {
          const current = logs.levels[pkg]
          return (
            <div key={pkg} className="log-row">
              <div className="log-row-head">
                <span className="log-row-name">{logs.labels[pkg] ?? pkg}</span>
                <span className={`log-level-badge lvl-${current?.toLowerCase()}`}>{current}</span>
              </div>
              <div className="log-row-pkg">{pkg}</div>
              <div className="log-row-levels">
                {logs.choices.map((lv) => (
                  <LevelButton key={lv} pkg={pkg} level={lv} active={current === lv} />
                ))}
              </div>
            </div>
          )
        })}
      </div>

      <div className="card-actions" style={{ marginTop: 10 }}>
        <ActionButton run={() => setLogLevel(ORB, 'DEBUG')}>ORB on (DEBUG)</ActionButton>
        <ActionButton run={() => setLogLevel(ORB, 'WARN')} variant="danger">
          ORB quiet (WARN)
        </ActionButton>
      </div>
    </div>
  )
}

function LevelButton({ pkg, level, active }: { pkg: string; level: string; active: boolean }) {
  return (
    <ActionButton
      run={() => setLogLevel(pkg, level)}
      variant="plain"
      className={`log-btn lvl-${level.toLowerCase()} ${active ? 'active' : ''}`}
    >
      {level}
    </ActionButton>
  )
}

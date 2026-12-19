import { Briefing, BriefingOverview, generateBriefing, getBriefing } from '../../api/briefing'
import { ActionButton, ActionProvider } from '../../components/actions'
import PageState from '../../components/PageState'
import { useApi } from '../../hooks/useApi'
import { abbreviate, fmtDateDow, fmtDateLong, fmtDayTime, fmtTime } from '../../lib/format'
import './briefing.css'

/** React port of templates/briefing/index.html (latest pre-market briefing + 30-day history). */
export default function BriefingPage() {
  const { data, error, reload } = useApi(getBriefing)

  return (
    <PageState data={data} error={error} reload={reload} what="briefing">
      {(d) => (
        <ActionProvider onDone={reload}>
          <BriefingView d={d} />
        </ActionProvider>
      )}
    </PageState>
  )
}

function BriefingView({ d }: { d: BriefingOverview }) {
  return (
    <>
      <div className="br-head">
        <div>
          <h1>Pre-Market Briefing</h1>
          <p className="sub">Auto-generated at 08:30 IST every trading day · combines global markets + AI-tagged news</p>
        </div>
        <ActionButton
          run={generateBriefing}
          variant="plain"
          className="br-btn primary"
          confirm="Generate new briefing? Costs ~$0.02 in Claude API."
        >
          ✨ Generate now
        </ActionButton>
      </div>

      {d.latest ? (
        <Latest b={d.latest} />
      ) : (
        <div className="br-empty">
          No briefing yet. Click <b>✨ Generate now</b> to create one, or wait for tomorrow's 08:30 IST auto-run.
        </div>
      )}

      {d.history.length > 0 && (
        <div className="br-history">
          <h2>History (last 30 briefings)</h2>
          <table>
            <thead>
              <tr>
                <th>Date</th>
                <th>Bias</th>
                <th>Summary preview</th>
                <th>Generated at</th>
              </tr>
            </thead>
            <tbody>
              {d.history.map((b) => (
                <tr key={b.id}>
                  <td>{fmtDateDow(b.forDate)}</td>
                  <td>
                    <span className={`br-bias-badge sm ${b.bias.toLowerCase()}`}>{b.bias}</span>
                  </td>
                  <td>{abbreviate(b.summary, 120)}</td>
                  <td>{fmtDayTime(b.generatedAt)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </>
  )
}

function Latest({ b }: { b: Briefing }) {
  const bias = b.bias.toLowerCase()
  return (
    <div className={`br-latest bias-${bias}`}>
      <div className="br-latest-head">
        <div>
          <div className="br-latest-date">{fmtDateLong(b.forDate)}</div>
          <div className="br-latest-meta">
            Generated {fmtTime(b.generatedAt)} IST · {b.model}
          </div>
        </div>
        <div className={`br-bias-badge ${bias}`}>{b.bias}</div>
      </div>
      {b.keyDrivers != null && (
        <div className="br-drivers">
          <div className="br-drivers-label">🎯 Key drivers</div>
          <pre>{b.keyDrivers}</pre>
        </div>
      )}
      <div className="br-summary">{b.summary}</div>
    </div>
  )
}

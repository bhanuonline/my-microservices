import { FormEvent, useEffect, useRef, useState } from 'react'
import { research, ResearchReport } from '../../api/research'
import { fmt2 } from '../../lib/format'
import './research.css'

const QUICK: [string, string][] = [
  ['HDFCBANK-EQ', 'HDFCBANK'],
  ['RELIANCE-EQ', 'RELIANCE'],
  ['INFY-EQ', 'INFOSYS'],
  ['TCS-EQ', 'TCS'],
  ['ICICIBANK-EQ', 'ICICIBANK']
]

const STEPS = ['Fetching indicators', 'Running backtest', 'Checking news sentiment', 'Synthesising recommendation']
const STEP_MS = 1800

/**
 * React port of templates/research/index.html (Claude symbol research agent).
 * Reports are cached per symbol for this browser tab, like the old page.
 */
export default function ResearchPage() {
  const [symbol, setSymbol] = useState('')
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [report, setReport] = useState<ResearchReport | null>(null)
  const [step, setStep] = useState(0) // how many steps are marked done
  const cache = useRef(new Map<string, ResearchReport>())

  // Cosmetic progress: tick one step every 1.8 s while waiting (the API gives no real progress).
  useEffect(() => {
    if (!loading) return
    setStep(0)
    const id = window.setInterval(() => setStep((s) => Math.min(s + 1, STEPS.length)), STEP_MS)
    return () => window.clearInterval(id)
  }, [loading])

  const analyse = async (raw: string) => {
    const sym = raw.trim().toUpperCase()
    if (!sym || loading) return
    setSymbol(sym)
    setError(null)

    const cached = cache.current.get(sym)
    if (cached) {
      setReport(cached)
      return
    }

    setReport(null)
    setLoading(true)
    try {
      const r = await research(sym)
      cache.current.set(sym, r)
      setReport(r)
    } catch (e: any) {
      const data = e?.response?.data
      setError(typeof data === 'string' && data ? data : e?.message ?? 'Server error')
    } finally {
      setLoading(false)
    }
  }

  const submit = (e: FormEvent) => {
    e.preventDefault()
    analyse(symbol)
  }

  return (
    <div className="research-page">
      <div className="rh">
        <h1>Symbol Research Agent</h1>
        <p>AI-powered analysis using indicators, backtest, and news sentiment. Takes 5–10 seconds.</p>
      </div>

      <form className="search-bar" onSubmit={submit}>
        <input
          type="text"
          placeholder="e.g. HDFCBANK-EQ, RELIANCE-EQ, NIFTY-INDEX"
          value={symbol}
          onChange={(e) => setSymbol(e.target.value)}
        />
        <button type="submit" disabled={loading}>
          &#9654; Analyse
        </button>
      </form>

      <div className="quick">
        <span>Quick:</span>
        {QUICK.map(([sym, label]) => (
          <button key={sym} type="button" className="qbtn" disabled={loading} onClick={() => analyse(sym)}>
            {label}
          </button>
        ))}
      </div>

      {error && <div className="error-box">Error: {error}</div>}

      {loading && (
        <>
          <div className="spinner">
            <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="var(--primary)" strokeWidth="2.5">
              <path d="M12 2v4M12 18v4M4.93 4.93l2.83 2.83M16.24 16.24l2.83 2.83M2 12h4M18 12h4M4.93 19.07l2.83-2.83M16.24 7.76l2.83-2.83" />
            </svg>
            Researching — Claude is calling tools...
          </div>
          <div className="steps">
            {STEPS.map((label, i) => (
              <div key={label} className={`step-item ${i < step ? 'step-done' : ''}`.trim()}>
                <div className="step-dot" />
                {label}
              </div>
            ))}
          </div>
        </>
      )}

      {report && !loading && <ReportCard r={report} />}
    </div>
  )
}

const money = (n: number | null) => (n ? '₹' + fmt2(n) : '—')
const toolLabel = (t: string) => t.replace('get_', '').replace('run_', '').replace('_', ' ')

function ReportCard({ r }: { r: ResearchReport }) {
  // Start the bar at 0 and grow it on the next frame so the CSS width transition runs.
  const [width, setWidth] = useState(0)
  useEffect(() => {
    const id = requestAnimationFrame(() => setWidth(r.confidence))
    return () => cancelAnimationFrame(id)
  }, [r])

  return (
    <div className="rc">
      <div className="rc-top">
        <div>
          <div className={`rc-action ${r.action}`}>{r.action}</div>
          <div className="rc-symbol">{r.symbol}</div>
        </div>
        <div className="rc-conf">
          <div className="num">{r.confidence}%</div>
          <div className="lbl">Confidence</div>
        </div>
      </div>
      <div className="conf-bar">
        <div className={`conf-fill ${r.action}`} style={{ width: `${width}%` }} />
      </div>
      <div className="levels">
        <div className="level entry">
          <div className="lbl">Entry ₹</div>
          <div className="val">{money(r.entry)}</div>
        </div>
        <div className="level stop">
          <div className="lbl">Stop ₹</div>
          <div className="val">{money(r.stop)}</div>
        </div>
        <div className="level tgt">
          <div className="lbl">Target ₹</div>
          <div className="val">{money(r.target)}</div>
        </div>
      </div>
      <div className="reasoning">{r.reasoning}</div>
      <div className="tools-row">
        <span className="tools-lbl">Tools used:</span>
        <div>
          {(r.toolsUsed ?? []).map((t) => (
            <span key={t} className="tool-chip" style={{ marginRight: 4 }}>
              {toolLabel(t)}
            </span>
          ))}
        </div>
      </div>
      <div className="rc-meta">
        Model: {r.model} &nbsp;•&nbsp; {(r.durationMs / 1000).toFixed(1)}s &nbsp;•&nbsp; Generated:{' '}
        {new Date(r.generatedAt).toLocaleTimeString('en-IN')}
      </div>
    </div>
  )
}

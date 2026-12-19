import { RefObject, useCallback, useEffect, useRef, useState } from 'react'
import { Link, useNavigate, useParams, useSearchParams } from 'react-router-dom'
import { AiOpinion, BiasOverview, getAiOpinion, getBiasOverview } from '../../api/bias'
import PageState from '../../components/PageState'
import { apiErrorText } from '../../components/useSubmit'
import { useApi } from '../../hooks/useApi'
import { fmtDateTime } from '../../lib/format'
import { CardsSection, HeroCard, TradePlanCard } from './BiasCards'
import './bias.css'
import './bias-ai.css'

/**
 * React port of templates/bias/dashboard.html.
 *   /app/bias            default instrument
 *   /app/bias/:token     one instrument
 *   ?asOf=2026-09-19T10:30:00   historical snapshot (no auto-refresh)
 */
export default function BiasPage() {
  const { token } = useParams()
  const [params] = useSearchParams()
  const asOf = params.get('asOf')
  const [pollMs, setPollMs] = useState<number | undefined>(undefined)
  const fetcher = useCallback(() => getBiasOverview(token, asOf), [token, asOf])
  const { data, error, reload } = useApi(fetcher, { pollMs })

  useEffect(() => {
    if (!data) return
    setPollMs(data.refreshSeconds > 0 ? data.refreshSeconds * 1000 : undefined)
  }, [data?.refreshSeconds])

  return (
    <div className="bias-page">
      <PageState data={data} error={error} reload={reload} what="the bias sheet">
        {(d) => <Bias d={d} reload={reload} />}
      </PageState>
    </div>
  )
}

function Bias({ d, reload }: { d: BiasOverview; reload: () => void }) {
  const rootRef = useRef<HTMLDivElement>(null)
  const changed = useChangeHighlighter(rootRef, d.currentToken, d)
  const s = d.sheet

  return (
    <div ref={rootRef}>
      <div className="topbar">
        <div>
          <div className="greet-h">Bias Dashboard</div>
          <div className="greet-d n">{fmtDateTime(s.asOf)}</div>
        </div>
        <div className="grow" />
        {d.refreshSeconds > 0 && (
          <div className="refresh-info">
            Auto-refresh
            <br />
            <b>{d.refreshSeconds / 60} min</b>
          </div>
        )}
        <button className="icobtn" onClick={reload} aria-label="Refresh now" title="Refresh now">⟳</button>
      </div>

      {d.historical ? (
        <div className="hist-banner">
          <span>⏱ HISTORICAL SNAPSHOT</span>
          <span className="hist-when">{d.asOfDisplay} IST</span>
          <span className="grow" />
          <Link to={`/bias/${d.currentToken}`} className="hist-btn">← Back to live</Link>
        </div>
      ) : (
        <HistoryPicker token={d.currentToken} />
      )}

      <div className="tickers">
        {d.tickers.map((t) => {
          const chg = t.changePercent
          return (
            <Link
              key={t.symbolToken}
              to={`/bias/${t.symbolToken}`}
              className={`ticker${t.symbolToken === d.currentToken ? ' active' : ''}`}
              title={`${t.exchange} · ${t.symbolToken}`}
            >
              <div className="ticker-name">{t.symbol}</div>
              <div className="ticker-price n">{t.price ?? '—'}</div>
              <div className="ticker-meta">
                {chg != null ? (
                  <span className={`ticker-chg n ${chg >= 0 ? 'up' : 'down'}`}>{chg >= 0 ? `▲ +${chg}` : `▼ ${chg}`}%</span>
                ) : (
                  <span className="ticker-chg">—</span>
                )}
                {t.recommendation === 'LONG-ONLY' ? (
                  <span className="ticker-rec long">LONG · {t.score >= 0 ? '+' : ''}{t.score}</span>
                ) : t.recommendation === 'SHORT-ONLY' ? (
                  <span className="ticker-rec short">SHORT · {t.score}</span>
                ) : (
                  <span className="ticker-rec">{t.recommendation || '—'}</span>
                )}
              </div>
            </Link>
          )
        })}
      </div>

      <HeroCard s={s} />
      <AiCard key={s.symbolToken} token={s.symbolToken} />
      {s.tradePlan && <TradePlanCard p={s.tradePlan} />}
      <CardsSection d={d} />

      <p className="foot">
        Pre-market cues (GIFT Nifty, Dow) and options context (PCR, Max Pain) are not yet fetched — coming in later
        phases. Raw JSON: <code>/api/bias/sheet</code> · <code>/api/bias/all</code>.
      </p>

      <div className={`change-note${changed > 0 ? ' show' : ''}`}>
        ⚡ Changed since last refresh: <b>{changed}</b>
      </div>
    </div>
  )
}

/** "Review a past moment" — defaults to one hour ago, like the old page. */
function HistoryPicker({ token }: { token: string }) {
  const navigate = useNavigate()
  const [value, setValue] = useState(() => {
    const d = new Date(Date.now() - 60 * 60 * 1000)
    const p = (n: number) => String(n).padStart(2, '0')
    return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}T${p(d.getHours())}:${p(d.getMinutes())}`
  })
  const go = () => {
    if (!value) return
    const v = value.length === 16 ? `${value}:00` : value // backend parser wants seconds
    navigate(`/bias/${token}?asOf=${encodeURIComponent(v)}`)
  }
  return (
    <div className="hist-picker">
      <label>Review a past moment:</label>
      <input type="datetime-local" value={value} onChange={(e) => setValue(e.target.value)} />
      <button type="button" onClick={go}>View that snapshot</button>
      <span className="hint">Bias, indicators &amp; zones as of the chosen time.</span>
    </div>
  )
}

/** On-demand LLM opinion of the current sheet. */
function AiCard({ token }: { token: string }) {
  const [busy, setBusy] = useState(false)
  const [op, setOp] = useState<AiOpinion | null>(null)
  const [err, setErr] = useState<string | null>(null)

  const run = async () => {
    setBusy(true)
    setErr(null)
    try {
      setOp(await getAiOpinion(token))
    } catch (e) {
      setErr(`Failed: ${apiErrorText(e)}`)
    } finally {
      setBusy(false)
    }
  }

  return (
    <section className="ai-card">
      <div className="ai-head">
        <div>
          <div className="ai-title">🤖 AI Opinion</div>
          <div className="ai-sub">On-demand analysis by Claude. Cached 5 min per snapshot.</div>
        </div>
        <button type="button" className="ai-btn" disabled={busy} onClick={run}>
          {busy ? 'Thinking…' : op || err ? 'Refresh AI Opinion' : 'Get AI Opinion'}
        </button>
      </div>
      {op && (
        <div className="ai-body" style={{ display: 'block' }}>
          <div className="ai-action-row">
            <span className={`ai-action ${(op.action || '').toLowerCase()}`}>{op.action}</span>
            <span className="ai-confidence">{op.confidence || ''} confidence{op.cached ? ' · cached' : ''}</span>
            <span className="ai-model">{op.model || ''}</span>
          </div>
          <p className="ai-rationale">{op.rationale || ''}</p>
          <ul className="ai-keys">
            {(op.keyPoints || []).map((k, i) => (
              <li key={i}>{k}</li>
            ))}
          </ul>
          <div className="ai-disclaimer">⚠️ AI opinions are not financial advice. Verify before trading.</div>
        </div>
      )}
      {err && <div className="ai-error" style={{ display: 'block' }}>{err}</div>}
    </section>
  )
}

/**
 * Port of the old "change highlighter": after each load, read the text of every
 * [data-track] cell, compare with the previous snapshot for this instrument
 * (sessionStorage), flash the cells that changed. Returns how many changed
 * (0 once the note has faded).
 */
function useChangeHighlighter(rootRef: RefObject<HTMLElement>, token: string, stamp: unknown) {
  const [count, setCount] = useState(0)
  useEffect(() => {
    const root = rootRef.current
    if (!root) return
    const KEY = `bias-snapshot:${token || 'default'}`
    const cells = Array.from(root.querySelectorAll<HTMLElement>('[data-track]'))
    const current: Record<string, string> = {}
    cells.forEach((el) => (current[el.dataset.track!] = (el.innerText || '').trim().replace(/\s+/g, ' ')))

    let previous: Record<string, string> | null = null
    try {
      previous = JSON.parse(sessionStorage.getItem(KEY) || 'null')
    } catch {
      /* ignore */
    }
    try {
      sessionStorage.setItem(KEY, JSON.stringify(current))
    } catch {
      /* ignore */
    }
    if (!previous) return

    const changed = cells.filter((el) => {
      const k = el.dataset.track!
      return previous![k] !== undefined && previous![k] !== current[k]
    })
    if (!changed.length) return
    changed.forEach((el) => el.classList.add('changed'))
    setCount(changed.length)
    const t1 = window.setTimeout(() => changed.forEach((el) => el.classList.remove('changed')), 4200)
    const t2 = window.setTimeout(() => setCount(0), 5000)
    return () => {
      window.clearTimeout(t1)
      window.clearTimeout(t2)
    }
  }, [stamp, token])
  return count
}

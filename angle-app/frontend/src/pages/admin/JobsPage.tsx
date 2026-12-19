import { useCallback, useEffect, useState } from 'react'
import { cancelJob, getJobDetail, getJobHistory, getJobStatus, JobRun, JobRunDetail, JobStatus, retryJob, runAllJobs, runSingleJob } from '../../api/admin'
import { getChartInstruments } from '../../api/live'
import { ActionButton, ActionProvider } from '../../components/actions'
import PageState from '../../components/PageState'
import { useApi } from '../../hooks/useApi'
import './jobs.css'

/**
 * React port of templates/jobs/index.html — candle backfill jobs.
 * Polls /api/jobs/status every second while a job runs and shows the server's
 * real progress (the classic page animated a simulated percentage).
 */

const time = (d: string | null) => (d ? new Date(d).toLocaleTimeString('en-IN', { hour: '2-digit', minute: '2-digit' }) : '—')
const dayTime = (d: string) => new Date(d).toLocaleString('en-IN', { day: '2-digit', month: 'short', hour: '2-digit', minute: '2-digit', hour12: false })
const shortDate = (d: string | null) => (d ? new Date(d).toLocaleDateString('en-GB', { day: '2-digit', month: 'short', year: '2-digit' }) : '—')
const secs = (s: number) => (s < 60 ? `${s}s` : `${Math.floor(s / 60)}m ${s % 60}s`)

function pctColor(pct: number, status: string) {
  if (status === 'FAILED') return 'var(--bad)'
  if (status === 'CANCELLED') return 'var(--warn)'
  if (status === 'COMPLETED' || pct >= 100) return 'var(--good)'
  return pct < 30 ? 'var(--primary)' : pct < 60 ? '#f59e0b' : pct < 90 ? '#84cc16' : '#22c55e'
}

export default function JobsPage() {
  const fetcher = useCallback(() => Promise.all([getJobHistory(), getJobStatus()]), [])
  const { data, error, reload } = useApi(fetcher)
  const { data: instruments } = useApi(getChartInstruments)
  const [status, setStatus] = useState<JobStatus | null>(null)
  const [detail, setDetail] = useState<number | null>(null)

  const running = (status ?? data?.[1])?.status === 'RUNNING'

  // Poll while running; when it stops, refresh the history once.
  useEffect(() => {
    if (!running) return
    const iv = window.setInterval(async () => {
      try {
        const s = await getJobStatus()
        setStatus(s)
        if (s.status !== 'RUNNING') reload()
      } catch {
        /* keep polling */
      }
    }, 1000)
    return () => window.clearInterval(iv)
  }, [running, reload])

  // After a start/retry/cancel: re-read status (starts polling) and history.
  const after = useCallback(() => {
    getJobStatus().then(setStatus).catch(() => undefined)
    reload()
  }, [reload])

  return (
    <div className="jb-page">
      <div className="jb-head">
        <div>
          <h1>Candle History Jobs</h1>
          <p className="sub">Backfill, monitor and retry candle data saves across all instruments.</p>
        </div>
      </div>

      <ActionProvider onDone={after}>
        <PageState data={data} error={error} reload={reload} what="jobs">
          {([history, initial]) => {
            const s = status ?? initial
            const live = history.find((r) => r.id === s.runId)
            return (
              <>
                <StatusCard s={s} />
                <Triggers instruments={instruments ?? []} />
                <div className="jb-section-title" style={{ marginTop: 28 }}>Run History</div>
                {!history.length ? (
                  <div className="jb-empty">No runs yet. Click a button above to start the first backfill.</div>
                ) : (
                  <div className="jb-table-wrap">
                    <table className="jb-table">
                      <thead>
                        <tr>
                          <th>#</th><th>Trigger</th><th>Job</th><th>Stock</th><th>Started</th><th>Candle Range</th>
                          <th className="num">Duration</th><th className="num">Stocks</th><th className="num">Fetched</th><th>Status</th><th />
                        </tr>
                      </thead>
                      <tbody>
                        {history.map((r) => (
                          <HistoryRow key={r.id} r={r} live={r === live && s.status === 'RUNNING' ? s : null} onDetail={() => setDetail(r.id)} />
                        ))}
                      </tbody>
                    </table>
                  </div>
                )}
              </>
            )
          }}
        </PageState>
      </ActionProvider>

      {detail != null && <DetailModal runId={detail} onClose={() => setDetail(null)} />}
    </div>
  )
}

function StatusCard({ s }: { s: JobStatus }) {
  const isRunning = s.status === 'RUNNING'
  return (
    <div className="jb-status-card">
      <div className="jb-section-title" style={{ marginBottom: 12 }}>Current Status</div>
      <div className="jb-status-row">
        <span className={`jb-dot ${(s.status || 'idle').toLowerCase()}`} />
        <span className="jb-status-label">{s.status || 'IDLE'}</span>
        <span className="jb-status-meta">
          {isRunning
            ? `Started ${time(s.startedAt)} · ${s.elapsedSec || 0}s elapsed · ${s.doneCount}/${s.totalCount} stocks · ${Math.round(s.pctComplete || 0)}%`
            : s.runId ? `Run #${s.runId} ${(s.status || '').toLowerCase()}` : 'No job running'}
        </span>
        <span className="spacer" />
        {isRunning && s.currentStock && <span className="muted small">⬡ {s.currentStock}</span>}
        {isRunning && <ActionButton variant="plain" className="jb-btn jb-btn-danger" run={cancelJob}>■ Cancel</ActionButton>}
      </div>
    </div>
  )
}

function Triggers({ instruments }: { instruments: { symbolToken: string; symbol: string; exchange: string }[] }) {
  const [token, setToken] = useState('')
  const [iv, setIv] = useState('ALL')
  const [lookback, setLookback] = useState('730')
  const started = (id: number) => `Job started (run #${id})`
  return (
    <div className="jb-triggers">
      <div className="jb-trigger-group">
        <div className="jb-section-title">Run All Instruments</div>
        <div className="jb-btn-row">
          <ActionButton variant="plain" className="jb-btn jb-btn-primary" run={async () => started(await runAllJobs('ALL'))}>▶ All Intervals</ActionButton>
          <ActionButton variant="plain" className="jb-btn" run={async () => started(await runAllJobs('1D'))}>▶ Daily (1D)</ActionButton>
          <ActionButton variant="plain" className="jb-btn" run={async () => started(await runAllJobs('INTRADAY'))}>▶ Intraday (5m/15m/1h)</ActionButton>
        </div>
      </div>
      <div className="jb-trigger-group">
        <div className="jb-section-title">Run Single Stock</div>
        <div className="jb-single-row">
          <select className="jb-select" value={token} onChange={(e) => setToken(e.target.value)}>
            <option value="">Select stock…</option>
            {instruments.map((i) => <option key={i.symbolToken} value={i.symbolToken}>{i.symbol} ({i.exchange})</option>)}
          </select>
          <select className="jb-select" value={iv} onChange={(e) => setIv(e.target.value)}>
            <option value="ALL">All intervals</option>
            <option value="1D">Daily (1D)</option>
            <option value="INTRADAY">Intraday (5m/15m/1h)</option>
            <option value="5M">5 Min</option>
            <option value="15M">15 Min</option>
            <option value="1H">1 Hour</option>
          </select>
          <input type="number" className="jb-input" placeholder="Lookback days" value={lookback} onChange={(e) => setLookback(e.target.value)} style={{ width: 120 }} />
          <ActionButton variant="plain" className="jb-btn jb-btn-primary" run={async () => {
            if (!token) throw new Error('Select a stock first.')
            return started(await runSingleJob(token, iv, Number(lookback) || undefined))
          }}>▶ Run</ActionButton>
        </div>
      </div>
    </div>
  )
}

function HistoryRow({ r, live, onDetail }: { r: JobRun; live: JobStatus | null; onDetail: () => void }) {
  const done = live ? live.doneCount : r.doneCount
  const total = live ? live.totalCount : r.totalCount
  const status = live ? live.status : r.status
  const pct = live ? Math.round(live.pctComplete || 0) : total > 0 ? Math.floor((r.doneCount * 100) / total) : 0
  const durSec = live ? live.elapsedSec : r.endedAt ? Math.round((new Date(r.endedAt).getTime() - new Date(r.startedAt).getTime()) / 1000) : null
  const color = pctColor(pct, status)
  return (
    <tr className="jb-row">
      <td className="mono muted">{r.id}</td>
      <td><span className="jb-trigger">{r.triggerType}</span></td>
      <td className="muted">{r.jobName}</td>
      <td className="muted small">{r.targetToken ?? '—'}</td>
      <td className="mono small">{dayTime(r.startedAt)}</td>
      <td className="mono small">{r.candleFrom && r.candleTo ? `${shortDate(r.candleFrom)} → ${shortDate(r.candleTo)}` : '—'}</td>
      <td className="num mono small">{durSec == null ? '…' : secs(durSec)}</td>
      <td className="num">{done}/{total}</td>
      <td className="num mono">{live ? live.candlesSaved : r.totalSaved}</td>
      <td>
        <div className="jb-inline-progress">
          <div className={`jb-inline-bar ${status.toLowerCase()}`} style={{ width: `${pct}%`, background: live ? color : undefined }} />
          <span className="jb-inline-label">
            <b style={live ? { color } : undefined}>{pct}%</b>
            &nbsp;
            <span style={{ fontWeight: 400, fontSize: 10 }}>
              {status} · {done}/{total}{(live ? live.failedCount : r.failedCount) > 0 ? ` (${live ? live.failedCount : r.failedCount}F)` : ''}
              {live?.currentStock ? ` · ${live.currentStock}` : ''}
            </span>
          </span>
        </div>
      </td>
      <td>
        {!live && (r.failedCount > 0 || r.status === 'CANCELLED') && (
          <ActionButton variant="plain" className="jb-btn jb-btn-small" run={async () => `Retry started (run #${await retryJob(r.id)})`}>↻ Retry</ActionButton>
        )}
        <button type="button" className="jb-btn jb-btn-small jb-btn-ghost" onClick={onDetail}>Detail</button>
      </td>
    </tr>
  )
}

function DetailModal({ runId, onClose }: { runId: number; onClose: () => void }) {
  const fetcher = useCallback(() => getJobDetail(runId), [runId])
  const { data, error, reload } = useApi(fetcher)
  return (
    <div className="jb-modal-backdrop" onClick={(e) => e.target === e.currentTarget && onClose()}>
      <div className="jb-modal">
        <div className="jb-modal-head">
          <span>Run #{runId} — Instrument Detail</span>
          <button type="button" className="jb-btn jb-btn-ghost" onClick={onClose}>✕</button>
        </div>
        <div className="jb-modal-body">
          <PageState data={data} error={error} reload={reload} what="run detail">
            {(rows) => (!rows.length ? <>No detail records.</> : <DetailTable rows={rows} />)}
          </PageState>
        </div>
      </div>
    </div>
  )
}

function DetailTable({ rows }: { rows: JobRunDetail[] }) {
  return (
    <table className="jb-table">
      <thead>
        <tr><th>Symbol</th><th>Status</th><th>Candle Range</th><th className="num">Saved</th><th className="num">Duration</th><th>Error</th></tr>
      </thead>
      <tbody>
        {rows.map((r) => (
          <tr key={r.id}>
            <td><b>{r.symbol || r.symbolToken}</b></td>
            <td><span className={`jb-status-badge ${r.status === 'DONE' ? 'completed' : r.status === 'FAILED' ? 'failed' : 'cancelled'}`}>{r.status}</span></td>
            <td className="mono small">{r.candleFrom && r.candleTo ? `${shortDate(r.candleFrom)} → ${shortDate(r.candleTo)}` : '—'}</td>
            <td className="num">{r.candlesSaved}</td>
            <td className="num mono small">{r.durationMs ? `${(r.durationMs / 1000).toFixed(1)}s` : '—'}</td>
            <td className="small muted">{r.errorMsg ?? ''}</td>
          </tr>
        ))}
      </tbody>
    </table>
  )
}

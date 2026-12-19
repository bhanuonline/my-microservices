import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { getOrb, getOrbConfig, OrbCell, OrbConfig, resetOrbConfig, setOrbConfig } from '../../api/live'
import { apiErrorText } from '../../components/useSubmit'
import { useApi } from '../../hooks/useApi'
import './live-orb.css'

/**
 * React port of templates/live/orb.html (+ fragments/orb-config.html).
 * Polls GET /api/live/orb every 2 s. SL/TGT multipliers and the ADX threshold
 * come from the live config, so changing them updates the cards at once
 * (the classic page only picked them up on reload).
 */

const fmt = (n: number | null | undefined) =>
  n == null ? '—' : new Intl.NumberFormat('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 }).format(+n)
const fmtTime = (ms: number | null | undefined) => (ms ? new Date(ms).toLocaleTimeString('en-IN', { hour: '2-digit', minute: '2-digit' }) : '—')
const tfLabel = (m: number) => (m === 60 ? '1h' : m === 120 ? '2h' : `${m}m`)

function fmtCountdown(ms: number | null | undefined) {
  if (!ms) return ''
  const sec = Math.round((ms - Date.now()) / 1000)
  if (sec <= 0) return 'any moment'
  if (sec < 60) return '<1m'
  const min = Math.round(sec / 60)
  if (min < 60) return `${min}m`
  const h = Math.floor(min / 60)
  const m = min % 60
  return m === 0 ? `${h}h` : `${h}h ${m}m`
}

/** Why a card shows WAIT (same checks, same order as the classic page). */
function waitReason(c: OrbCell, adxThreshold: number) {
  const sig = c.combinedSignal || c.signal
  const raw = c.signal
  if (sig !== 'WAITING') return ''
  if (raw === 'WAITING' || raw === 'FORMING') return 'price inside OR range — no breakout yet'
  if (c.adx == null) return 'ADX warming up — need more bars'
  const adx = +c.adx
  const pDi = +(c.plusDi ?? 0)
  const mDi = +(c.minusDi ?? 0)
  if (adx <= adxThreshold) return `ADX ${adx.toFixed(1)} < ${adxThreshold} — trend too weak to confirm ${raw}`
  if (raw === 'BUY' && mDi >= pDi) return `ADX ${adx.toFixed(1)} ok but −DI (${mDi.toFixed(1)}) > +DI (${pDi.toFixed(1)}) — selling pressure`
  if (raw === 'SHORT' && pDi >= mDi) return `ADX ${adx.toFixed(1)} ok but +DI (${pDi.toFixed(1)}) > −DI (${mDi.toFixed(1)}) — buying pressure`
  if (c.macdLine != null && c.macdSignal != null) {
    const ml = +c.macdLine
    const ms = +c.macdSignal
    if (raw === 'BUY' && ml <= ms) return `MACD (${ml.toFixed(2)}) below signal (${ms.toFixed(2)}) — bearish momentum`
    if (raw === 'SHORT' && ml >= ms) return `MACD (${ml.toFixed(2)}) above signal (${ms.toFixed(2)}) — bullish momentum`
  }
  if (c.rsi != null) {
    const r = +c.rsi
    if (raw === 'BUY' && r <= 50) return `RSI ${r.toFixed(1)} ≤ 50 — no upward momentum`
    if (raw === 'SHORT' && r >= 50) return `RSI ${r.toFixed(1)} ≥ 50 — no downward momentum`
  }
  return ''
}

export default function OrbPage() {
  const { data: rows, error } = useApi(getOrb, { pollMs: 2000 })
  const [cfg, setCfg] = useState<OrbConfig | null>(null)
  const [clock, setClock] = useState('')

  useEffect(() => {
    getOrbConfig().then(setCfg).catch(() => undefined)
    const tick = () => setClock(new Date().toLocaleTimeString('en-IN', { hour: '2-digit', minute: '2-digit', second: '2-digit' }))
    tick()
    const iv = window.setInterval(tick, 1000)
    return () => window.clearInterval(iv)
  }, [])

  const mults = { sl: Number(cfg?.slMultiplier ?? 1.5), tgt: Number(cfg?.tgtMultiplier ?? 3), adx: Number(cfg?.adxThreshold ?? 25) }
  const ok = rows && !error

  return (
    <div className="orb-page">
      <div className="head">
        <div>
          <h1>ORB Signals</h1>
          <p>
            Opening Range Breakout verdicts, live. One row per instrument × one card per timeframe. Each card tracks its own
            opening-range window from session open.
          </p>
        </div>
        <div className="head-right">
          <Link to="/signals?source=ORB" className="orb-report-link">View signal log →</Link>
          <div className={`status-pill ${ok ? 'on' : rows || error ? 'off' : ''}`}>
            <span className="dot" />
            <span>{ok ? 'Live' : error ? 'Reconnecting…' : 'Loading…'}</span>
          </div>
          <div className="clock">{clock}</div>
        </div>
      </div>

      <div className="legend">
        <span className="chip buy">BUY — price broke above OR high</span>
        <span className="chip short">SHORT — price broke below OR low</span>
        <span className="chip waiting">WAIT — OR formed, no breakout yet</span>
        <span className="chip forming">FORMING — building OR</span>
        <span className="chip notrade">NO TRADE — session ended inside OR</span>
      </div>

      {cfg && <ConfigCard cfg={cfg} onChange={setCfg} />}

      <div>
        {rows && !rows.length && <div className="empty">No enabled instruments. Add some under /admin/instruments.</div>}
        {rows?.map((row) => (
          <section key={row.symbolToken} className="instr">
            <header className="instr-head">
              <div className="instr-name">{row.name}</div>
              <div className="instr-sub">{row.exchange} · session {row.sessionOpen}–{row.sessionClose} · token {row.symbolToken}</div>
            </header>
            <div className="cards">
              {row.cells.map((c) => <OrbCard key={c.minutes} c={c} m={mults} />)}
            </div>
          </section>
        ))}
      </div>

      <div className="footer-note">
        Backed by <code>GET /api/live/orb</code>. State is tick-driven from Angel's WebSocket feed and persists in-memory for the current
        trading day. Resets at 00:30 IST overnight.
      </div>
    </div>
  )
}

function OrbCard({ c, m }: { c: OrbCell; m: { sl: number; tgt: number; adx: number } }) {
  const sig = c.combinedSignal || c.signal
  const raw = c.signal
  const cls = sig.toLowerCase().replace('_', '')
  const label = sig === 'NO_TRADE' ? 'NO TRADE' : sig === 'WAITING' ? 'WAIT' : sig
  const arrow = sig === 'BUY' ? '▲' : sig === 'SHORT' ? '▼' : ''
  const fired = sig === 'BUY' || sig === 'SHORT'
  const hasHL = c.orHigh != null && c.orLow != null

  let ltpCls = ''
  let ltpArrow = ''
  if (c.ltp != null && hasHL) {
    if (+c.ltp > +c.orHigh!) [ltpArrow, ltpCls] = ['▲', 'up']
    else if (+c.ltp < +c.orLow!) [ltpArrow, ltpCls] = ['▼', 'down']
    else [ltpArrow, ltpCls] = ['·', 'flat']
  }

  const hasAdx = c.adx != null && c.plusDi != null && c.minusDi != null
  const adxCls = !hasAdx ? '' : +c.adx! <= 25 ? 'adx-flat' : +c.plusDi! > +c.minusDi! ? 'adx-up' : 'adx-down'
  const hasMacd = c.macdLine != null && c.macdSignal != null && c.macdHistogram != null
  const hist = +(c.macdHistogram ?? 0)
  const r = c.rsi != null ? +c.rsi : null
  const reason = waitReason(c, m.adx)

  let plan: { sl: number; tgt: number } | null = null
  if (fired && c.atr != null && c.breakoutPrice != null) {
    const bp = +c.breakoutPrice
    const atr = +c.atr
    plan = sig === 'BUY' ? { sl: bp - m.sl * atr, tgt: bp + m.tgt * atr } : { sl: bp + m.sl * atr, tgt: bp - m.tgt * atr }
  }

  return (
    <div className={`card ${cls}`}>
      <div className="tf">{tfLabel(c.minutes)}</div>
      <div className={`sig ${cls}`}>{arrow ? `${arrow} ` : ''}{label}</div>
      {reason && <div className="wait-reason">{reason}</div>}
      {hasHL ? (
        <div className="or"><span>H {fmt(c.orHigh)}</span><span>L {fmt(c.orLow)}</span></div>
      ) : (
        <div className="or forming">H — &nbsp; L — &nbsp;(no candles yet)</div>
      )}
      {c.ltp != null && <div className={`ltp-row ${ltpCls}`}>LTP {ltpArrow} {fmt(c.ltp)}</div>}
      {hasAdx && (
        <div className={`adx-line ${adxCls}`}>
          ADX {(+c.adx!).toFixed(1)} · +DI {(+c.plusDi!).toFixed(1)} · −DI {(+c.minusDi!).toFixed(1)}
          {(raw === 'BUY' || raw === 'SHORT') && sig === 'WAITING' && <> <span className="blocked">⚠ ADX blocked {raw}</span></>}
        </div>
      )}
      {hasMacd && (
        <div className={`macd-line ${hist > 0 ? 'macd-up' : hist < 0 ? 'macd-down' : 'macd-flat'}`}>
          MACD {(+c.macdLine!).toFixed(2)} · Sig {(+c.macdSignal!).toFixed(2)} · Hist {hist >= 0 ? '+' : ''}{hist.toFixed(2)}
        </div>
      )}
      {r != null && (
        <div className={`rsi-line ${r > 70 ? 'rsi-extreme' : r > 50 ? 'rsi-up' : r > 30 ? 'rsi-down' : 'rsi-extreme'}`}>
          RSI {r.toFixed(1)} — {r > 70 ? 'overbought' : r > 50 ? 'bullish' : r > 30 ? 'bearish' : 'oversold'}
        </div>
      )}
      {c.atr != null && <div className="atr-line">ATR {fmt(c.atr)}</div>}
      {plan && (
        <>
          <div className={`stop-loss ${sig === 'BUY' ? 'sl-buy' : 'sl-short'}`}>SL &nbsp;{fmt(plan.sl)} &nbsp;({m.sl}×ATR)</div>
          <div className={`tgt-price ${sig === 'BUY' ? 'tgt-buy' : 'tgt-short'}`}>TGT {fmt(plan.tgt)} ({m.tgt}×ATR)</div>
          <div className="rr-ratio">R:R &nbsp;1 : {(m.tgt / m.sl).toFixed(1)}</div>
        </>
      )}
      {sig === 'FORMING' && <div className="lock-hint">OR locks in {fmtCountdown(c.orClosesAtEpochMs)} ({fmtTime(c.orClosesAtEpochMs)})</div>}
      {fired && <div className={`breakout ${cls}`}>triggered {arrow} {fmt(c.breakoutPrice)} @ {fmtTime(c.breakoutAt)}</div>}
      {sig === 'WAITING' && <div className="breakout waiting">inside range</div>}
    </div>
  )
}

// ── Runtime config (port of fragments/orb-config.html) ──────────────────

const cadenceLabel = (o: string) => (o === 'TF_BOUNDARY' ? 'Per TF close' : 'Every 1m')
const modeLabel = (o: string) => (o === 'REQUIRE_BOTH' ? 'Both agree' : o === 'ORB_ONLY' ? 'ORB only' : 'ADX only')

function ConfigCard({ cfg, onChange }: { cfg: OrbConfig; onChange: (c: OrbConfig) => void }) {
  const [busy, setBusy] = useState(false)
  const [err, setErr] = useState<string | null>(null)
  const run = async (p: Promise<OrbConfig>) => {
    setBusy(true)
    setErr(null)
    try {
      onChange(await p)
    } catch (e) {
      setErr(apiErrorText(e))
    } finally {
      setBusy(false)
    }
  }
  const set = (key: string, value: string) => run(setOrbConfig(key, value))
  // Multipliers post on blur / Enter (like the old hx-trigger="change"), not per keystroke.

  const Buttons = ({ k, choices, cur, label, narrow }: { k: string; choices: string[]; cur: string; label: (o: string) => string; narrow?: boolean }) => (
    <>
      {choices.map((o) => (
        <button key={o} type="button" className={`cfg-btn${narrow ? ' narrow' : ''}${cur === o ? ' active' : ''}`} disabled={busy} onClick={() => set(k, o)}>
          {label(o)}
        </button>
      ))}
    </>
  )

  return (
    <div className="orb-config" style={busy ? { opacity: 0.7 } : undefined}>
      <div className="cfg-head">
        <div className="cfg-title">ORB Config</div>
        <span className={`status-pill ${cfg.enabled ? 'on' : 'off'}`}>
          <span className="dot" />
          <span>{cfg.enabled ? 'Live' : 'Disabled'}</span>
        </span>
      </div>

      <div className="cfg-row" style={{ paddingBottom: 12, borderBottom: '1px solid var(--hair)', marginBottom: 4 }}>
        <div className="cfg-label">
          <div className="k">ORB Engine</div>
          <div className="hint">Enable or disable all ORB processing (no Angel API calls when off)</div>
        </div>
        <div className="cfg-buttons">
          <button type="button" className={`cfg-btn${cfg.enabled ? ' active' : ''}`} disabled={busy} onClick={() => set('enabled', 'true')}>Enable</button>
          <button type="button" className={`cfg-btn${!cfg.enabled ? ' active danger' : ''}`} disabled={busy} onClick={() => set('enabled', 'false')}>Disable</button>
        </div>
      </div>

      <div className="cfg-row">
        <div className="cfg-label"><div className="k">ADX update cadence</div><div className="hint">When ADX/+DI/−DI are recomputed</div></div>
        <div className="cfg-buttons"><Buttons k="adxCadence" choices={cfg.cadenceChoices} cur={cfg.adxCadence} label={cadenceLabel} /></div>
      </div>
      <div className="cfg-row">
        <div className="cfg-label"><div className="k">ORB signal cadence</div><div className="hint">When BUY/SHORT/WAIT verdict is checked</div></div>
        <div className="cfg-buttons"><Buttons k="orbCadence" choices={cfg.cadenceChoices} cur={cfg.orbCadence} label={cadenceLabel} /></div>
      </div>
      <div className="cfg-row">
        <div className="cfg-label"><div className="k">ADX trend threshold</div><div className="hint">Minimum ADX for signal to confirm (25 = Wilder default)</div></div>
        <div className="cfg-buttons">
          {/* Server returns BigDecimal.toPlainString(): compare numerically ("25" vs "25.0"). */}
          <Buttons k="adxThreshold" choices={cfg.thresholdChoices} cur={String(cfg.thresholdChoices.find((o) => Number(o) === Number(cfg.adxThreshold)))}
            label={(o) => (o === '0' ? 'none' : o)} narrow />
        </div>
      </div>
      <div className="cfg-row">
        <div className="cfg-label"><div className="k">Signal combination</div><div className="hint">How ORB + ADX agree to produce final BUY/SHORT/WAIT</div></div>
        <div className="cfg-buttons wide"><Buttons k="combinationMode" choices={cfg.modeChoices} cur={cfg.combinationMode} label={modeLabel} /></div>
      </div>
      <div className="cfg-row">
        <div className="cfg-label"><div className="k">SL / TGT multiplier (×ATR)</div><div className="hint">Stop loss and target distance as a multiple of ATR</div></div>
        <div className="cfg-buttons" style={{ gap: 10, alignItems: 'center' }}>
          <label className="mult-label">SL{' '}
            <input type="number" className="mult-input" min={0.5} max={5} step={0.5} defaultValue={cfg.slMultiplier} key={`sl${cfg.slMultiplier}`}
              onBlur={(e) => e.target.value && e.target.value !== cfg.slMultiplier && set('slMultiplier', e.target.value)}
              onKeyDown={(e) => e.key === 'Enter' && e.currentTarget.blur()} />
          </label>
          <label className="mult-label">TGT{' '}
            <input type="number" className="mult-input" min={0.5} max={10} step={0.5} defaultValue={cfg.tgtMultiplier} key={`tgt${cfg.tgtMultiplier}`}
              onBlur={(e) => e.target.value && e.target.value !== cfg.tgtMultiplier && set('tgtMultiplier', e.target.value)}
              onKeyDown={(e) => e.key === 'Enter' && e.currentTarget.blur()} />
          </label>
        </div>
      </div>
      <div className="cfg-footer">
        <button type="button" className="cfg-reset" disabled={busy} onClick={() => run(resetOrbConfig())}>Reset to defaults</button>
        <span className="cfg-note">{err ? <span style={{ color: 'var(--down)' }}>{err}</span> : 'Changes take effect on the next tick / candle. No restart needed.'}</span>
      </div>
    </div>
  )
}

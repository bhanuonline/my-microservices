import { ReactNode } from 'react'
import { BiasOverview, BiasSheet } from '../../api/bias'

/*
 * Card sections of the bias dashboard. Cells with `track` take part in the
 * change highlighter (BiasPage → useChangeHighlighter); keys match the old
 * template's data-track names so existing sessionStorage snapshots still compare.
 */

type Num = number | null | undefined

/** Thymeleaf printed BigDecimals as-is; `?: '—'` for null. */
const v = (x: Num | string) => (x == null ? '—' : String(x))
const signed = (x: number) => (x > 0 ? `+${x}` : String(x))
const grouped = (x: Num) => (x == null ? '—' : x.toLocaleString('en-US'))

function Kv({ k, children, cls = 'v n', track }: { k: string; children: ReactNode; cls?: string; track?: string }) {
  return (
    <div className="kv">
      <span className="k">{k}</span>
      <span className={cls} data-track={track}>{children}</span>
    </div>
  )
}

function KvBadge({ k, track, children }: { k: string; track?: string; children: ReactNode }) {
  return (
    <div className="kv">
      <span className="k">{k}</span>
      <span data-track={track}>{children}</span>
    </div>
  )
}

const Badge = ({ c, children }: { c: 'up' | 'down' | 'neutral' | 'amber'; children: ReactNode }) => (
  <span className={`badge ${c}`}>{children}</span>
)

/** BULLISH → up, BEARISH → down, else "—". */
function DirBadge({ d }: { d: string | null | undefined }) {
  if (d === 'BULLISH') return <Badge c="up">BULLISH</Badge>
  if (d === 'BEARISH') return <Badge c="down">BEARISH</Badge>
  return <Badge c="neutral">—</Badge>
}

function BoolBadge({ b, yes, no }: { b: boolean | null | undefined; yes: string; no: string }) {
  if (b === true) return <Badge c="up">{yes}</Badge>
  if (b === false) return <Badge c="down">{no}</Badge>
  return <Badge c="neutral">—</Badge>
}

// ── Hero ────────────────────────────────────────────────────────────────

export function HeroCard({ s }: { s: BiasSheet }) {
  const rec = s.consolidated
  const m = s.marketContext
  const dims = Object.entries(rec.dimensionScores ?? {})
  return (
    <div className="hero">
      <div className="hero-top">
        <div>
          <div className="hero-label">Current recommendation for</div>
          <div className="hero-instr">{s.symbol}</div>
          {m.currentPrice != null && <div className="hero-price n">{m.currentPrice}</div>}
          <div className="hero-rec" data-track="hero.recommendation">{rec.recommendation}</div>
          <div className="hero-meta n">
            <div>
              Score <b data-track="hero.score">{rec.totalScore >= 0 ? '+' : ''}{rec.totalScore}</b> / <b>{dims.length}</b>
            </div>
            <div>
              Strength <b data-track="hero.strength">{rec.strength}</b>
            </div>
            <div>
              Confidence <b data-track="hero.confidence">{rec.confidencePercent}%</b>
            </div>
          </div>
        </div>
      </div>
      <div className="hero-dims">
        {dims.map(([name, val]) => (
          <span key={name} className="dim">
            <span className="dim-name">{name}</span>
            <span className="dim-pips">{val > 0 ? '●●●' : val < 0 ? '○○○' : '○●○'}</span>
            <span>{signed(val)}</span>
          </span>
        ))}
      </div>
    </div>
  )
}

// ── Trade plan ──────────────────────────────────────────────────────────

export function TradePlanCard({ p }: { p: NonNullable<BiasSheet['tradePlan']> }) {
  const long = p.action === 'ENTER_LONG'
  const ps = p.positionSize
  const os = p.optionSuggestion
  return (
    <section className="plan">
      <div className="plan-head">
        <div>
          <div className="plan-title">Trade Plan</div>
          <div className={`plan-action ${long ? 'long' : 'short'}`} data-track="plan.action">
            {long ? 'GO LONG' : 'GO SHORT'}
          </div>
        </div>
        {p.riskRewardRatio != null && (
          <div className={`plan-rr ${p.riskRewardRatio >= 1.5 ? 'good' : 'poor'}`}>
            R:R <b data-track="plan.rr">1 : {p.riskRewardRatio}</b>
          </div>
        )}
      </div>

      <div className="plan-levels">
        <div className="plan-lvl entry">
          <div className="lbl">Entry</div>
          <div className="val n" data-track="plan.entry">{v(p.entry)}</div>
        </div>
        <div className="plan-lvl stop">
          <div className="lbl">Stop</div>
          <div className="val n" data-track="plan.stop">{v(p.stop)}</div>
          <div className="sub">Risk {v(p.riskPoints)} pts</div>
        </div>
        <div className="plan-lvl target">
          <div className="lbl">Target</div>
          <div className="val n" data-track="plan.target">{v(p.target)}</div>
          <div className="sub">Reward {v(p.rewardPoints)} pts</div>
        </div>
      </div>

      <div className="plan-boxes">
        <div className="plan-box">
          <div className="card-h">Position Size</div>
          <div className={`lots${ps.recommendedLots === 0 ? ' zero' : ''}`} data-track="plan.lots">
            {ps.recommendedLots} lot(s)
          </div>
          <Kv k="Capital">₹{grouped(ps.capital)}</Kv>
          <Kv k="Risk %" cls="v">{ps.riskPercent}%</Kv>
          <Kv k="Max risk">₹{v(ps.maxRiskAmount)}</Kv>
          <Kv k="Lot size" cls="v">{ps.lotSize}</Kv>
          <Kv k="Per-lot risk">₹{v(ps.perLotRiskAmount)}</Kv>
          {ps.recommendedLots > 0 && <Kv k="Total at risk">₹{v(ps.totalRiskIfTaken)}</Kv>}
          {ps.warning && <div className="plan-warn">{ps.warning}</div>}
        </div>

        <div className="plan-box">
          <div className="card-h">Suggested Option</div>
          {os ? (
            <div>
              <div className="plan-strike">
                <span>{os.underlying}</span>
                <span className="n">{v(os.strike)}</span>
                <span className={os.type === 'CE' ? 'type-ce' : 'type-pe'} data-track="plan.opt.type">{os.type}</span>
              </div>
              <Kv k="Spot">{v(os.spotPrice)}</Kv>
              <Kv k="ATM ref">{v(os.atmStrike)}</Kv>
              <Kv k="Distance" cls="v">
                {os.distanceFromAtm === 0 ? 'ATM' : os.distanceFromAtm > 0 ? `OTM +${os.distanceFromAtm}` : `ITM ${os.distanceFromAtm}`}
              </Kv>
              {os.suggestedExpiry && (
                <Kv k="Expiry" cls="v">{os.suggestedExpiry} ({os.daysToExpiry}d)</Kv>
              )}
              {os.symbol && <Kv k="Contract" cls="v">{os.symbol}</Kv>}
              <div className="plan-rationale">{os.rationale}</div>
            </div>
          ) : (
            <div style={{ color: 'var(--faint)', fontSize: 13, padding: '20px 0', textAlign: 'center' }}>
              Option suggestion not available for this instrument
            </div>
          )}
        </div>
      </div>

      {p.rationale && <div className="plan-rationale">{p.rationale}</div>}
    </section>
  )
}

// ── The card grids ──────────────────────────────────────────────────────

export function CardsSection({ d }: { d: BiasOverview }) {
  const s = d.sheet
  return (
    <>
      <div className="grid">
        <div className="card">
          <div className="card-h">Multi-Timeframe Bias</div>
          {s.multiTfBias.map((t) => (
            <div key={t.interval} className="mtf-row">
              <div className="mtf-tf">{t.interval}</div>
              <div className="mtf-bias" data-track={`mtf.${t.interval}`}>
                <DirBadge d={t.bias} />
              </div>
              <div className="mtf-conf">{v(t.analystConfidence)}</div>
            </div>
          ))}
        </div>
        <MarketContextCard s={s} />
      </div>

      <div className="grid">
        <TrendCard s={s} />
        <StructureCard s={s} />
        <ZonesCard s={s} />
      </div>

      <div className="grid">
        <VixCard s={s} />
        <BreadthCard s={s} />
        {s.correlated && <CrossMarketCard c={s.correlated} />}
      </div>

      <div className="grid" style={{ gridTemplateColumns: 'repeat(auto-fit,minmax(320px,1fr))' }}>
        <ChangesCard d={d} />
        <SessionsCard d={d} />
      </div>
    </>
  )
}

function MarketContextCard({ s }: { s: BiasSheet }) {
  const m = s.marketContext
  return (
    <div className="card">
      <div className="card-h">Market Context</div>
      <Kv k="Current" track="mc.current">{v(m.currentPrice)}</Kv>
      <Kv k="Prev Close">{v(m.previousClose)}</Kv>
      <Kv k="Prev Day High">{v(m.previousDayHigh)}</Kv>
      <Kv k="Prev Day Low">{v(m.previousDayLow)}</Kv>
      <Kv k="Day Open">{v(m.dayOpen)}</Kv>
      <Kv k="Gap" track="mc.gap">{v(m.gapPoints)} ({v(m.gapPercent)}%)</Kv>
    </div>
  )
}

function TrendCard({ s }: { s: BiasSheet }) {
  const t = s.trendFilters
  const ratio = t.volumeRatio
  return (
    <div className="card">
      <div className="card-h">Trend Filters</div>
      <Kv k="EMA 9">{v(t.ema9)}</Kv>
      <Kv k="EMA 20">{v(t.ema20)}</Kv>
      <Kv k="EMA 50">{v(t.ema50)}</Kv>
      <KvBadge k="EMA 9 > 20" track="trend.ema9-vs-20"><BoolBadge b={t.ema9AboveEma20} yes="Bullish" no="Bearish" /></KvBadge>
      <KvBadge k="Price > EMA 50" track="trend.above-ema50"><BoolBadge b={t.priceAboveEma50} yes="Above" no="Below" /></KvBadge>
      <Kv k="VWAP">{v(t.vwap)}</Kv>
      <KvBadge k="Price > VWAP" track="trend.above-vwap"><BoolBadge b={t.priceAboveVwap} yes="Yes" no="No" /></KvBadge>
      <Kv k="ADX(14)" track="trend.adx">{v(t.adx14)}  {t.adxStrength ?? ''}</Kv>
      <Kv k="ATR(14)">{v(t.atr14)}  ({v(t.atrPercentOfPrice)}%)</Kv>
      <Kv k="RSI(14)" track="trend.rsi">{v(t.rsi14)}</Kv>
      <Kv k="SuperTrend" track="trend.supertrend.line">{v(t.superTrendLine)}</Kv>
      <KvBadge k="SuperTrend dir" track="trend.supertrend.dir"><BoolBadge b={t.superTrendBullish} yes="Bullish" no="Bearish" /></KvBadge>
      <Kv k="Volume" track="trend.volume.current">{grouped(t.currentVolume)}</Kv>
      <Kv k="Avg vol (20)" track="trend.volume.avg">{grouped(t.avgVolume20)}</Kv>
      <KvBadge k="Vol vs avg" track="trend.volume.ratio">
        {ratio == null ? (
          <Badge c="neutral">—</Badge>
        ) : t.volumeBullish === true ? (
          <Badge c="up">{ratio}×</Badge>
        ) : t.volumeBullish === false ? (
          <Badge c={ratio > 1 ? 'down' : 'neutral'}>{ratio}×</Badge>
        ) : null}
      </KvBadge>
      <KvBadge k="MACD hist" track="trend.macd">
        {t.macdBullish == null ? (
          <Badge c="neutral">—</Badge>
        ) : (
          <Badge c={t.macdBullish ? 'up' : 'down'}>{v(t.macdHistogram)}</Badge>
        )}
      </KvBadge>
    </div>
  )
}

function StructureCard({ s }: { s: BiasSheet }) {
  const st = s.structure
  const e = st.lastEvent
  return (
    <div className="card">
      <div className="card-h">Market Structure (SMC)</div>
      <KvBadge k="Bias" track="smc.bias"><DirBadge d={st.bias} /></KvBadge>
      <div className="kv">
        <span className="k">Last event</span>
        {e ? (
          <span className="v" data-track="smc.last-event">{e.type} {e.direction} @ {e.brokenLevel}</span>
        ) : (
          <span className="badge neutral" data-track="smc.last-event">—</span>
        )}
      </div>
      <Kv k="Swing high">{v(st.latestSwingHigh?.price)}</Kv>
      <Kv k="Swing low">{v(st.latestSwingLow?.price)}</Kv>
    </div>
  )
}

function ZonesCard({ s }: { s: BiasSheet }) {
  const z = s.zones
  return (
    <div className="card">
      <div className="card-h">Zones &amp; Liquidity</div>
      <Kv k="Bullish OBs">{z.activeBullishOBs.length}</Kv>
      <Kv k="Bearish OBs">{z.activeBearishOBs.length}</Kv>
      <Kv k="Bullish FVGs">{z.activeBullishFvgs.length}</Kv>
      <Kv k="Bearish FVGs">{z.activeBearishFvgs.length}</Kv>
      <Kv k="BSL above">{z.unsweptBSL.map((l) => l.price).join(', ')}</Kv>
      <Kv k="SSL below">{z.unsweptSSL.map((l) => l.price).join(', ')}</Kv>
      <Kv k="Recent sweeps">{z.recentSweeps.length}</Kv>
    </div>
  )
}

function VixCard({ s }: { s: BiasSheet }) {
  const x = s.vix
  const regime: Record<string, 'up' | 'neutral' | 'amber'> = { CALM: 'up', NORMAL: 'neutral', ELEVATED: 'amber' }
  return (
    <div className="card">
      <div className="card-h">India VIX</div>
      <Kv k="Current" track="vix.value">{v(x.value)}</Kv>
      <KvBadge k="Change">
        {x.change == null ? (
          <Badge c="neutral">—</Badge>
        ) : x.change >= 0 ? (
          // Rising VIX is bad for longs → red, like the old page.
          <Badge c="down">+{x.change} (+{x.changePct}%)</Badge>
        ) : (
          <Badge c="up">{x.change} ({x.changePct}%)</Badge>
        )}
      </KvBadge>
      <KvBadge k="Regime" track="vix.regime">
        {x.regime && regime[x.regime] ? <Badge c={regime[x.regime]}>{x.regime}</Badge> : <Badge c="neutral">—</Badge>}
      </KvBadge>
    </div>
  )
}

function BreadthCard({ s }: { s: BiasSheet }) {
  const b = s.breadth
  const regime: Record<string, ['up' | 'down' | 'neutral', string]> = {
    STRONG_BULLISH: ['up', 'STRONG BULLISH'],
    BULLISH: ['up', 'BULLISH'],
    NEUTRAL: ['neutral', 'NEUTRAL'],
    BEARISH: ['down', 'BEARISH'],
    STRONG_BEARISH: ['down', 'STRONG BEARISH']
  }
  const r = b?.regime ? regime[b.regime] : undefined
  return (
    <div className="card">
      <div className="card-h">{b ? b.label : 'Advance / Decline'}</div>
      {!b ? (
        <div className="chg-empty">Not configured</div>
      ) : (
        <div>
          <Kv k="Advances" cls="v n up" track="breadth.adv">{b.advances}</Kv>
          <Kv k="Declines" cls="v n down" track="breadth.dec">{b.declines}</Kv>
          <Kv k="Unchanged">{b.unchanged}</Kv>
          <Kv k="A/D ratio" track="breadth.ratio">{b.ratio != null ? b.ratio.toFixed(2) : '—'}</Kv>
          <KvBadge k="Regime" track="breadth.regime">
            {r ? <Badge c={r[0]}>{r[1]}</Badge> : <Badge c="neutral">—</Badge>}
          </KvBadge>
        </div>
      )}
    </div>
  )
}

function CrossMarketCard({ c }: { c: NonNullable<BiasSheet['correlated']> }) {
  const p = c.dayChangePercent
  return (
    <div className="card">
      <div className="card-h">Cross-Market — {c.symbol}</div>
      <Kv k="Current" track="cross.current">{v(c.currentPrice)}</Kv>
      <KvBadge k="Day change" track="cross.day-change">
        {p == null ? <Badge c="neutral">—</Badge> : p >= 0 ? <Badge c="up">+{p}%</Badge> : <Badge c="down">{p}%</Badge>}
      </KvBadge>
      <Kv k="vs main">{v(c.mainChangePercent)}% · Δ {v(c.divergencePercent)}</Kv>
      <KvBadge k="Signal" track="cross.signal">
        <Badge c={c.diverging ? 'down' : 'up'}>{c.signal}</Badge>
      </KvBadge>
    </div>
  )
}

function ChangesCard({ d }: { d: BiasOverview }) {
  return (
    <div className="card">
      <div className="card-h">What Changed (last snapshots)</div>
      {d.recentChanges.length === 0 ? (
        <div className="chg-empty">
          No bias changes recorded yet.
          <br />
          <span className="faint">Changes appear here whenever the background detector fires an alert.</span>
        </div>
      ) : (
        d.recentChanges.map((e, i) => (
          <div key={`${e.at}-${i}`} className="chg-item">
            <div className="chg-head">
              <b>{e.symbol}</b>
              <span className="faint n">{e.at}</span>
            </div>
            <ul className="chg-list">
              {e.changes.map((c, j) => (
                <li key={j}>{c}</li>
              ))}
            </ul>
          </div>
        ))
      )}
    </div>
  )
}

function SessionsCard({ d }: { d: BiasOverview }) {
  return (
    <div className="card">
      <div className="card-h">Active Paper Sessions</div>
      {d.activeSessions.length === 0 ? (
        <div className="chg-empty">
          No paper sessions running.
          <br />
          <span className="faint">Start one from Paper Trading.</span>
        </div>
      ) : (
        d.activeSessions.map((s) => (
          <div key={s.sessionId} className="sess-item">
            <div className="sess-head">
              <span className="sess-name">{s.strategyName}</span>
              <span className={`sess-status ${String(s.status).toLowerCase()}`}>{s.status}</span>
            </div>
            <div className="sess-src">{s.sourceName}</div>
            <div className="sess-stats">
              <span>candles <b>{s.candleCount}</b></span>
              <span>trades <b>{s.totalTrades}</b></span>
              <span>wins <b className="up">{s.winners}</b></span>
              <span>losses <b className="down">{s.losers}</b></span>
              <span>
                net{' '}
                <b className={`n ${s.netPnl != null && s.netPnl >= 0 ? 'up' : 'down'}`}>
                  {s.netPnl != null ? `${s.netPnl >= 0 ? '+' : ''}${s.netPnl}` : '—'}
                </b>
              </span>
            </div>
          </div>
        ))
      )}
    </div>
  )
}

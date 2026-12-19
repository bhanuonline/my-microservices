import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { useAuthSession } from '../../api/authSession'
import { useAuth } from '../../auth/AuthContext'
import CsrfInput from '../../components/CsrfInput'
import { backendUrl } from '../../lib/backend'
import './home.css'

/** React port of templates/index.html — the public landing page (/app/welcome). */

const FONTS = 'https://fonts.googleapis.com/css2?family=Fraunces:opsz,wght@9..144,400;9..144,500;9..144,600;9..144,700&family=Inter:wght@400;500;600;700&family=IBM+Plex+Mono:wght@400;500;600&display=swap'

const SEED = [
  { sym: 'NBEAM', name: 'Northbeam Composite', price: 128.42 },
  { sym: 'AUR', name: 'Auralite Metals', price: 64.1 },
  { sym: 'VLTX', name: 'Voltix Energy', price: 212.87 },
  { sym: 'BTC', name: 'Bitcoin', price: 61240 }
]

const FEATURES: [string, string, string][] = [
  ['<path d="M3 17 L9 9 L14 13 L21 4" stroke-linecap="round" stroke-linejoin="round"/>', 'Real-time data', 'Prices update as fast as exchanges send them — no delayed tiers, no waiting for a refresh.'],
  ['<path d="M13 2 L4 14 H11 L10 22 L20 9 H13 Z" stroke-linejoin="round"/>', 'One-tap execution', 'From tap to fill in a median of 42 milliseconds, routed to the venue with the best price.'],
  ['<path d="M12 3 C7 3 5 7 5 11 V15 L3 18 H21 L19 15 V11 C19 7 17 3 12 3 Z" stroke-linejoin="round"/><path d="M9.5 20 a2.5 2.5 0 0 0 5 0" />', 'Smart alerts', "Set a condition once — price, volume, or a custom signal — and get told the moment it's true."],
  ['<path d="M12 2 L20 6 V12 C20 17 16.5 20.7 12 22 C7.5 20.7 4 17 4 12 V6 Z" stroke-linejoin="round"/><path d="M9 12 L11.2 14.2 L15.5 9.5" stroke-linecap="round" stroke-linejoin="round"/>', 'Bank-grade security', 'Two-factor by default, with every session encrypted in transit and every balance encrypted at rest.']
]

const fmt = (n: number) => n.toLocaleString(undefined, { minimumFractionDigits: 2, maximumFractionDigits: 2 })

const Logo = ({ size }: { size?: number }) => (
  <div className="logo" style={size ? { fontSize: size, marginBottom: 12 } : undefined}>
    <svg className="logo-mark" viewBox="0 0 26 26" fill="none">
      <path d="M2 20 L10 9 L15 15 L24 3" stroke="#0E9F6E" strokeWidth="2.4" strokeLinecap="round" strokeLinejoin="round" />
      <circle cx="24" cy="3" r="2.2" fill="#F2B705" />
    </svg>
    Northbeam
  </div>
)

export default function HomePage() {
  const { me } = useAuth()
  const { session } = useAuthSession()

  useEffect(() => {
    const link = document.createElement('link')
    link.rel = 'stylesheet'
    link.href = FONTS
    document.head.appendChild(link)
    return () => link.remove()
  }, [])

  return (
    <div className="home-page">
      <header className="nav">
        <div className="wrap nav-inner">
          <Logo />
          <nav className="nav-links">
            <a href="#features">Platform</a>
            <a href="#showcase">Interface</a>
            <a href="#stats">Performance</a>
            <a href="#pricing">Pricing</a>
          </nav>
          <div className="nav-actions">
            {me ? (
              <Link className="ghost" to="/account" style={{ fontWeight: 600 }}>{me.username}</Link>
            ) : (
              <Link className="ghost" to="/auth/login">Log in</Link>
            )}
            <Link className="btn btn-secondary" to="/bias">Bias</Link>
            <Link className="btn btn-primary" to="/dashboard">App</Link>
            {me && (
              <form action={backendUrl('/logout')} method="post" style={{ display: 'inline', marginLeft: 8 }}>
                <CsrfInput session={session} />
                <button type="submit" className="ghost" disabled={!session?.csrf}
                  style={{ background: 'transparent', border: 0, cursor: 'pointer', padding: 0, font: 'inherit', color: 'inherit' }}>
                  Log out
                </button>
              </form>
            )}
          </div>
        </div>
      </header>

      <main>
        <section className="hero">
          <div className="wrap hero-grid">
            <div>
              <span className="eyebrow"><span className="eyebrow-dot" /> Now live: options &amp; crypto in one ticket</span>
              <h1>Trade on signal, not noise.</h1>
              <p className="lede">Northbeam clears away the clutter — real-time prices, clean execution, and alerts that fire on your terms, not the market's.</p>
              <div className="hero-ctas">
                <Link className="btn btn-primary btn-lg" to={me ? '/dashboard' : '/auth/signup'}>Open an account</Link>
                <a className="btn btn-secondary btn-lg" href="#showcase">See it live</a>
              </div>
              <div className="hero-microstats">
                <div className="microstat"><div className="num mono">42ms</div><div className="label">median execution</div></div>
                <div className="microstat"><div className="num mono">6,200+</div><div className="label">instruments</div></div>
                <div className="microstat"><div className="num mono">$0</div><div className="label">US equity commission</div></div>
              </div>
            </div>
            <div className="hero-visual">
              <div className="beam" aria-hidden="true" />
              <div className="watch-card">
                <div className="watch-head">
                  <span className="watch-title">Watchlist</span>
                  <span className="watch-live"><span className="live-dot" />Live</span>
                </div>
                <Watchlist />
              </div>
            </div>
          </div>
        </section>

        <section className="section" id="features">
          <div className="wrap">
            <div className="section-head">
              <span className="kicker">Platform</span>
              <h2>Built for how markets actually move</h2>
              <p>Every part of Northbeam is tuned for speed and clarity — nothing sits between you and the decision.</p>
            </div>
            <div className="feature-grid">
              {FEATURES.map(([d, title, text]) => (
                <div key={title} className="feature">
                  <svg className="feature-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.6" dangerouslySetInnerHTML={{ __html: d }} />
                  <h3>{title}</h3>
                  <p>{text}</p>
                </div>
              ))}
            </div>
          </div>
        </section>

        <section className="stats" id="stats">
          <div className="wrap stats-grid">
            <div className="stat"><div className="num">42ms</div><div className="label">median order-to-fill</div></div>
            <div className="stat"><div className="num">6,200+</div><div className="label">stocks, options &amp; crypto</div></div>
            <div className="stat"><div className="num">99.98%</div><div className="label">platform uptime, trailing 12mo</div></div>
            <div className="stat"><div className="num">$0</div><div className="label">commission on US equities</div></div>
          </div>
        </section>

        <section className="section" id="showcase">
          <div className="wrap">
            <div className="section-head">
              <span className="kicker">Interface</span>
              <h2>One screen, from chart to fill</h2>
              <p>The order ticket sits next to the chart — read the move, size the trade, and send it, without changing screens.</p>
            </div>
            <div className="showcase-panel">
              <div className="showcase-chart">
                <div className="chart-top">
                  <div>
                    <div style={{ fontWeight: 600, fontSize: 15 }}>NBEAM · Northbeam Composite</div>
                    <div className="price-big up">128.42 <span style={{ fontSize: 15, fontWeight: 500 }}>+2.14%</span></div>
                  </div>
                  <div className="mono" style={{ fontSize: 12.5, color: 'var(--muted)' }}>1D&nbsp;&nbsp;1W&nbsp;&nbsp;1M&nbsp;&nbsp;1Y</div>
                </div>
                <svg viewBox="0 0 520 200" width="100%" height="200" preserveAspectRatio="none">
                  <defs>
                    <linearGradient id="homeAreaFill" x1="0" y1="0" x2="0" y2="1">
                      <stop offset="0%" stopColor="#0E9F6E" stopOpacity="0.22" />
                      <stop offset="100%" stopColor="#0E9F6E" stopOpacity="0" />
                    </linearGradient>
                  </defs>
                  <path d="M0,150 L40,140 L80,155 L120,120 L160,130 L200,95 L240,105 L280,80 L320,90 L360,60 L400,70 L440,40 L480,55 L520,25 L520,200 L0,200 Z" fill="url(#homeAreaFill)" />
                  <path d="M0,150 L40,140 L80,155 L120,120 L160,130 L200,95 L240,105 L280,80 L320,90 L360,60 L400,70 L440,40 L480,55 L520,25" fill="none" stroke="#0E9F6E" strokeWidth="2.4" strokeLinecap="round" strokeLinejoin="round" />
                </svg>
              </div>
              <div className="showcase-order">
                <div className="order-tabs">
                  <div className="order-tab active">Buy</div>
                  <div className="order-tab">Sell</div>
                </div>
                <div className="order-field"><div className="of-label">Quantity</div><div className="of-value">25 sh</div></div>
                <div className="order-field"><div className="of-label">Order type</div><div className="of-value">Limit @ 128.40</div></div>
                <div className="order-field"><div className="of-label">Estimated cost</div><div className="of-value">$3,210.00</div></div>
                <span className="btn btn-primary order-submit" style={{ background: 'var(--green)', width: '100%' }}>Review order</span>
              </div>
            </div>
          </div>
        </section>

        <section className="section" id="pricing" style={{ paddingTop: 0 }}>
          <div className="wrap">
            <div className="cta-banner">
              <h2>Start with $0 and no minimum.</h2>
              <p>Open an account in minutes. Fund it whenever you're ready.</p>
              <div className="hero-ctas">
                <Link className="btn btn-primary btn-lg" to={me ? '/dashboard' : '/auth/signup'} style={{ background: 'var(--white)', color: 'var(--ink)' }}>
                  Create free account
                </Link>
              </div>
            </div>
          </div>
        </section>
      </main>

      <footer>
        <div className="wrap footer-grid">
          <div className="footer-col">
            <Logo size={18} />
            <p style={{ color: 'var(--muted)', fontSize: 14, maxWidth: '32ch' }}>
              Trading involves risk. Not investment advice. Brokerage services provided by Northbeam Securities, member illustrative exchange.
            </p>
          </div>
          <div className="footer-col">
            <h4>Platform</h4>
            <a href="#features">Features</a>
            <a href="#showcase">Interface</a>
            <a href="#stats">Performance</a>
          </div>
          <div className="footer-col">
            <h4>Company</h4>
            <span>About</span>
            <span>Careers</span>
            <span>Press</span>
          </div>
          <div className="footer-col">
            <h4>Support</h4>
            <span>Help center</span>
            <span>Security</span>
            <span>Status</span>
          </div>
        </div>
        <div className="wrap footer-bottom">
          <span>© 2026 Northbeam. All rights reserved.</span>
          <span>Terms · Privacy · Disclosures</span>
        </div>
      </footer>
    </div>
  )
}

/** Decorative ticker — random walk every 2.4 s (off when the user prefers reduced motion). */
function Watchlist() {
  const [rows, setRows] = useState(SEED.map((s) => ({ ...s, change: 0, flash: '' as '' | 'up' | 'down' })))

  useEffect(() => {
    if (window.matchMedia('(prefers-reduced-motion: reduce)').matches) return
    let clear: number | undefined
    const iv = window.setInterval(() => {
      setRows((rs) =>
        rs.map((r) => {
          const deltaPct = (Math.random() - 0.48) * 0.006
          return { ...r, price: r.price * (1 + deltaPct), change: deltaPct * 100, flash: deltaPct >= 0 ? 'up' : 'down' }
        })
      )
      // The tint fades in and out via the row's CSS background transition.
      clear = window.setTimeout(() => setRows((rs) => rs.map((r) => ({ ...r, flash: '' }))), 900)
    }, 2400)
    return () => {
      window.clearInterval(iv)
      window.clearTimeout(clear)
    }
  }, [])

  return (
    <div>
      {rows.map((r) => (
        <div key={r.sym} className={`watch-row${r.flash ? ` flash-${r.flash}` : ''}`}>
          <div>
            <div className="watch-sym">{r.sym}</div>
            <div className="watch-name">{r.name}</div>
          </div>
          <div className="watch-price mono">{fmt(r.price)}</div>
          <div className={`watch-change mono ${r.change >= 0 ? 'up' : 'down'}`}>{r.change >= 0 ? '+' : ''}{r.change.toFixed(2)}%</div>
        </div>
      ))}
    </div>
  )
}

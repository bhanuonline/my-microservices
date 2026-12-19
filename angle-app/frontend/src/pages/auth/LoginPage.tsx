import { useState } from 'react'
import { Link, useSearchParams } from 'react-router-dom'
import { useAuthSession } from '../../api/authSession'
import CsrfInput from '../../components/CsrfInput'
import { backendUrl } from '../../lib/backend'
import './login.css'

/**
 * React port of templates/auth/login.html.
 *
 * The form is a native POST to Spring's /auth/login, so lockouts, IP blocking,
 * the audit log, remember-me and the 2FA step all stay server-side. Spring
 * redirects back here with ?error / ?locked&minutes= / ?ipBlocked / ?expired /
 * ?logout / ?signup=ok, which this page turns into banners.
 */

const POINTS: [string, string][] = [
  ['<path d="M12 2 L20 6 V12 C20 17 16.5 20.7 12 22 C7.5 20.7 4 17 4 12 V6 Z" stroke-linejoin="round"/>', 'Bank-grade password encryption'],
  ['<circle cx="12" cy="8" r="3.2"/><path d="M5 20c0-4 3-6 7-6s7 2 7 6" stroke-linecap="round"/>', 'Tiered permissions for traders & admins'],
  ['<path d="M4 6h16M4 12h16M4 18h10" stroke-linecap="round"/>', 'Full audit trail on every login']
]

const infoStyle = {
  padding: '10px 14px', marginBottom: 14, borderRadius: 8, background: 'var(--info-2,#e6f0ff)', color: 'var(--info,#2962ff)',
  borderLeft: '3px solid var(--info,#2962ff)', fontSize: 13, fontWeight: 500
}

export default function LoginPage() {
  const [q] = useSearchParams()
  const { session, error: sessionError } = useAuthSession()
  const [show, setShow] = useState(false)

  const error = q.has('error') && !q.has('locked')
    ? q.has('ipBlocked') ? 'Too many failed attempts from your network. Try again in a few minutes.' : 'Invalid username or password.'
    : null
  const info = q.has('expired') ? 'Your session expired. Please sign in again.' : q.has('logout') ? "You've been signed out." : null

  return (
    <div className="auth-login">
      <div className="split-card">
        <div className="split-panel">
          <div>
            <div className="split-brand"><span className="dot" />Meridian</div>
            <p className="split-tagline">Trade with confidence. We lock down everything else.</p>
          </div>
          <div className="split-points">
            {POINTS.map(([d, label]) => (
              <div key={label} className="split-point">
                <svg className="ico" width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" dangerouslySetInnerHTML={{ __html: d }} />
                {label}
              </div>
            ))}
          </div>
        </div>

        <div className="split-form-side">
          <div className="wrap">
            <div>
              <h1>Sign in</h1>
              <p className="subtitle">Enter your credentials to continue.</p>

              {error && <div className="error">{error}</div>}
              {sessionError && <div className="error">{sessionError}</div>}
              {info && <div style={infoStyle}>{info}</div>}
              {q.has('error') && q.has('locked') && (
                <div className="warning-banner">
                  Account temporarily locked after too many failed attempts. Try again in {q.get('minutes') || '15'} minutes.
                </div>
              )}

              <form action={backendUrl('/auth/login')} method="post">
                <CsrfInput session={session} />
                <div className="field">
                  <label htmlFor="username">Username</label>
                  <input type="text" id="username" name="username" defaultValue={q.get('username') ?? ''} required autoFocus autoComplete="username" />
                </div>
                <div className="field">
                  <div className="field-row">
                    <label htmlFor="password" style={{ marginBottom: 0 }}>Password</label>
                  </div>
                  <div className="password-wrap" style={{ marginTop: 6 }}>
                    <input type={show ? 'text' : 'password'} id="password" name="password" required autoComplete="current-password" />
                    <button type="button" className="toggle" onClick={() => setShow((s) => !s)}>{show ? 'Hide' : 'Show'}</button>
                  </div>
                </div>
                <div className="checkbox-row">
                  <input type="checkbox" id="remember-me" name={session?.rememberMeParameter ?? 'remember-me'} />
                  <label htmlFor="remember-me">Keep me signed in on this device</label>
                </div>
                <button type="submit" className="submit" disabled={!session?.csrf}>Sign in</button>
              </form>

              {import.meta.env.DEV && (
                <div className="hint">Dev only: try <code>alex / demo123</code> or <code>admin / admin123</code></div>
              )}

              {q.get('signup') === 'ok' && (
                <div style={{ ...infoStyle, marginTop: 16, marginBottom: 0, background: 'var(--good-2)', color: 'var(--good)', borderLeft: '3px solid var(--good)' }}>
                  ✅ Account created. Sign in with your new credentials.
                </div>
              )}
              {session?.signup.enabled && (
                <div className="link-row">New here? <Link to="/auth/signup">Create an account</Link></div>
              )}
            </div>
          </div>
        </div>
      </div>
    </div>
  )
}

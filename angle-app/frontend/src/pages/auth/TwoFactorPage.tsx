import { useEffect } from 'react'
import { useNavigate, useSearchParams } from 'react-router-dom'
import { useAuthSession } from '../../api/authSession'
import CsrfInput from '../../components/CsrfInput'
import { backendUrl } from '../../lib/backend'
import './auth.css'

/**
 * React port of templates/auth/two-factor.html. Native POST to Spring's /auth/2fa,
 * which redirects to /dashboard on success or back here with ?error.
 */
export default function TwoFactorPage() {
  const [q] = useSearchParams()
  const navigate = useNavigate()
  const { session, error } = useAuthSession()

  // Same rules as TwoFactorController.form: signed out → login; already passed → dashboard.
  useEffect(() => {
    if (!session) return
    if (!session.username) window.location.href = backendUrl('/auth/login')
    else if (!session.twoFactorPending) navigate('/dashboard', { replace: true })
  }, [session, navigate])

  return (
    <div className="mfa-page">
      <div className="mfa-card">
        <div className="mfa-brand"><span className="dot" />AngleApp</div>
        <h1>Two-factor code</h1>
        <p className="mfa-you">
          Signed in as <code>{session?.username ?? '…'}</code>. Open your authenticator app and enter the 6-digit code.
        </p>
        {q.has('error') && <div className="mfa-err">That code didn't match. Try the next one.</div>}
        {error && <div className="mfa-err">{error}</div>}
        <form action={backendUrl('/auth/2fa')} method="post" autoComplete="off">
          <CsrfInput session={session} />
          <input type="text" name="code" className="mfa-code-input" inputMode="numeric" pattern="[0-9]{6}" maxLength={6}
            autoComplete="one-time-code" autoFocus required placeholder="------" />
          <button type="submit" className="mfa-btn" disabled={!session?.csrf}>Verify</button>
        </form>
        <div className="mfa-footer">
          Lost your device?{' '}
          {/* Logout must be a POST with CSRF — the classic page used a GET link here. */}
          <form action={backendUrl('/logout')} method="post" style={{ display: 'inline' }}>
            <CsrfInput session={session} />
            <button type="submit" disabled={!session?.csrf}
              style={{ background: 'none', border: 0, padding: 0, font: 'inherit', color: 'var(--primary)', cursor: 'pointer', margin: '0 4px' }}>
              Sign out
            </button>
          </form>
          and ask an admin to reset 2FA.
        </div>
      </div>
    </div>
  )
}

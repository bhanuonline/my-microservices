import { Link, useSearchParams } from 'react-router-dom'
import { useAuthSession } from '../../api/authSession'
import CsrfInput from '../../components/CsrfInput'
import { backendUrl } from '../../lib/backend'
import './auth.css'

/**
 * React port of templates/auth/signup.html. Native POST to Spring's /auth/signup,
 * which validates, rate-limits, and redirects to /auth/login?signup=ok or back
 * here with ?error=…&username=…&email=….
 */
export default function SignupPage() {
  const [q] = useSearchParams()
  const { session, error: sessionError } = useAuthSession()
  const policy = session?.signup
  const error = q.get('error') ?? sessionError

  return (
    <div className="su-page">
      <div className="su-card">
        <div className="su-logo">A</div>
        {policy && !policy.enabled ? (
          <>
            <h1>Sign-up is closed</h1>
            <p className="sub">New accounts are created by an administrator.</p>
          </>
        ) : (
          <>
            <h1>Create your account</h1>
            <p className="sub">You'll be able to log in once your account is created.</p>
            {error && <div className="su-flash">{error}</div>}
            <form method="post" action={backendUrl('/auth/signup')} autoComplete="on">
              <CsrfInput session={session} />
              <label>Username
                <input type="text" name="username" required minLength={3} maxLength={64} pattern="[a-zA-Z0-9._\-]+"
                  defaultValue={q.get('username') ?? ''} autoComplete="username" autoFocus />
                <small className="hint">Letters, digits, dot, underscore, dash. 3–64 chars.</small>
              </label>
              <label>Email <span style={{ color: 'var(--faint)', fontWeight: 400, textTransform: 'none' }}>(optional)</span>
                <input type="email" name="email" maxLength={120} defaultValue={q.get('email') ?? ''} autoComplete="email" />
              </label>
              <label>Password
                <input type="password" name="password" required minLength={policy?.minPasswordLength ?? 8} maxLength={100} autoComplete="new-password" />
                <small className="hint">
                  At least {policy?.minPasswordLength ?? 8} characters{policy?.requireLetterAndDigit ? ', with a letter and a digit' : ''}.
                </small>
              </label>
              {/* Honeypot: real users leave this blank. Bots fill it → signup silently rejected. */}
              <div className="hp" aria-hidden="true">
                <label>Website (leave blank)<input type="text" name="website" tabIndex={-1} autoComplete="off" /></label>
              </div>
              <button type="submit" className="btn-primary" disabled={!session?.csrf}>Create account</button>
            </form>
          </>
        )}
        <div className="foot">Already have an account? <Link to="/auth/login">Log in</Link></div>
      </div>
    </div>
  )
}

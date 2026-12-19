import { useState } from 'react'
import { Link, useLocation, useNavigate } from 'react-router-dom'
import { enableTotp, startTotp, TotpEnrolment } from '../../api/account'
import { apiErrorText, useSubmit } from '../../components/useSubmit'
import { FlashBar } from './AccountPage'
import './account.css'

/**
 * React port of templates/account/2fa-setup.html.
 *
 * The secret is created by the "Enable two-factor" click on the account page and
 * passed here in router state. Opened directly (or after a reload) there is no
 * secret yet, so the user clicks to generate one — never on page load, because
 * each generation replaces the previous secret.
 */
export default function TwoFactorSetupPage() {
  const location = useLocation()
  const navigate = useNavigate()
  const [enrolment, setEnrolment] = useState<TotpEnrolment | null>(
    (location.state as { enrolment?: TotpEnrolment } | null)?.enrolment ?? null
  )
  const [code, setCode] = useState('')
  const [generating, setGenerating] = useState(false)
  const { busy, flash, setFlash, submit } = useSubmit()

  const generate = async () => {
    setGenerating(true)
    setFlash(null)
    try {
      setEnrolment(await startTotp())
    } catch (e) {
      setFlash({ kind: 'err', text: apiErrorText(e) })
    } finally {
      setGenerating(false)
    }
  }

  const verify = submit(
    () => enableTotp(code),
    () => navigate('/account', { replace: true, state: { flash: 'Two-factor authentication enabled. Keep your app safe!' } })
  )

  return (
    <>
      <div className="ac-head">
        <h1>Enable two-factor</h1>
        <p className="sub">Scan this code with your authenticator app, then type the first 6-digit code it shows.</p>
      </div>

      <FlashBar flash={flash} />

      <div className="ac-card">
        {!enrolment ? (
          <div className="ac-actions">
            <button type="button" className="ac-btn primary" disabled={generating} onClick={generate}>
              {generating ? '…' : '🔐 Show my QR code'}
            </button>
            <Link to="/account" className="ac-btn">Cancel</Link>
          </div>
        ) : (
          <div className="totp-wrap">
            <div className="totp-qr">
              <img src={enrolment.qrDataUri} alt="2FA QR code" />
            </div>
            <div className="totp-steps">
              <ol>
                <li>Open your authenticator app (Google Authenticator, Authy, 1Password, etc.).</li>
                <li>
                  Tap "Add account" and <b>Scan QR code</b>. Point the camera at the QR above.
                </li>
                <li>
                  If scanning isn't possible, add manually with:
                  <div style={{ marginTop: 6 }}>
                    Account: <code>AngleApp:{enrolment.username}</code>
                    <br />
                    Key: <span className="totp-secret">{enrolment.secret}</span>
                  </div>
                </li>
                <li>Enter the 6-digit code the app shows right now:</li>
              </ol>
              <form className="ac-form" autoComplete="off" onSubmit={verify}>
                <input
                  type="text"
                  className="totp-code-input"
                  inputMode="numeric"
                  pattern="[0-9]{6}"
                  maxLength={6}
                  autoComplete="one-time-code"
                  autoFocus
                  placeholder="------"
                  value={code}
                  onChange={(e) => setCode(e.target.value.replace(/\D/g, ''))}
                />
                <div className="ac-actions" style={{ marginTop: 14 }}>
                  <button type="submit" className="ac-btn primary" disabled={busy || code.length !== 6}>
                    ✅ Verify &amp; enable
                  </button>
                  <Link to="/account" className="ac-btn">Cancel</Link>
                </div>
              </form>
            </div>
          </div>
        )}
      </div>

      <div className="ac-card">
        <p className="ac-sub">
          <b>If you lose your phone:</b> ask an admin to reset 2FA for you from <code>/admin/users</code>. There are no
          recovery codes in this version. Treat your authenticator app like a key — losing it means locked out.
        </p>
      </div>
    </>
  )
}

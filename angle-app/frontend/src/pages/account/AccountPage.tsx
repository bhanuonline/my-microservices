import { useState } from 'react'
import { useLocation, useNavigate } from 'react-router-dom'
import { Account, changeEmail, changePassword, disableTotp, getAccount, startTotp } from '../../api/account'
import { api } from '../../api/client'
import PageState from '../../components/PageState'
import { apiErrorText, Flash, useSubmit } from '../../components/useSubmit'
import { useApi } from '../../hooks/useApi'
import { backendUrl } from '../../lib/backend'
import { fmtDateTime } from '../../lib/format'
import './account.css'

/**
 * React port of templates/account/index.html — profile, password, email, 2FA.
 * All forms post JSON to /api/account/** and show the result in the flash bar
 * at the top, like the old POST-redirect-flash flow.
 */
export default function AccountPage() {
  const { data, error, reload } = useApi(getAccount)
  return (
    <PageState data={data} error={error} reload={reload} what="your account">
      {(me) => <AccountView me={me} reload={reload} />}
    </PageState>
  )
}

export function FlashBar({ flash }: { flash: Flash }) {
  if (!flash) return null
  return <div className={`ac-flash ${flash.kind}`}>{flash.text}</div>
}

function AccountView({ me, reload }: { me: Account; reload: () => void }) {
  const location = useLocation()
  // A flash handed over by the 2FA setup page after enabling.
  const handedOver = (location.state as { flash?: string } | null)?.flash
  const { busy, flash, setFlash, submit } = useSubmit()
  const shown: Flash = flash ?? (handedOver ? { kind: 'ok', text: handedOver } : null)

  return (
    <>
      <div className="ac-head">
        <h1>My account</h1>
        <p className="sub">
          Manage your login, password, and email. Changes apply to <b>{me.username}</b> only.
        </p>
      </div>

      <FlashBar flash={shown} />

      <Profile me={me} />
      <PasswordCard busy={busy} submit={submit} />
      <EmailCard me={me} busy={busy} submit={submit} reload={reload} />
      <TwoFactorCard me={me} busy={busy} submit={submit} reload={reload} onError={(text) => setFlash({ kind: 'err', text })} />

      <div className="ac-card danger-zone">
        <h2>Session</h2>
        <p className="ac-sub">End your current session.</p>
        <div style={{ marginTop: 10 }}>
          <button
            type="button"
            className="ac-btn danger"
            onClick={async () => {
              try {
                await api.post('/auth/logout')
              } finally {
                window.location.href = backendUrl('/auth/login?logout')
              }
            }}
          >
            🚪 Log out
          </button>
        </div>
      </div>
    </>
  )
}

type Submit = ReturnType<typeof useSubmit>['submit']

function Profile({ me }: { me: Account }) {
  const admin = me.role === 'ROLE_ADMIN'
  return (
    <div className="ac-card">
      <h2>Profile</h2>
      <dl className="ac-kv">
        <dt>Username</dt>
        <dd>{me.username}</dd>
        <dt>Role</dt>
        <dd>
          <span className={`ac-chip ${admin ? 'admin' : 'user'}`}>{me.role.replace('ROLE_', '')}</span>
        </dd>
        <dt>Status</dt>
        <dd>
          <span className={`ac-dot ${me.enabled ? 'on' : 'off'}`} /> <span>{me.enabled ? 'Active' : 'Disabled'}</span>
        </dd>
        <dt>Email</dt>
        <dd>{me.email ?? '— (not set)'}</dd>
        <dt>Account created</dt>
        <dd className="ac-mono">{fmtDateTime(me.createdAt)}</dd>
        <dt>Last login</dt>
        <dd className="ac-mono">{me.lastLoginAt ? fmtDateTime(me.lastLoginAt) : 'never'}</dd>
        <dt>Password changed</dt>
        <dd className="ac-mono">{me.passwordChangedAt ? fmtDateTime(me.passwordChangedAt).slice(0, 11) : '—'}</dd>
      </dl>
    </div>
  )
}

function PasswordCard({ busy, submit }: { busy: boolean; submit: Submit }) {
  const empty = { current: '', next: '', confirm: '' }
  const [f, setF] = useState(empty)
  return (
    <div className="ac-card">
      <h2>Change password</h2>
      <p className="ac-sub">You'll stay logged in. Use the new password on next login.</p>
      <form className="ac-form" onSubmit={submit(() => changePassword(f.current, f.next, f.confirm), () => setF(empty))}>
        <label>
          Current password
          <input type="password" required autoComplete="current-password" value={f.current}
            onChange={(e) => setF({ ...f, current: e.target.value })} />
        </label>
        <label>
          New password
          <input type="password" required minLength={6} autoComplete="new-password" value={f.next}
            onChange={(e) => setF({ ...f, next: e.target.value })} />
          <small className="ac-hint">At least 6 characters.</small>
        </label>
        <label>
          Confirm new password
          <input type="password" required minLength={6} autoComplete="new-password" value={f.confirm}
            onChange={(e) => setF({ ...f, confirm: e.target.value })} />
        </label>
        <div className="ac-actions">
          <button type="submit" className="ac-btn primary" disabled={busy}>🔑 Change password</button>
        </div>
      </form>
    </div>
  )
}

function EmailCard({ me, busy, submit, reload }: { me: Account; busy: boolean; submit: Submit; reload: () => void }) {
  const [email, setEmail] = useState(me.email ?? '')
  return (
    <div className="ac-card">
      <h2>Email</h2>
      <p className="ac-sub">Optional today. Used for password reset once SMTP is configured (Phase E).</p>
      <form className="ac-form" onSubmit={submit(() => changeEmail(email), reload)}>
        <label>
          Email
          <input type="email" maxLength={120} placeholder="you@example.com" value={email}
            onChange={(e) => setEmail(e.target.value)} />
          <small className="ac-hint">Clear the field and save to remove your email.</small>
        </label>
        <div className="ac-actions">
          <button type="submit" className="ac-btn primary" disabled={busy}>💾 Save email</button>
        </div>
      </form>
    </div>
  )
}

function TwoFactorCard({
  me,
  busy,
  submit,
  reload,
  onError
}: {
  me: Account
  busy: boolean
  submit: Submit
  reload: () => void
  onError: (text: string) => void
}) {
  const navigate = useNavigate()
  const [confirm, setConfirm] = useState('')
  const [starting, setStarting] = useState(false)

  // Generate the secret on click, then hand it to the setup page (no request on page load).
  const startSetup = async () => {
    setStarting(true)
    try {
      const enrolment = await startTotp()
      navigate('/account/2fa', { state: { enrolment } })
    } catch (e) {
      onError(apiErrorText(e))
      setStarting(false)
    }
  }

  const onDisable = (e: { preventDefault(): void }) => {
    e.preventDefault()
    if (!window.confirm('Disable 2FA? Your account will be protected only by password.')) return
    submit(() => disableTotp(confirm), () => {
      setConfirm('')
      reload()
    })()
  }

  return (
    <div className="ac-card">
      <h2>Two-factor authentication</h2>
      {me.totpEnabled ? (
        <>
          <p className="ac-sub">
            Status: <span style={{ color: 'var(--good)', fontWeight: 600 }}>● Enabled</span> — every login requires a code
            from your authenticator app. Enabled on <span className="ac-mono">{fmtDateTime(me.totpEnabledAt)}</span>.
          </p>
          <form className="ac-form" style={{ marginTop: 8 }} onSubmit={onDisable}>
            <label>
              Enter current password or a 6-digit code to disable
              <input type="password" required autoComplete="off" placeholder="password or 6-digit code"
                value={confirm} onChange={(e) => setConfirm(e.target.value)} />
            </label>
            <div className="ac-actions">
              <button type="submit" className="ac-btn danger" disabled={busy}>⚠ Disable 2FA</button>
            </div>
          </form>
        </>
      ) : (
        <>
          <p className="ac-sub">
            Add a 6-digit code from your phone on top of your password. Works with Google Authenticator, Authy, 1Password,
            Bitwarden, etc.
          </p>
          <div className="ac-actions" style={{ marginTop: 4 }}>
            <button type="button" className="ac-btn primary" disabled={starting} onClick={startSetup}>
              {starting ? '…' : '🔐 Enable two-factor'}
            </button>
          </div>
        </>
      )}
    </div>
  )
}

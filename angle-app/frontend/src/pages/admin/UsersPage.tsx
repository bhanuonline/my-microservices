import { useCallback, useState } from 'react'
import { Link, useLocation } from 'react-router-dom'
import { AdminUser, deleteUser, getUsers, resetUserPassword, resetUserTotp, setUserEnabled, unlockUser } from '../../api/admin'
import { ActionButton, ActionProvider } from '../../components/actions'
import PageState from '../../components/PageState'
import { useAuth } from '../../auth/AuthContext'
import { useApi } from '../../hooks/useApi'
import './users.css'

/** React port of templates/admin/users/list.html. Create / edit live in UserFormPage. */

const fmt = (iso: string | null, opts: Intl.DateTimeFormatOptions) => (iso ? new Date(iso).toLocaleString('en-IN', opts) : null)

export default function UsersPage() {
  const { data, error, reload } = useApi(getUsers)
  const flash = (useLocation().state as { flash?: string } | null)?.flash
  return (
    <div className="usr-page">
      <div className="u-head">
        <div>
          <h1>Users</h1>
          <p className="sub">Manage who can log in. Passwords are bcrypt-hashed in the <code>app_user</code> table.</p>
        </div>
        <Link to="/admin/users/new" className="u-btn primary">➕ Add user</Link>
      </div>
      {flash && <div className="u-flash ok">{flash}</div>}

      <ActionProvider onDone={reload}>
        <PageState data={data} error={error} reload={reload} what="users">
          {(users) => (
            <table className="u-table">
              <thead>
                <tr>
                  <th>#</th><th>Username</th><th>Email</th><th>Role</th><th>Status</th><th>2FA</th><th>Last login</th><th>Password changed</th>
                  <th style={{ textAlign: 'right' }}>Actions</th>
                </tr>
              </thead>
              <tbody>
                {users.map((u) => <UserRow key={u.id} u={u} />)}
                {!users.length && <tr><td colSpan={9} className="u-empty">No users yet. Click <b>Add user</b> above.</td></tr>}
              </tbody>
            </table>
          )}
        </PageState>
      </ActionProvider>

      <div className="u-note">
        <b>Tip:</b> You can't disable or delete your own account, or remove your own admin role (safety guard). To change your own password, use{' '}
        <Link to="/account">/account</Link>.
      </div>
    </div>
  )
}

function UserRow({ u }: { u: AdminUser }) {
  const { me } = useAuth()
  const self = me?.username === u.username
  const [pwd, setPwd] = useState('')
  const reset = useCallback(async () => {
    if (pwd.length < 6) throw new Error('New password must be at least 6 characters')
    const msg = await resetUserPassword(u.id, pwd)
    setPwd('')
    return msg
  }, [pwd, u.id])

  return (
    <tr>
      <td>{u.id}</td>
      <td className="u-username">{u.username}{self && <span style={{ color: 'var(--faint)', fontWeight: 400 }}> (you)</span>}</td>
      <td>{u.email ?? '—'}</td>
      <td><span className={`u-role-chip ${u.role === 'ROLE_ADMIN' ? 'admin' : 'user'}`}>{u.role.replace('ROLE_', '')}</span></td>
      <td>
        <span className={`u-status-dot ${u.enabled ? 'on' : 'off'}`} /> <span>{u.enabled ? 'enabled' : 'disabled'}</span>
        {u.locked && (
          <span className="u-lock-chip" title={`Locked until ${fmt(u.lockedUntil, { hour: '2-digit', minute: '2-digit', hour12: false })}`}> 🔒 locked</span>
        )}
        {!u.locked && u.failedLoginAttempts > 0 && <span className="u-fail-count" title="Consecutive failed logins"> ⚠ {u.failedLoginAttempts} fails</span>}
      </td>
      <td>
        {u.totpEnabled ? (
          <span className="u-role-chip admin" style={{ background: 'var(--good-2)', color: 'var(--good)' }}>● on</span>
        ) : (
          <span style={{ color: 'var(--faint)', fontSize: 12 }}>— off</span>
        )}
      </td>
      <td className="u-mono">{fmt(u.lastLoginAt, { day: '2-digit', month: 'short', hour: '2-digit', minute: '2-digit', hour12: false }) ?? 'never'}</td>
      <td className="u-mono">{fmt(u.passwordChangedAt, { day: '2-digit', month: 'short', year: '2-digit' }) ?? '—'}</td>
      <td className="u-actions">
        {u.locked && <ActionButton variant="plain" className="u-icon-btn" title="Unlock account" run={() => unlockUser(u.id)}>🔓</ActionButton>}
        {u.totpEnabled && (
          <ActionButton variant="plain" className="u-icon-btn" title="Reset 2FA (lost-phone recovery)"
            confirm="Clear 2FA for this user? They will have to re-enrol next login." run={() => resetUserTotp(u.id)}>🔄</ActionButton>
        )}
        <Link to={`/admin/users/${u.id}`} title="Edit">✏️</Link>
        <span style={{ display: 'inline-flex', gap: 2 }}>
          <input type="password" placeholder="new pwd" minLength={6} value={pwd} onChange={(e) => setPwd(e.target.value)} autoComplete="new-password"
            style={{ width: 90, padding: '4px 6px', fontSize: 12, border: '1px solid var(--border)', borderRadius: 4 }} />
          <ActionButton variant="plain" className="u-icon-btn" title="Reset password" run={reset}>🔑</ActionButton>
        </span>
        {!(self && u.enabled) && (
          <ActionButton variant="plain" className="u-icon-btn" title={u.enabled ? 'Disable' : 'Enable'} run={() => setUserEnabled(u.id, !u.enabled)}>
            {u.enabled ? '🚫' : '✅'}
          </ActionButton>
        )}
        {!self && (
          <ActionButton variant="plain" className="u-icon-btn danger" title="Delete"
            confirm={`Delete user ${u.username} permanently? This cannot be undone.`} run={() => deleteUser(u.id)}>🗑️</ActionButton>
        )}
      </td>
    </tr>
  )
}

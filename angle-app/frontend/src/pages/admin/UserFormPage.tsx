import { FormEvent, useCallback, useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router-dom'
import { AdminUser, createUser, getUser, updateUser } from '../../api/admin'
import PageState from '../../components/PageState'
import { apiErrorText } from '../../components/useSubmit'
import { useApi } from '../../hooks/useApi'
import './users.css'

/** React port of templates/admin/users/form.html — /app/admin/users/new and /app/admin/users/:id */

export default function UserFormPage() {
  const { id } = useParams()
  const editId = id && id !== 'new' ? Number(id) : null
  const fetcher = useCallback(() => (editId ? getUser(editId) : Promise.resolve(null)), [editId])
  const { data, error, reload } = useApi(fetcher)
  return (
    <div className="usr-page">
      {editId ? (
        <PageState data={data} error={error} reload={reload} what="the user">
          {(u) => <UserForm user={u} />}
        </PageState>
      ) : (
        <UserForm user={null} />
      )}
    </div>
  )
}

function UserForm({ user }: { user: AdminUser | null }) {
  const navigate = useNavigate()
  const [f, setF] = useState({
    username: user?.username ?? '',
    password: '',
    email: user?.email ?? '',
    role: user?.role ?? 'ROLE_USER',
    enabled: user ? user.enabled : true
  })
  const [busy, setBusy] = useState(false)
  const [err, setErr] = useState<string | null>(null)

  const submit = async (e: FormEvent) => {
    e.preventDefault()
    setBusy(true)
    setErr(null)
    try {
      const flash = user
        ? await updateUser(user.id, { email: f.email, role: f.role, enabled: f.enabled })
        : await createUser({ username: f.username.trim(), password: f.password, email: f.email, role: f.role, enabled: f.enabled })
      navigate('/admin/users', { state: { flash } })
    } catch (ex) {
      setErr(apiErrorText(ex))
      setBusy(false)
    }
  }

  return (
    <>
      <div className="u-head">
        <div>
          <h1>{user ? `Edit ${user.username}` : 'Add user'}</h1>
          <p className="sub">{user ? 'Changes save on submit.' : 'New user starts enabled with the role you pick.'}</p>
        </div>
        <Link to="/admin/users" className="u-btn">← Back</Link>
      </div>
      {err && <div className="u-flash err">{err}</div>}

      <form className="u-form" onSubmit={submit}>
        <label>
          Username
          <input type="text" required minLength={3} maxLength={64} value={f.username} disabled={!!user} autoFocus={!user}
            onChange={(e) => setF({ ...f, username: e.target.value })} />
          {user && <small className="u-hint">Username can't be changed after creation.</small>}
        </label>
        {!user && (
          <label>
            Password
            <input type="password" required minLength={6} maxLength={100} autoComplete="new-password" value={f.password}
              onChange={(e) => setF({ ...f, password: e.target.value })} />
            <small className="u-hint">At least 6 characters (the server's password policy may ask for more). Will be bcrypt-hashed.</small>
          </label>
        )}
        <label>
          Email <span className="u-optional">(optional)</span>
          <input type="email" maxLength={120} value={f.email} onChange={(e) => setF({ ...f, email: e.target.value })} />
        </label>
        <label>
          Role
          <select value={f.role} onChange={(e) => setF({ ...f, role: e.target.value })}>
            <option value="ROLE_USER">USER — read-only trader</option>
            <option value="ROLE_ADMIN">ADMIN — full access</option>
          </select>
        </label>
        <label className="u-checkbox">
          <input type="checkbox" checked={f.enabled} onChange={(e) => setF({ ...f, enabled: e.target.checked })} />
          <span>Enabled (can log in)</span>
        </label>
        <div className="u-actions-row">
          <Link to="/admin/users" className="u-btn">Cancel</Link>
          <button type="submit" className="u-btn primary" disabled={busy}>{user ? '💾 Save changes' : '✅ Create user'}</button>
        </div>
      </form>
    </>
  )
}

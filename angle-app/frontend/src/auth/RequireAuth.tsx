import { ReactNode } from 'react'
import { useAuth } from './AuthContext'
import { backendUrl } from '../lib/backend'

/**
 * Gate for routes. Optional `role` (e.g. "ADMIN") for the admin pages.
 * Spring still enforces the real rules on every /api call — this only decides
 * what to render.
 */
export default function RequireAuth({ children, role }: { children: ReactNode; role?: string }) {
  const { me, loading, error } = useAuth()

  if (loading) return <div className="state-box" style={{ margin: 40 }}>Loading…</div>
  if (!me) {
    // 401 already triggered a redirect to the login page; this covers other failures.
    return (
      <div className="state-box error" style={{ margin: 40 }}>
        {error ?? 'Not signed in.'} <a href={backendUrl('/auth/login')}>Sign in</a>
      </div>
    )
  }
  if (role && !me.roles.includes(role)) {
    return <div className="state-box error" style={{ margin: 40 }}>You don't have access to this page.</div>
  }
  return <>{children}</>
}

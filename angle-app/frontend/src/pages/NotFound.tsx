import { Link, useLocation } from 'react-router-dom'
import { backendUrl } from '../lib/backend'

/** Unmigrated paths: point the user at the Thymeleaf version. */
export default function NotFound() {
  const { pathname } = useLocation()
  return (
    <div className="state-box">
      <p>
        <b>{pathname}</b> isn't in the React app yet.
      </p>
      <p>
        <a href={backendUrl(pathname)} style={{ color: 'var(--primary)' }}>Open the classic page</a> ·{' '}
        <Link to="/dashboard" style={{ color: 'var(--primary)' }}>Back to dashboard</Link>
      </p>
    </div>
  )
}

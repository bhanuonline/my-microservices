import { Link } from 'react-router-dom'
import './auth.css'

/** React port of templates/auth/access-denied.html (Spring's 403 page for the admin chain). */
export default function AccessDeniedPage() {
  return (
    <div className="ad-page">
      <div className="ad-card">
        <div className="ad-icon">
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
            <circle cx="12" cy="12" r="9" />
            <path d="M9 9 L15 15 M15 9 L9 15" />
          </svg>
        </div>
        <h1>403 — Access denied</h1>
        <p className="ad-sub">
          You're signed in, but this page requires the <code>ADMIN</code> role. If you believe this is a mistake, ask an administrator to grant
          you access.
        </p>
        <div className="ad-actions">
          <Link to="/dashboard" className="ad-btn primary">← Back to dashboard</Link>
          <Link to="/account" className="ad-btn">My account</Link>
        </div>
      </div>
    </div>
  )
}

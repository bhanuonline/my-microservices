import { useAuth } from '../auth/AuthContext'
import { NavLink, useLocation } from 'react-router-dom'
import { NAV, NavItem } from './nav'
import ThemeToggle from './ThemeToggle'
import { api } from '../api/client'
import { backendUrl } from '../lib/backend'

function Icon({ markup }: { markup: string }) {
  // Static SVG markup copied from our own Thymeleaf fragment (see nav.ts).
  return (
    <svg
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth={1.8}
      strokeLinecap="round"
      strokeLinejoin="round"
      dangerouslySetInnerHTML={{ __html: markup }}
    />
  )
}

/** Every param of `query` is present in `search` with the same value. */
function queryMatches(search: string, query: string) {
  const have = new URLSearchParams(search)
  return [...new URLSearchParams(query)].every(([k, v]) => have.get(k) === v)
}

/**
 * NavLink ignores the query string, so "/signals" and "/signals?source=ORB" would
 * both light up. An item with a query is active only when its params match; the
 * plain item is active only when no such sibling matches.
 */
function useQueryAwareActive(item: NavItem) {
  const { search } = useLocation()
  const [, query] = item.path.split('?')
  if (query) return (isActive: boolean) => isActive && queryMatches(search, query)
  const siblingActive = NAV.some(
    (n) => n.react && n.path.startsWith(item.path + '?') && queryMatches(search, n.path.split('?')[1])
  )
  return (isActive: boolean) => isActive && !siblingActive
}

function NavEntry({ item }: { item: NavItem }) {
  const active = useQueryAwareActive(item)
  if (item.react) {
    return (
      <NavLink to={item.path} className={({ isActive }) => (active(isActive) ? 'active' : '')}>
        <Icon markup={item.icon} />
        <span>{item.label}</span>
      </NavLink>
    )
  }
  // Not migrated yet → full page load into the Thymeleaf page.
  return (
    <a href={backendUrl(item.path)} className="legacy" title="Classic page (not migrated yet)">
      <Icon markup={item.icon} />
      <span>{item.label}</span>
    </a>
  )
}

async function logout() {
  try {
    await api.post('/auth/logout')
  } finally {
    window.location.href = backendUrl('/auth/login?logout')
  }
}

export default function Sidebar() {
  const isAdmin = useAuth().me?.roles.includes('ADMIN') ?? false
  return (
    <aside className="app-side">
      <div className="app-brand">
        <div className="app-logo">A</div>
        <div className="app-brand-name">AngleApp</div>
      </div>

      <nav className="app-nav">
        {NAV.filter((item) => !item.admin || isAdmin).map((item) => (
          <NavEntry key={item.key} item={item} />
        ))}
      </nav>

      <div style={{ padding: '10px 18px' }}>
        <ThemeToggle />
      </div>
      <div style={{ padding: '0 18px 12px' }}>
        <button type="button" className="app-side-btn danger" onClick={logout}>
          🚪 Log out
        </button>
      </div>
    </aside>
  )
}

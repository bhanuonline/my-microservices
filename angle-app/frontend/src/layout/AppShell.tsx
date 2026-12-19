import { Outlet } from 'react-router-dom'
import Sidebar from './Sidebar'

/** React twin of the Thymeleaf `.app-shell` + fragments/app-sidebar. */
export default function AppShell() {
  return (
    <div className="app-shell">
      <Sidebar />
      <main className="app-main">
        <Outlet />
      </main>
    </div>
  )
}

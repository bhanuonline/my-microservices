import { ReactNode } from 'react'
import { createBrowserRouter, Navigate } from 'react-router-dom'
import AppShell from './layout/AppShell'
import RequireAuth from './auth/RequireAuth'
import AuditLogPage from './pages/admin/AuditLogPage'
import AccessDeniedPage from './pages/auth/AccessDeniedPage'
import LoginPage from './pages/auth/LoginPage'
import SignupPage from './pages/auth/SignupPage'
import TwoFactorPage from './pages/auth/TwoFactorPage'
import HomePage from './pages/home/HomePage'
import BacktestPage from './pages/admin/BacktestPage'
import IndicatorCachePage from './pages/admin/IndicatorCachePage'
import InstrumentsPage from './pages/admin/InstrumentsPage'
import JobsPage from './pages/admin/JobsPage'
import NewsCalendarPage from './pages/admin/NewsCalendarPage'
import PipelinePage from './pages/admin/PipelinePage'
import UserFormPage from './pages/admin/UserFormPage'
import UsersPage from './pages/admin/UsersPage'
import AccountPage from './pages/account/AccountPage'
import TwoFactorSetupPage from './pages/account/TwoFactorSetupPage'
import BriefingPage from './pages/briefing/BriefingPage'
import CoveragePage from './pages/coverage/CoveragePage'
import BiasPage from './pages/bias/BiasPage'
import DashboardPage from './pages/dashboard/DashboardPage'
import AdxPage from './pages/live/AdxPage'
import AnalysisPage from './pages/live/AnalysisPage'
import AnalysisTradesPage from './pages/live/AnalysisTradesPage'
import LiveChartPage from './pages/live/LiveChartPage'
import LiveTickerPage from './pages/live/LiveTickerPage'
import OrbPage from './pages/live/OrbPage'
import WatchlistPage from './pages/live/WatchlistPage'
import HedgePage from './pages/hedge/HedgePage'
import HeatmapDetailPage from './pages/heatmap/HeatmapDetailPage'
import HeatmapPage from './pages/heatmap/HeatmapPage'
import JournalDetailPage from './pages/journal/JournalDetailPage'
import JournalFormPage from './pages/journal/JournalFormPage'
import JournalListPage from './pages/journal/JournalListPage'
import PaperSessionsPage from './pages/paper/PaperSessionsPage'
import SignalCalculatorPage from './pages/signals/SignalCalculatorPage'
import SignalFeedPage from './pages/signals/SignalFeedPage'
import SignalHistoryPage from './pages/signals/SignalHistoryPage'
import MarketsPage from './pages/markets/MarketsPage'
import NewsPage from './pages/news/NewsPage'
import PortfolioPage from './pages/portfolio/PortfolioPage'
import ResearchPage from './pages/research/ResearchPage'
import ScreenerPage from './pages/screener/ScreenerPage'
import NotFound from './pages/NotFound'

/**
 * Every React page lives under /app (Spring's SpaController serves index.html
 * for these paths). Add a route here when a Thymeleaf page is migrated, then
 * flip its entry in nav.ts to `react: true`.
 */

const Admin = ({ children }: { children: ReactNode }) => <RequireAuth role="ADMIN">{children}</RequireAuth>

export const router = createBrowserRouter(
  [
    // Wave 6 — public pages: no AppShell, no RequireAuth. Security permits exactly these
    // paths on the server (/app/auth/**, /app/welcome); keep the two lists in step.
    { path: 'welcome', element: <HomePage /> },
    { path: 'auth/login', element: <LoginPage /> },
    { path: 'auth/2fa', element: <TwoFactorPage /> },
    { path: 'auth/signup', element: <SignupPage /> },
    { path: 'auth/access-denied', element: <AccessDeniedPage /> },
    {
      element: (
        <RequireAuth>
          <AppShell />
        </RequireAuth>
      ),
      children: [
        { index: true, element: <Navigate to="dashboard" replace /> },
        { path: 'dashboard', element: <DashboardPage /> },
        { path: 'markets', element: <MarketsPage /> },
        { path: 'portfolio', element: <PortfolioPage /> },
        { path: 'news', element: <NewsPage /> },
        { path: 'briefing', element: <BriefingPage /> },
        { path: 'coverage', element: <CoveragePage /> },
        { path: 'screener', element: <ScreenerPage /> },
        { path: 'research', element: <ResearchPage /> },
        { path: 'account', element: <AccountPage /> },
        { path: 'account/2fa', element: <TwoFactorSetupPage /> },
        { path: 'journal', element: <JournalListPage /> },
        { path: 'journal/new', element: <JournalFormPage /> },
        { path: 'journal/:id', element: <JournalDetailPage /> },
        { path: 'journal/:id/edit', element: <JournalFormPage /> },
        { path: 'signals', element: <SignalFeedPage /> },
        { path: 'signals/history', element: <SignalHistoryPage /> },
        { path: 'signals/calculator', element: <SignalCalculatorPage /> },
        { path: 'paper/sessions', element: <PaperSessionsPage /> },
        { path: 'bias', element: <BiasPage /> },
        { path: 'bias/:token', element: <BiasPage /> },
        { path: 'heatmap', element: <HeatmapPage /> },
        { path: 'heatmap/:code', element: <HeatmapDetailPage /> },
        { path: 'hedge', element: <HedgePage /> },
        { path: 'live/analysis', element: <AnalysisPage /> },
        { path: 'live/adx', element: <AdxPage /> },
        { path: 'live/trades', element: <AnalysisTradesPage /> },
        { path: 'live/watchlist', element: <WatchlistPage /> },
        { path: 'live/chart', element: <LiveChartPage /> },
        { path: 'live/ticker', element: <LiveTickerPage /> },
        { path: 'live/orb', element: <OrbPage /> },
        // Wave 5 — admin pages (the server also enforces ROLE_ADMIN on their /api/admin/** calls)
        { path: 'admin/pipeline', element: <Admin><PipelinePage /></Admin> },
        { path: 'admin/cache/indicators', element: <Admin><IndicatorCachePage /></Admin> },
        { path: 'admin/news', element: <Admin><NewsCalendarPage /></Admin> },
        { path: 'admin/backtest', element: <Admin><BacktestPage /></Admin> },
        { path: 'admin/instruments', element: <Admin><InstrumentsPage /></Admin> },
        { path: 'admin/users', element: <Admin><UsersPage /></Admin> },
        { path: 'admin/users/:id', element: <Admin><UserFormPage /></Admin> }, // 'new' or a numeric id
        { path: 'admin/audit', element: <Admin><AuditLogPage /></Admin> },
        // Candle jobs stay open to any signed-in user, like the classic /jobs page.
        { path: 'jobs', element: <JobsPage /> },
        { path: '*', element: <NotFound /> }
      ]
    }
  ],
  { basename: '/app' }
)

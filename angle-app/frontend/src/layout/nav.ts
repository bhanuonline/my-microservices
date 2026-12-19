/**
 * Sidebar destinations — generated from templates/fragments/app-sidebar.html.
 *
 * `react: true`  → path is a React route under /app (client-side navigation).
 * `react: false` → path is still a Thymeleaf page on Spring (full page load).
 *
 * Migrating a page = add its route in router.tsx, set react: true here
 * (and point `path` at the React route).
 */
export type NavItem = {
  key: string
  label: string
  path: string
  react: boolean
  /** Only shown to ROLE_ADMIN users. */
  admin?: boolean
  /** Inner markup of a 24×24 stroke icon (static, from the Thymeleaf fragment). */
  icon: string
}

export const NAV: NavItem[] = [
  { key: "dashboard", label: "Dashboard", path: "/dashboard", react: true, icon: "<rect x=\"3\" y=\"3\" width=\"7\" height=\"9\" rx=\"1.5\"/><rect x=\"14\" y=\"3\" width=\"7\" height=\"5\" rx=\"1.5\"/> <rect x=\"14\" y=\"12\" width=\"7\" height=\"9\" rx=\"1.5\"/><rect x=\"3\" y=\"16\" width=\"7\" height=\"5\" rx=\"1.5\"/>" },
  { key: "bias", label: "Bias", path: "/bias", react: true, icon: "<polyline points=\"3 13 8 13 10 8 14 18 16 13 21 13\"/>" },
  { key: "analysis", label: "Analysis", path: "/live/analysis", react: true, icon: "<path d=\"M2 20h20\"/><path d=\"M5 20V10l5-5 4 4 5-6\"/> <circle cx=\"5\" cy=\"10\" r=\"1.5\" fill=\"currentColor\"/><circle cx=\"10\" cy=\"5\" r=\"1.5\" fill=\"currentColor\"/> <circle cx=\"14\" cy=\"9\" r=\"1.5\" fill=\"currentColor\"/><circle cx=\"19\" cy=\"3\" r=\"1.5\" fill=\"currentColor\"/>" },
  { key: "heatmap", label: "Index Heatmap", path: "/heatmap", react: true, icon: "<rect x=\"3\" y=\"3\" width=\"7\" height=\"7\" rx=\"1\"/><rect x=\"14\" y=\"3\" width=\"7\" height=\"7\" rx=\"1\"/> <rect x=\"3\" y=\"14\" width=\"7\" height=\"7\" rx=\"1\"/><rect x=\"14\" y=\"14\" width=\"7\" height=\"7\" rx=\"1\"/>" },
  { key: "adx", label: "Daily ADX", path: "/live/adx", react: true, icon: "<path d=\"M3 3v18h18\"/><polyline points=\"6 15 10 11 13 13 20 6\"/><line x1=\"6\" y1=\"9\" x2=\"20\" y2=\"9\" stroke-dasharray=\"2 2\"/>" },
  { key: "trades", label: "Trade Journal", path: "/live/trades", react: true, icon: "<path d=\"M9 11l3 3L22 4\"/><path d=\"M21 12v7a2 2 0 01-2 2H5a2 2 0 01-2-2V5a2 2 0 012-2h11\"/>" },
  { key: "watchlist", label: "Watchlist", path: "/live/watchlist", react: true, icon: "<rect x=\"3\" y=\"3\" width=\"18\" height=\"18\" rx=\"2\"/> <line x1=\"9\" y1=\"9\" x2=\"15\" y2=\"9\"/><line x1=\"9\" y1=\"12\" x2=\"15\" y2=\"12\"/><line x1=\"9\" y1=\"15\" x2=\"13\" y2=\"15\"/> <circle cx=\"6\" cy=\"9\" r=\"1\" fill=\"currentColor\"/><circle cx=\"6\" cy=\"12\" r=\"1\" fill=\"currentColor\"/><circle cx=\"6\" cy=\"15\" r=\"1\" fill=\"currentColor\"/>" },
  { key: "chart", label: "Live Chart", path: "/live/chart", react: true, icon: "<path d=\"M4 20V6\"/><path d=\"M4 14l4-4 4 4 4-4 4 4\"/><circle cx=\"20\" cy=\"4\" r=\"1.6\" fill=\"currentColor\"/>" },
  { key: "ticker", label: "Live Ticker", path: "/live/ticker", react: true, icon: "<circle cx=\"12\" cy=\"12\" r=\"9\"/><circle cx=\"12\" cy=\"12\" r=\"3\" fill=\"currentColor\"/>" },
  { key: "orb", label: "ORB Signals", path: "/live/orb", react: true, icon: "<rect x=\"3\" y=\"10\" width=\"4\" height=\"10\" rx=\"1\"/> <rect x=\"10\" y=\"4\" width=\"4\" height=\"16\" rx=\"1\"/> <rect x=\"17\" y=\"7\" width=\"4\" height=\"13\" rx=\"1\"/> <path d=\"M3 7l7-3 7 2 4-2\"/>" },
  { key: "signals", label: "Signal Feed", path: "/signals", react: true, icon: "<path d=\"M13 2 L4 14 h7 l-1 8 10-13 h-7 z\"/>" },
  { key: "orb-report", label: "ORB Report", path: "/signals?source=ORB", react: true, icon: "<path d=\"M14 2H6a2 2 0 00-2 2v16a2 2 0 002 2h12a2 2 0 002-2V8z\"/> <polyline points=\"14 2 14 8 20 8\"/> <line x1=\"16\" y1=\"13\" x2=\"8\" y2=\"13\"/><line x1=\"16\" y1=\"17\" x2=\"8\" y2=\"17\"/> <polyline points=\"10 9 9 9 8 9\"/>" },
  { key: "pipeline", label: "Pipeline", path: "/admin/pipeline", react: true, admin: true, icon: "<circle cx=\"6\" cy=\"6\" r=\"2\"/><circle cx=\"6\" cy=\"18\" r=\"2\"/><circle cx=\"18\" cy=\"6\" r=\"2\"/><circle cx=\"18\" cy=\"18\" r=\"2\"/> <line x1=\"8\" y1=\"6\" x2=\"16\" y2=\"6\"/><line x1=\"6\" y1=\"8\" x2=\"6\" y2=\"16\"/><line x1=\"18\" y1=\"8\" x2=\"18\" y2=\"16\"/><line x1=\"8\" y1=\"18\" x2=\"16\" y2=\"18\"/>" },
  { key: "indicator-cache", label: "Indicator Cache", path: "/admin/cache/indicators", react: true, admin: true, icon: "<ellipse cx=\"12\" cy=\"5\" rx=\"9\" ry=\"3\"/><path d=\"M3 5v14c0 1.66 4 3 9 3s9-1.34 9-3V5\"/> <path d=\"M3 12c0 1.66 4 3 9 3s9-1.34 9-3\"/>" },
  { key: "news", label: "News Calendar", path: "/admin/news", react: true, admin: true, icon: "<rect x=\"3\" y=\"4\" width=\"18\" height=\"17\" rx=\"2\"/><line x1=\"16\" y1=\"2\" x2=\"16\" y2=\"6\"/> <line x1=\"8\" y1=\"2\" x2=\"8\" y2=\"6\"/><line x1=\"3\" y1=\"10\" x2=\"21\" y2=\"10\"/>" },
  { key: "briefing", label: "Pre-Market Briefing", path: "/briefing", react: true, icon: "<circle cx=\"12\" cy=\"12\" r=\"5\"/><line x1=\"12\" y1=\"1\" x2=\"12\" y2=\"3\"/><line x1=\"12\" y1=\"21\" x2=\"12\" y2=\"23\"/> <line x1=\"4.22\" y1=\"4.22\" x2=\"5.64\" y2=\"5.64\"/><line x1=\"18.36\" y1=\"18.36\" x2=\"19.78\" y2=\"19.78\"/> <line x1=\"1\" y1=\"12\" x2=\"3\" y2=\"12\"/><line x1=\"21\" y1=\"12\" x2=\"23\" y2=\"12\"/> <line x1=\"4.22\" y1=\"19.78\" x2=\"5.64\" y2=\"18.36\"/><line x1=\"18.36\" y1=\"5.64\" x2=\"19.78\" y2=\"4.22\"/>" },
  { key: "newsfeed", label: "News Feed", path: "/news", react: true, icon: "<path d=\"M4 22h16a2 2 0 002-2V4a2 2 0 00-2-2H8a2 2 0 00-2 2v16a2 2 0 01-2 2zm0 0a2 2 0 01-2-2v-9c0-1.1.9-2 2-2h2\"/> <path d=\"M18 14h-8m0 4h3M18 6h-8\"/>" },
  { key: "markets", label: "Global Markets", path: "/markets", react: true, icon: "<circle cx=\"12\" cy=\"12\" r=\"10\"/><path d=\"M2 12h20\"/><path d=\"M12 2a15 15 0 010 20\"/><path d=\"M12 2a15 15 0 000 20\"/>" },
  { key: "research", label: "AI Research", path: "/research", react: true, icon: "<circle cx=\"11\" cy=\"11\" r=\"7\"/><line x1=\"16.5\" y1=\"16.5\" x2=\"22\" y2=\"22\"/> <path d=\"M8 11h6M11 8v6\"/>" },
  { key: "paper", label: "Paper Trading", path: "/paper/sessions", react: true, icon: "<rect x=\"2\" y=\"3\" width=\"20\" height=\"18\" rx=\"2\"/> <path d=\"M8 12h4M8 16h8M8 8h8\"/> <circle cx=\"18\" cy=\"6\" r=\"3\" fill=\"currentColor\" stroke=\"none\"/>" },
  { key: "backtest", label: "Backtest", path: "/admin/backtest", react: true, admin: true, icon: "<path d=\"M3 3v18h18\"/><path d=\"M7 17l3-6 4 4 4-8\"/>" },
  { key: "portfolio", label: "Portfolio (AI)", path: "/portfolio", react: true, icon: "<path d=\"M3 3v18h18\"/><path d=\"M7 15l4-4 4 4 6-6\"/>" },
  { key: "jobs", label: "Candle Jobs", path: "/jobs", react: true, icon: "<circle cx=\"12\" cy=\"12\" r=\"9\"/><polyline points=\"12 7 12 12 15 15\"/>" },
  { key: "coverage", label: "Coverage", path: "/coverage", react: true, icon: "<rect x=\"3\" y=\"3\" width=\"18\" height=\"18\" rx=\"2\"/> <path d=\"M3 9h18M9 21V9\"/> <path d=\"M6 6h.01M12 6h.01\"/>" },
  { key: "screener", label: "F&O Screener", path: "/screener", react: true, icon: "<circle cx=\"11\" cy=\"11\" r=\"7\"/> <line x1=\"16.5\" y1=\"16.5\" x2=\"22\" y2=\"22\"/> <line x1=\"8\" y1=\"11\" x2=\"14\" y2=\"11\"/> <line x1=\"11\" y1=\"8\" x2=\"11\" y2=\"14\"/>" },
  { key: "hedge", label: "Hedge Comparison", path: "/hedge", react: true, icon: "<path d=\"M12 2L2 7l10 5 10-5-10-5z\"/> <path d=\"M2 17l10 5 10-5\"/> <path d=\"M2 12l10 5 10-5\"/>" },
  { key: "journal", label: "Trade Journal", path: "/journal", react: true, icon: "<rect x=\"4\" y=\"2\" width=\"16\" height=\"20\" rx=\"2\"/> <line x1=\"8\" y1=\"7\" x2=\"16\" y2=\"7\"/> <line x1=\"8\" y1=\"12\" x2=\"16\" y2=\"12\"/> <line x1=\"8\" y1=\"17\" x2=\"12\" y2=\"17\"/> <circle cx=\"17\" cy=\"17\" r=\"3\" fill=\"currentColor\" stroke=\"none\"/> <path d=\"M16 17h2M17 16v2\" stroke=\"white\" stroke-width=\"1.2\" stroke-linecap=\"round\"/>" },
  { key: "instruments", label: "Instruments", path: "/admin/instruments", react: true, admin: true, icon: "<rect x=\"3\" y=\"4\" width=\"18\" height=\"4\" rx=\"1\"/><rect x=\"3\" y=\"12\" width=\"18\" height=\"4\" rx=\"1\"/> <line x1=\"7\" y1=\"4\" x2=\"7\" y2=\"8\"/><line x1=\"17\" y1=\"12\" x2=\"17\" y2=\"16\"/>" },
  { key: "users", label: "Users", path: "/admin/users", react: true, admin: true, icon: "<path d=\"M17 21v-2a4 4 0 0 0-4-4H5a4 4 0 0 0-4 4v2\"/> <circle cx=\"9\" cy=\"7\" r=\"4\"/> <path d=\"M23 21v-2a4 4 0 0 0-3-3.87\"/> <path d=\"M16 3.13a4 4 0 0 1 0 7.75\"/>" },
  { key: "audit", label: "Audit Log", path: "/admin/audit", react: true, admin: true, icon: "<path d=\"M12 2 L20 6 V12 C20 17 16.5 20.7 12 22 C7.5 20.7 4 17 4 12 V6 Z\"/> <path d=\"M9 12l2 2 4-4\"/>" },
  { key: "account", label: "My account", path: "/account", react: true, icon: "<path d=\"M20 21v-2a4 4 0 0 0-4-4H8a4 4 0 0 0-4 4v2\"/> <circle cx=\"12\" cy=\"7\" r=\"4\"/>" },
]

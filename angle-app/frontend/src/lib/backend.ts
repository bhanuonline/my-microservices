/**
 * Where Spring lives, for full-page navigations (login, logout, legacy pages).
 * Empty in production (same origin); http://localhost:9010 in `npm run dev`.
 */
export const BACKEND_ORIGIN: string = import.meta.env.VITE_BACKEND_ORIGIN ?? ''

export const backendUrl = (path: string) => `${BACKEND_ORIGIN}${path}`

/** React pages that work signed out (or mid-2FA). A 401 there must not bounce to login. */
export const isPublicPage = () => {
  const p = window.location.pathname
  return p.startsWith('/app/auth/') || p === '/app/welcome'
}

export function goToLogin() {
  if (isPublicPage()) return // already on a sign-in page — redirecting would loop
  window.location.href = backendUrl('/auth/login')
}

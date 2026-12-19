import { useEffect, useState } from 'react'

/**
 * GET /auth/session (AuthSessionController) — CSRF token + who is signed in.
 * Not under /api: the sign-in forms post natively to Spring's web chain
 * (/auth/login, /auth/2fa, /auth/signup, /logout), which checks this token.
 */
export type AuthSession = {
  csrf?: { parameterName: string; headerName: string; token: string }
  username: string | null
  twoFactorPending: boolean
  rememberMeParameter: string
  signup: { enabled: boolean; minPasswordLength: number; requireLetterAndDigit: boolean }
}

export const getAuthSession = (): Promise<AuthSession> =>
  fetch('/auth/session', { credentials: 'include', cache: 'no-store', headers: { Accept: 'application/json' } }).then((r) => {
    if (!r.ok) throw new Error(`Could not reach the server (${r.status})`)
    return r.json()
  })

export function useAuthSession() {
  const [session, setSession] = useState<AuthSession | null>(null)
  const [error, setError] = useState<string | null>(null)
  useEffect(() => {
    getAuthSession().then(setSession).catch((e) => setError(e?.message ?? 'Could not reach the server'))
  }, [])
  return { session, error }
}

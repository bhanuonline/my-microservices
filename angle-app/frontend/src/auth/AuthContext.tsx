import { createContext, ReactNode, useContext, useEffect, useState } from 'react'
import { getMe, Me } from '../api/auth'

type AuthState = { me: Me | null; loading: boolean; error: string | null }

const AuthContext = createContext<AuthState>({ me: null, loading: true, error: null })

/**
 * Loads the logged-in user once (GET /api/auth/me). Login itself stays on
 * Spring's /auth/login page; a 401 here makes the API client redirect there.
 */
export function AuthProvider({ children }: { children: ReactNode }) {
  const [state, setState] = useState<AuthState>({ me: null, loading: true, error: null })

  useEffect(() => {
    getMe()
      .then((me) => setState({ me, loading: false, error: null }))
      .catch((e) => setState({ me: null, loading: false, error: e?.message ?? 'Could not load user' }))
  }, [])

  return <AuthContext.Provider value={state}>{children}</AuthContext.Provider>
}

export const useAuth = () => useContext(AuthContext)

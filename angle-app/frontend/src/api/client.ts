import axios from 'axios'
import { goToLogin } from '../lib/backend'

/**
 * Calls Spring's /api/** with the browser's login session cookie.
 *
 * X-Requested-With tells Spring to answer a missing/expired login with a plain
 * 401 (no Basic-auth browser popup) — see ApiAuthenticationEntryPoint.
 * On 401 we send the user to the Spring login page.
 */
export const api = axios.create({
  baseURL: '/api',
  timeout: 15_000,
  withCredentials: true,
  headers: { 'X-Requested-With': 'XMLHttpRequest' }
})

api.interceptors.response.use(
  (res) => res,
  (err) => {
    if (err?.response?.status === 401) goToLogin()
    return Promise.reject(err)
  }
)

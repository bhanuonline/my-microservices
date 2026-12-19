import { api } from './client'

// AccountApiController — /api/account/**

export type Account = {
  username: string
  role: string // ROLE_ADMIN / ROLE_USER
  enabled: boolean
  email: string | null
  createdAt: string | null
  lastLoginAt: string | null
  passwordChangedAt: string | null
  totpEnabled: boolean
  totpEnabledAt: string | null
}

export type TotpEnrolment = { username: string; secret: string; qrDataUri: string }

type Ok = { ok: boolean; message: string }
const msg = (p: Promise<{ data: Ok }>) => p.then((r) => r.data.message)

export const getAccount = () => api.get<Account>('/account').then((r) => r.data)

export const changePassword = (currentPassword: string, newPassword: string, confirmPassword: string) =>
  msg(api.post<Ok>('/account/password', { currentPassword, newPassword, confirmPassword }))

export const changeEmail = (email: string) => msg(api.post<Ok>('/account/email', { email }))

/** Generates a NEW secret each call (invalidates any earlier QR). */
export const startTotp = () => api.post<TotpEnrolment>('/account/2fa/setup').then((r) => r.data)

export const enableTotp = (code: string) => msg(api.post<Ok>('/account/2fa/enable', { code }))

export const disableTotp = (confirm: string) => msg(api.post<Ok>('/account/2fa/disable', { confirm }))

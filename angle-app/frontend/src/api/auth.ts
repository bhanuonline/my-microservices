import { api } from './client'

export type Me = {
  username: string
  roles: string[]
  admin: boolean
}

export const getMe = () => api.get<Me>('/auth/me').then((r) => r.data)

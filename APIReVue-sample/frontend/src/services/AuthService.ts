import api from '../api/http'
import type { LoginRequest, LoginResponse } from '../models/auth'
import type { User } from '../models/User'

export const AuthService = {
  async login(body: LoginRequest): Promise<LoginResponse> {
    const { data } = await api.post<LoginResponse>('/auth/login', body)
    localStorage.setItem('token', data.token)
    return data
  },

  async logout(): Promise<void> {
    await api.post('/auth/logout')
    localStorage.removeItem('token')
  },

  async me(): Promise<User> {
    const { data } = await api.get<User>('/auth/me')
    return data
  },
}

export default AuthService

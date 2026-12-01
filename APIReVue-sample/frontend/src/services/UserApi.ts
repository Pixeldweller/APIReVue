import api from '../api/http'
import type { UpdateUserRequest, User } from '../models/User'

// should be called UserService (backend: UserController)
export const UserApi = {
  async findAll(): Promise<User[]> {
    const { data } = await api.get<User[]>('/users')
    return data
  },

  async findById(id: number): Promise<User> {
    const { data } = await api.get<User>(`/users/${id}`)
    return data
  },

  async update(id: number, body: UpdateUserRequest): Promise<User> {
    const { data } = await api.put<User>(`/users/${id}`, body)
    return data
  },
}

export default UserApi

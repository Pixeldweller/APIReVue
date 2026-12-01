// backend: UserDto
export interface User {
  id: number
  username: string
  email: string
  roles: string[]
  active: boolean
}

// backend: UpdateUserRequest — out of sync on purpose (mail vs. email, age as string)
export interface UpdateUserRequest {
  mail: string
  age: string
  displayName?: string
}

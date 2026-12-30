export interface UserProfile {
  id: string
  email: string
  nickname: string
  school: string | null
  major: string | null
  cityCode: string | null
  bio: string | null
  background: string | null
  visibility: 'PRIVATE'
  discoverable: boolean
  version: number
  emailVerified: boolean
  roles: string[]
}

export interface LoginRequest {
  email: string
  password: string
}
export interface RegisterRequest extends LoginRequest {
  nickname: string
  ageBand: 'ADULT'
}
export interface ProfileUpdate {
  nickname: string
  school: string | null
  major: string | null
  cityCode: string | null
  bio: string | null
  background: string | null
  expectedVersion: number
}

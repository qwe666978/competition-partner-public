import { ApiError, http, refreshCsrf } from '../../api/http'
import type { LoginRequest, ProfileUpdate, RegisterRequest, UserProfile } from './types'

export const authApi = {
  async register(input: RegisterRequest): Promise<UserProfile> {
    const response = await http.post<{ data: UserProfile }>('/auth/register', input)
    return response.data.data
  },
  async login(input: LoginRequest): Promise<UserProfile> {
    const response = await http.post<{ data: UserProfile }>('/auth/login', input)
    // 登录成功必须包含用户标识，不能用跳转响应建立身份。
    if (response.status !== 200 || !response.data?.data?.id) {
      throw new ApiError(503, {
        code: 'LOGIN_RESPONSE_INVALID',
        message: '未获取到本站登录信息，请刷新后重试。',
      })
    }
    // Login rotates the session and invalidates the previous CSRF token.
    await refreshCsrf()
    return response.data.data
  },
  async logout(): Promise<void> {
    await http.post('/auth/logout')
    await refreshCsrf()
  },
  async me(): Promise<UserProfile> {
    return (await http.get<{ data: UserProfile }>('/me')).data.data
  },
  async updateProfile(input: ProfileUpdate): Promise<UserProfile> {
    return (await http.patch<{ data: UserProfile }>('/me', input)).data.data
  },
}

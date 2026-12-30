import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { ApiError } from '../api/http'
import { authApi } from '../features/auth/api'
import { useSessionStore } from './session'
import type { UserProfile } from '../features/auth/types'

vi.mock('../features/auth/api', () => ({
  authApi: { me: vi.fn(), login: vi.fn(), logout: vi.fn(), updateProfile: vi.fn() },
}))
const profile: UserProfile = {
  id: '9007199254740993',
  email: 'test@example.com',
  nickname: '测试者',
  school: null,
  major: null,
  cityCode: null,
  bio: null,
  background: null,
  visibility: 'PRIVATE',
  discoverable: false,
  version: 0,
  emailVerified: false,
  roles: ['USER'],
}
beforeEach(() => setActivePinia(createPinia()))

describe('session state', () => {
  it('keeps the signed-in demo identity in the same store', async () => {
    vi.mocked(authApi.login).mockResolvedValueOnce(profile)
    const store = useSessionStore()
    const generation = store.authGeneration
    expect(
      await store.login({ email: 'user@example.test', password: 'test-password' }),
    ).toBeUndefined()
    expect(store.user).toEqual(profile)
    expect(store.authGeneration).toBe(generation + 1)
  })
  it('treats an expired session as logged out', async () => {
    vi.mocked(authApi.me).mockRejectedValue(
      new ApiError(401, { code: 'UNAUTHENTICATED', message: '未登录' }),
    )
    const store = useSessionStore()
    store.user = profile
    await store.restoreSession()
    expect(store.user).toBeNull()
    expect(store.error).toBe('')
    expect(store.initialized).toBe(true)
  })
  it('keeps a service failure distinguishable from no account', async () => {
    vi.mocked(authApi.me).mockRejectedValue(
      new ApiError(0, { code: 'NETWORK_ERROR', message: '无法连接服务' }),
    )
    const store = useSessionStore()
    await store.restoreSession()
    expect(store.error).toBe('无法连接服务')
    expect(store.loading).toBe(false)
  })
  it('uses the server profile after login and clears it after logout', async () => {
    vi.mocked(authApi.login).mockResolvedValue(profile)
    vi.mocked(authApi.logout).mockResolvedValue(undefined)
    const store = useSessionStore()
    await store.login({ email: profile.email, password: 'test-password-123' })
    expect(store.user?.id).toBe('9007199254740993')
    await store.logout()
    expect(store.user).toBeNull()
  })
  it('cannot clear a later login, even when the same account logs in again', async () => {
    const store = useSessionStore()
    vi.mocked(authApi.login).mockResolvedValue(profile)
    await store.login({ email: profile.email, password: 'test-password-123' })
    const oldGeneration = store.authGeneration
    await store.login({ email: profile.email, password: 'test-password-123' })
    expect(store.clearIfCurrent(profile.id, oldGeneration)).toBe(false)
    expect(store.user?.id).toBe(profile.id)
    expect(store.clearIfCurrent(profile.id, store.authGeneration)).toBe(true)
    expect(store.user).toBeNull()
  })
  it('does not let a late session restore replace a newer login', async () => {
    let resolve!: (value: UserProfile) => void
    vi.mocked(authApi.me).mockReturnValueOnce(new Promise((done) => (resolve = done)))
    const store = useSessionStore()
    const pending = store.restoreSession()
    const another = { ...profile, id: '2', nickname: '新登录测试者' }
    vi.mocked(authApi.login).mockResolvedValueOnce(another)
    await store.login({ email: another.email, password: 'test-password-123' })
    resolve(profile)
    await pending
    expect(store.user?.id).toBe('2')
    expect(store.loading).toBe(false)
  })
})

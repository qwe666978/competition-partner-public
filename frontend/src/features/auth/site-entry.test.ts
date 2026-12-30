import { afterEach, describe, expect, it, vi } from 'vitest'
import { authApi } from './api'
import { http, refreshCsrf } from '../../api/http'
import { afterLogin } from './login-return'
import { esportsEnabled, loadFeatures } from '../release/features'

vi.mock('../../api/http', async (original) => ({
  ...(await original<typeof import('../../api/http')>()),
  http: { post: vi.fn(), get: vi.fn() },
  refreshCsrf: vi.fn(),
}))
afterEach(() => {
  esportsEnabled.value = false
  vi.clearAllMocks()
})

describe('same-origin login', () => {
  it('rejects a response without an authenticated user', async () => {
    vi.mocked(http.post).mockResolvedValueOnce({
      status: 204,
      headers: { location: 'https://example.invalid' },
    })
    await expect(
      authApi.login({ email: 'one@example.test', password: 'example' }),
    ).rejects.toMatchObject({
      status: 503,
      details: { code: 'LOGIN_RESPONSE_INVALID' },
    })
    expect(refreshCsrf).not.toHaveBeenCalled()
  })
  it.each(['one@example.test', 'two@example.test'])(
    'sends %s only once to this backend and renews CSRF',
    async (email) => {
      const input = { email, password: 'example' }
      vi.mocked(http.post).mockResolvedValueOnce({ status: 200, data: { data: { id: '41' } } })
      expect(await authApi.login(input)).toEqual({ id: '41' })
      expect(http.post).toHaveBeenCalledExactlyOnceWith('/auth/login', input)
      expect(refreshCsrf).toHaveBeenCalledOnce()
    },
  )
  it.each([
    'http://127.0.0.1:8000/account',
    '//example.test/account',
    '/login',
    '/admin',
    '/register',
  ])('rejects unsafe return path %s', (next) => {
    expect(afterLogin({ next })).toEqual({ path: '/account' })
  })
  it('keeps intended same-site destinations', () => {
    expect(afterLogin({ next: '/account/teams' })).toEqual({ path: '/account/teams', query: {} })
  })
  it.each([true, false])('reads the esports feature switch (%s)', async (flag) => {
    vi.mocked(http.get).mockResolvedValueOnce({
      data: { data: { esportsEnabled: flag } },
    })
    await loadFeatures()
    expect(esportsEnabled.value).toBe(flag)
  })
})

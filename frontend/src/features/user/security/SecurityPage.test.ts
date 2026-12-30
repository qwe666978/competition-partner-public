import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import { flushPromises, mount } from '@vue/test-utils'
import { ApiError } from '../../../api/http'
import { useSessionStore } from '../../../stores/session'
import { authApi } from '../../auth/api'
import type { UserProfile } from '../../auth/types'
import SecurityPage from './SecurityPage.vue'
import { securityApi } from './api'
import type { SecuritySession } from './types'

vi.mock('./api', () => ({
  securityApi: { read: vi.fn(), changePassword: vi.fn(), revokeSessions: vi.fn() },
}))
vi.mock('../../auth/api', () => ({ authApi: { login: vi.fn() } }))
const details: SecuritySession = {
  sessionStartedAt: '2026-11-04T00:00:00Z',
  absoluteExpiresAt: '2026-11-04T08:00:00Z',
}
const profile: UserProfile = {
  id: '1',
  email: 'security-ui@example.test',
  nickname: '安全页测试者',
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
function deferred<T>() {
  let resolve!: (value: T) => void
  const promise = new Promise<T>((done) => (resolve = done))
  return { promise, resolve }
}
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(securityApi.read).mockResolvedValue(details)
  vi.mocked(securityApi.changePassword).mockResolvedValue(undefined)
  vi.mocked(securityApi.revokeSessions).mockResolvedValue(undefined)
})
async function setup(loggedIn = true) {
  const pinia = createPinia()
  setActivePinia(pinia)
  const session = useSessionStore()
  session.initialized = true
  if (loggedIn) session.user = { ...profile }
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/account/security', name: 'security', component: SecurityPage },
      { path: '/account/security/recovery', component: { template: '<p>找回密码</p>' } },
      { path: '/login', name: 'login', component: { template: '<p>登录页</p>' } },
      { path: '/', component: { template: '<p>首页</p>' } },
      { path: '/account', component: { template: '<p>个人中心</p>' } },
      { path: '/account/matching-profile', component: { template: '<p>合作资料</p>' } },
    ],
  })
  await router.push('/account/security')
  const wrapper = mount(SecurityPage, { global: { plugins: [pinia, router] } })
  await flushPromises()
  return { wrapper, session, router }
}
async function fillPassword(wrapper: Awaited<ReturnType<typeof setup>>['wrapper']) {
  await wrapper.get('#security-current-password').setValue('Original-test-passphrase')
  await wrapper.get('#security-new-password').setValue('New-test-passphrase-42')
  await wrapper.get('#security-confirm-password').setValue('New-test-passphrase-42')
}

describe('account security page', () => {
  it('keeps guests outside private security information', async () => {
    const { wrapper } = await setup(false)
    expect(wrapper.text()).toContain('登录后管理账号安全')
    expect(securityApi.read).not.toHaveBeenCalled()
  })
  it('shows server expiry information and retries an unavailable read', async () => {
    vi.mocked(securityApi.read).mockRejectedValueOnce(
      new ApiError(503, { code: 'UNAVAILABLE', message: '测试暂不可用' }),
    )
    const { wrapper } = await setup()
    expect(wrapper.text()).toContain('测试暂不可用')
    await wrapper.get('button').trigger('click')
    await flushPromises()
    expect(wrapper.text()).toContain('最晚重新登录时间')
    expect(wrapper.text()).toContain('修改密码')
  })
  it('does not submit incomplete or mismatched new passwords', async () => {
    const { wrapper } = await setup()
    await wrapper.findAll('form')[0]!.trigger('submit')
    expect(wrapper.text()).toContain('请输入当前密码')
    await fillPassword(wrapper)
    await wrapper.get('#security-confirm-password').setValue('Different-test-passphrase')
    await wrapper.findAll('form')[0]!.trigger('submit')
    expect(wrapper.text()).toContain('两次输入的新密码不一致')
    expect(securityApi.changePassword).not.toHaveBeenCalled()
  })
  it('accepts exactly six symbols after rejecting five', async () => {
    const { wrapper } = await setup()
    expect(wrapper.get('#security-password-help').text()).toContain('至少 6 个字符')
    await wrapper.get('#security-current-password').setValue('Original-test-passphrase')
    for (const next of ['!@#$%', '!@#$%^']) {
      await wrapper.get('#security-new-password').setValue(next)
      await wrapper.get('#security-confirm-password').setValue(next)
      await wrapper.get('form').trigger('submit')
      await flushPromises()
      if (next.length === 5) expect(securityApi.changePassword).not.toHaveBeenCalled()
    }
    expect(securityApi.changePassword).toHaveBeenCalledExactlyOnceWith({
      currentPassword: 'Original-test-passphrase',
      newPassword: '!@#$%^',
    })
  })
  it('clears only the current session after a successful password change', async () => {
    const { wrapper, session, router } = await setup()
    await fillPassword(wrapper)
    await wrapper.findAll('form')[0]!.trigger('submit')
    await flushPromises()
    expect(securityApi.changePassword).toHaveBeenCalledWith({
      currentPassword: 'Original-test-passphrase',
      newPassword: 'New-test-passphrase-42',
    })
    expect(session.user).toBeNull()
    expect(router.currentRoute.value.query.passwordChanged).toBe('1')
  })
  it('reports current-password errors without clearing a valid login', async () => {
    vi.mocked(securityApi.changePassword).mockRejectedValueOnce(
      new ApiError(400, { code: 'CURRENT_PASSWORD_INVALID', message: '当前密码不正确' }),
    )
    const { wrapper, session } = await setup()
    await fillPassword(wrapper)
    await wrapper.findAll('form')[0]!.trigger('submit')
    await flushPromises()
    expect(wrapper.text()).toContain('当前密码不正确')
    expect(session.user?.id).toBe('1')
    expect(
      wrapper.findAll('button').some((button) => button.attributes('disabled') === undefined),
    ).toBe(true)
  })
  it('does not replay an action after a changed security state', async () => {
    vi.mocked(securityApi.changePassword).mockRejectedValueOnce(
      new ApiError(409, { code: 'SECURITY_STATE_CHANGED', message: '登录状态已变化' }),
    )
    const { wrapper } = await setup()
    await fillPassword(wrapper)
    await wrapper.findAll('form')[0]!.trigger('submit')
    await flushPromises()
    await wrapper.findAll('form')[0]!.trigger('submit')
    await flushPromises()
    expect(wrapper.text()).toContain('登录状态已变化')
    expect(securityApi.changePassword).toHaveBeenCalledTimes(1)
    expect(
      wrapper.findAll('button').every((button) => button.attributes('disabled') !== undefined),
    ).toBe(true)
  })
  it('does not let a previous account read replace the new account view', async () => {
    const old = deferred<SecuritySession>()
    vi.mocked(securityApi.read).mockReturnValueOnce(old.promise)
    const { wrapper, session } = await setup()
    vi.mocked(securityApi.read).mockResolvedValueOnce({
      sessionStartedAt: '2027-11-05T00:00:00Z',
      absoluteExpiresAt: '2027-11-05T08:00:00Z',
    })
    session.user = { ...profile, id: '2' }
    await flushPromises()
    old.resolve(details)
    await flushPromises()
    expect(wrapper.text()).toContain('2027')
    expect(wrapper.text()).not.toContain('2026')
  })
  it('does not let an old successful mutation clear a newer login', async () => {
    const old = deferred<void>()
    vi.mocked(securityApi.changePassword).mockReturnValueOnce(old.promise)
    const { wrapper, session, router } = await setup()
    await fillPassword(wrapper)
    await wrapper.findAll('form')[0]!.trigger('submit')
    const next = { ...profile, id: '2' }
    vi.mocked(authApi.login).mockResolvedValueOnce(next)
    await session.login({ email: next.email, password: 'Independent-test-password' })
    await flushPromises()
    old.resolve()
    await flushPromises()
    expect(session.user?.id).toBe('2')
    expect(router.currentRoute.value.path).toBe('/account/security')
    expect((wrapper.get('#security-current-password').element as HTMLInputElement).value).toBe('')
  })
  it('requires a current password before revoking all sessions', async () => {
    const { wrapper, session, router } = await setup()
    await wrapper.findAll('form')[1]!.trigger('submit')
    expect(securityApi.revokeSessions).not.toHaveBeenCalled()
    await wrapper.get('#revoke-current-password').setValue('Original-test-passphrase')
    await wrapper.findAll('form')[1]!.trigger('submit')
    await flushPromises()
    expect(securityApi.revokeSessions).toHaveBeenCalledWith('Original-test-passphrase')
    expect(session.user).toBeNull()
    expect(router.currentRoute.value.query.sessionsRevoked).toBe('1')
  })
})

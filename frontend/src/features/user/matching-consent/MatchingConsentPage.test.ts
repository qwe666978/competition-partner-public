import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { ApiError } from '../../../api/http'
import { useSessionStore } from '../../../stores/session'
import { matchingConsentApi, type MatchingConsent } from './api'
import MatchingConsentPage from './MatchingConsentPage.vue'

vi.mock('./api', () => ({ matchingConsentApi: { read: vi.fn(), save: vi.fn() } }))
const empty: MatchingConsent = { version: 0, useFields: [], displayFields: [] }
const selected: MatchingConsent = { version: 3, useFields: ['SKILLS'], displayFields: ['SKILLS'] }
const wrappers: VueWrapper[] = []
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(matchingConsentApi.read).mockResolvedValue(structuredClone(empty))
  vi.mocked(matchingConsentApi.save).mockResolvedValue({ ...empty, version: 1 })
})
afterEach(() => wrappers.splice(0).forEach((wrapper) => wrapper.unmount()))
async function setup(loggedIn = true) {
  const pinia = createPinia()
  setActivePinia(pinia)
  const session = useSessionStore()
  session.initialized = true
  if (loggedIn)
    session.user = {
      id: '1',
      email: 'consent@example.test',
      nickname: '授权测试',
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
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/account/matching-consent', component: MatchingConsentPage },
      ...[
        '/account',
        '/account/matching-profile',
        '/account/security',
        '/account/invitation-settings',
        '/login',
      ].map((path) => ({ path, component: { template: '<p>测试目标</p>' } })),
    ],
  })
  await router.push('/account/matching-consent')
  const wrapper = mount(MatchingConsentPage, { global: { plugins: [pinia, router] } })
  wrappers.push(wrapper)
  await flushPromises()
  return { wrapper, session }
}
function button(wrapper: VueWrapper, name: string) {
  return wrapper.findAll('button').find((node) => node.text().includes(name))!
}
const checkbox = (wrapper: VueWrapper, index: number) =>
  wrapper.findAll('input[type=checkbox]')[index]!
function deferred<T>() {
  let resolve!: (value: T) => void
  let reject!: (reason: unknown) => void
  const promise = new Promise<T>((yes, no) => {
    resolve = yes
    reject = no
  })
  return { promise, resolve, reject }
}

describe('本人匹配字段授权页面（模拟接口的组件测试）', () => {
  it('游客不读取授权', async () => {
    const { wrapper } = await setup(false)
    expect(wrapper.text()).toContain('登录后管理匹配授权')
    expect(matchingConsentApi.read).not.toHaveBeenCalled()
  })
  it('默认八项关闭，没有自动保存或扩大其他开关', async () => {
    const { wrapper, session } = await setup()
    expect(wrapper.findAll('input[type=checkbox]')).toHaveLength(8)
    expect(wrapper.findAll('input:checked')).toHaveLength(0)
    expect(matchingConsentApi.save).not.toHaveBeenCalled()
    expect(session.user?.discoverable).toBe(false)
    expect(wrapper.text()).toContain('队长推荐还需要对应的摘要展示授权')
  })
  it('显示读取中并禁止提前保存', async () => {
    const pending = deferred<MatchingConsent>()
    vi.mocked(matchingConsentApi.read).mockReturnValueOnce(pending.promise)
    const { wrapper } = await setup()
    expect(wrapper.find('[aria-label="正在读取匹配授权"]').exists()).toBe(true)
    expect(wrapper.find('form').exists()).toBe(false)
    pending.resolve(empty)
    await flushPromises()
    expect(wrapper.find('form').exists()).toBe(true)
  })
  it('读取失败后可以显式重试', async () => {
    vi.mocked(matchingConsentApi.read).mockRejectedValueOnce(
      new ApiError(503, { code: 'TEST', message: '测试服务不可用' }),
    )
    const { wrapper } = await setup()
    expect(wrapper.text()).toContain('测试服务不可用')
    await button(wrapper, '重新加载').trigger('click')
    await flushPromises()
    expect(wrapper.find('form').exists()).toBe(true)
  })
  it('展示未获使用许可时拒绝整次保存，不自动勾选使用', async () => {
    const { wrapper } = await setup()
    await checkbox(wrapper, 1).setValue(true)
    expect(wrapper.get('[role=alert]').text()).toContain('有摘要展示尚未允许匹配使用')
    expect((checkbox(wrapper, 0).element as HTMLInputElement).checked).toBe(false)
    await wrapper.get('form').trigger('submit')
    expect(matchingConsentApi.save).not.toHaveBeenCalled()
  })
  it('取消使用不会偷偷取消展示，须由本人纠正', async () => {
    vi.mocked(matchingConsentApi.read).mockResolvedValueOnce(structuredClone(selected))
    const { wrapper } = await setup()
    await checkbox(wrapper, 0).setValue(false)
    expect((checkbox(wrapper, 1).element as HTMLInputElement).checked).toBe(true)
    expect(button(wrapper, '保存匹配授权').attributes('disabled')).toBeDefined()
    await checkbox(wrapper, 1).setValue(false)
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(matchingConsentApi.save).toHaveBeenCalledWith({
      expectedVersion: 3,
      useFields: [],
      displayFields: [],
    })
  })
  it('只发送本人版本及选择，不附带身份、原资料或其他设置', async () => {
    const { wrapper } = await setup()
    await checkbox(wrapper, 0).setValue(true)
    await checkbox(wrapper, 1).setValue(true)
    vi.mocked(matchingConsentApi.save).mockResolvedValueOnce({ ...selected, version: 1 })
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(matchingConsentApi.save).toHaveBeenCalledExactlyOnceWith({
      expectedVersion: 0,
      useFields: ['SKILLS'],
      displayFields: ['SKILLS'],
    })
    expect(wrapper.text()).toContain('匹配字段授权已保存')
  })
  it('保存期间阻止重复提交及修改，采用返回的新版本', async () => {
    const pending = deferred<MatchingConsent>()
    vi.mocked(matchingConsentApi.save).mockReturnValueOnce(pending.promise)
    const { wrapper } = await setup()
    await wrapper.get('form').trigger('submit')
    await wrapper.get('form').trigger('submit')
    expect(matchingConsentApi.save).toHaveBeenCalledTimes(1)
    expect(wrapper.get('fieldset').attributes('disabled')).toBeDefined()
    pending.resolve({ ...empty, version: 1 })
    await flushPromises()
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(matchingConsentApi.save).toHaveBeenLastCalledWith({
      expectedVersion: 1,
      useFields: [],
      displayFields: [],
    })
  })
  it('冲突保留选择且禁止覆盖，显式重读才解除', async () => {
    vi.mocked(matchingConsentApi.save).mockRejectedValueOnce(
      new ApiError(409, { code: 'MATCH_CONSENT_CHANGED', message: '冲突' }),
    )
    const { wrapper } = await setup()
    await checkbox(wrapper, 4).setValue(true)
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(wrapper.text()).toContain('本页选择已保留')
    expect((checkbox(wrapper, 4).element as HTMLInputElement).checked).toBe(true)
    await wrapper.get('form').trigger('submit')
    expect(matchingConsentApi.save).toHaveBeenCalledTimes(1)
    vi.mocked(matchingConsentApi.read).mockResolvedValueOnce(structuredClone(selected))
    await button(wrapper, '读取服务器版本').trigger('click')
    await flushPromises()
    expect((checkbox(wrapper, 0).element as HTMLInputElement).checked).toBe(true)
    expect((checkbox(wrapper, 4).element as HTMLInputElement).checked).toBe(false)
    expect(button(wrapper, '保存匹配授权').attributes('disabled')).toBeUndefined()
  })
  it.each([0, 401, 403, 429, 500])('保存失败%s不自动重试，重读前锁定写入', async (status) => {
    vi.mocked(matchingConsentApi.save).mockRejectedValueOnce(
      new ApiError(status, { code: 'TEST', message: '测试失败' }),
    )
    const { wrapper } = await setup()
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(wrapper.text()).toContain('页面不会自动重试保存')
    await wrapper.get('form').trigger('submit')
    expect(matchingConsentApi.save).toHaveBeenCalledTimes(1)
    expect(button(wrapper, '保存匹配授权').attributes('disabled')).toBeDefined()
  })
  it('校验400允许修改后重试，仍显示服务端信息', async () => {
    vi.mocked(matchingConsentApi.save).mockRejectedValueOnce(
      new ApiError(400, { code: 'TEST', message: '请核对字段' }),
    )
    const { wrapper } = await setup()
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(wrapper.text()).toContain('请核对字段')
    expect(button(wrapper, '保存匹配授权').attributes('disabled')).toBeUndefined()
  })
  it('冲突后的重读失败仍保留选择且不可保存', async () => {
    vi.mocked(matchingConsentApi.save).mockRejectedValueOnce(
      new ApiError(409, { code: 'TEST', message: '冲突' }),
    )
    const { wrapper } = await setup()
    await checkbox(wrapper, 6).setValue(true)
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    vi.mocked(matchingConsentApi.read).mockRejectedValueOnce(
      new ApiError(503, { code: 'TEST', message: '读取失败' }),
    )
    await button(wrapper, '读取服务器版本').trigger('click')
    await flushPromises()
    expect((checkbox(wrapper, 6).element as HTMLInputElement).checked).toBe(true)
    expect(button(wrapper, '保存匹配授权').attributes('disabled')).toBeDefined()
  })
  it('切换账号丢弃迟到读取，避免跨账号展示', async () => {
    const pending = deferred<MatchingConsent>()
    vi.mocked(matchingConsentApi.read).mockReturnValueOnce(pending.promise)
    const { wrapper, session } = await setup()
    session.user = { ...session.user!, id: '2' }
    await flushPromises()
    pending.resolve(selected)
    await flushPromises()
    expect(wrapper.findAll('input:checked')).toHaveLength(0)
  })
  it('同一账号重新登录的会话代次改变，也丢弃旧保存', async () => {
    const pending = deferred<MatchingConsent>()
    vi.mocked(matchingConsentApi.save).mockReturnValueOnce(pending.promise)
    const { wrapper, session } = await setup()
    await wrapper.get('form').trigger('submit')
    session.authGeneration++
    await flushPromises()
    pending.resolve(selected)
    await flushPromises()
    expect(wrapper.findAll('input:checked')).toHaveLength(0)
    expect(wrapper.text()).not.toContain('匹配字段授权已保存')
  })
  it('退出后旧保存失败不能把错误放到游客页面', async () => {
    const pending = deferred<MatchingConsent>()
    vi.mocked(matchingConsentApi.save).mockReturnValueOnce(pending.promise)
    const { wrapper, session } = await setup()
    await wrapper.get('form').trigger('submit')
    session.user = null
    await flushPromises()
    pending.reject(new ApiError(403, { code: 'TEST', message: '旧请求错误' }))
    await flushPromises()
    expect(wrapper.text()).toContain('登录后管理匹配授权')
    expect(wrapper.text()).not.toContain('旧请求错误')
  })
})

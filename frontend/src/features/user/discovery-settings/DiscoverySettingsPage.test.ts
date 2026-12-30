import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { ApiError } from '../../../api/http'
import { useSessionStore } from '../../../stores/session'
import { discoverySettingsApi, type DiscoverySettings } from './api'
import DiscoverySettingsPage from './DiscoverySettingsPage.vue'

vi.mock('./api', () => ({ discoverySettingsApi: { read: vi.fn(), save: vi.fn() } }))
const wrappers: VueWrapper[] = []
const empty: DiscoverySettings = { enabled: false, version: 0 }
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(discoverySettingsApi.read).mockResolvedValue({ ...empty })
  vi.mocked(discoverySettingsApi.save).mockResolvedValue({ enabled: true, version: 1 })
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
      email: 'discovery-ui@example.test',
      nickname: '发现设置测试',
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
      { path: '/account/discovery-settings', component: DiscoverySettingsPage },
      ...[
        '/account',
        '/account/matching-profile',
        '/account/matching-consent',
        '/account/security',
        '/account/invitation-settings',
        '/login',
      ].map((path) => ({ path, component: { template: '<p>测试目标</p>' } })),
    ],
  })
  await router.push('/account/discovery-settings')
  const wrapper = mount(DiscoverySettingsPage, { global: { plugins: [pinia, router] } })
  wrappers.push(wrapper)
  await flushPromises()
  return { wrapper, session }
}
const choice = (wrapper: VueWrapper) => wrapper.findAll('input[type=checkbox]')[0]!
const confirm = (wrapper: VueWrapper) => wrapper.findAll('input[type=checkbox]')[1]!
const button = (wrapper: VueWrapper, name = '保存被发现设置') =>
  wrapper.findAll('button').find((node) => node.text().includes(name))!
async function select(wrapper: VueWrapper, enabled = true) {
  await choice(wrapper).setValue(enabled)
  await confirm(wrapper).setValue(true)
}
function deferred<T>() {
  let resolve!: (value: T) => void
  let reject!: (reason: unknown) => void
  const promise = new Promise<T>((yes, no) => {
    resolve = yes
    reject = no
  })
  return { promise, resolve, reject }
}

describe('本人被发现设置页面（模拟接口组件测试）', () => {
  it('游客不查询本人设置', async () => {
    const { wrapper } = await setup(false)
    expect(wrapper.text()).toContain('登录后管理被发现设置')
    expect(discoverySettingsApi.read).not.toHaveBeenCalled()
  })
  it('读取完成前不伪造关闭状态，不显示可写表单', async () => {
    const pending = deferred<DiscoverySettings>()
    vi.mocked(discoverySettingsApi.read).mockReturnValueOnce(pending.promise)
    const { wrapper } = await setup()
    expect(wrapper.find('[aria-label="正在读取被发现设置"]').exists()).toBe(true)
    expect(wrapper.find('form').exists()).toBe(false)
    pending.resolve(empty)
    await flushPromises()
    expect(wrapper.text()).toContain('已保存状态：不允许被发现')
  })
  it('默认关闭、不自动保存，并说明三个设置的独立性', async () => {
    const { wrapper } = await setup()
    expect(wrapper.findAll('input:checked')).toHaveLength(0)
    expect(button(wrapper).attributes('disabled')).toBeDefined()
    expect(discoverySettingsApi.save).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('进入队长推荐还需开启接收邀请')
    expect(wrapper.text()).toContain('邀请接收、匹配字段授权、履历公开分别管理')
  })
  it('改变选择及确认前不保存，重复选择需重新确认', async () => {
    const { wrapper } = await setup()
    await choice(wrapper).setValue(true)
    await wrapper.get('form').trigger('submit')
    expect(discoverySettingsApi.save).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('已保存状态：不允许被发现')
    expect(wrapper.text()).toContain('尚未保存：准备开启')
    await confirm(wrapper).setValue(true)
    await choice(wrapper).setValue(false)
    await choice(wrapper).setValue(true)
    expect((confirm(wrapper).element as HTMLInputElement).checked).toBe(false)
    expect(button(wrapper).attributes('disabled')).toBeDefined()
  })
  it('仅发送当前版本和布尔值，成功才更新当前会话的同名字段', async () => {
    const { wrapper, session } = await setup()
    await select(wrapper)
    expect(session.user?.discoverable).toBe(false)
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(discoverySettingsApi.save).toHaveBeenCalledExactlyOnceWith({
      expectedVersion: 0,
      enabled: true,
    })
    expect(session.user?.discoverable).toBe(true)
    expect(session.user?.version).toBe(0)
    expect(session.user?.visibility).toBe('PRIVATE')
    expect(wrapper.text()).toContain('被发现设置已保存')
    expect(button(wrapper).attributes('disabled')).toBeDefined()
  })
  it('关闭已保存开关并使用返回的新版本', async () => {
    vi.mocked(discoverySettingsApi.read).mockResolvedValueOnce({ enabled: true, version: 7 })
    vi.mocked(discoverySettingsApi.save).mockResolvedValueOnce({ enabled: false, version: 8 })
    const { wrapper, session } = await setup()
    await select(wrapper, false)
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(discoverySettingsApi.save).toHaveBeenCalledWith({ expectedVersion: 7, enabled: false })
    expect(session.user?.discoverable).toBe(false)
    expect(wrapper.text()).toContain('已保存状态：不允许被发现')
  })
  it('保存后的手动重读不把旧成功提示改成错误，重读失败仍锁定写入', async () => {
    const { wrapper } = await setup()
    await select(wrapper)
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(wrapper.text()).toContain('被发现设置已保存')
    const pending = deferred<DiscoverySettings>()
    vi.mocked(discoverySettingsApi.read).mockReturnValueOnce(pending.promise)
    await button(wrapper, '读取服务器版本').trigger('click')
    expect(wrapper.find('.feedback-alert').exists()).toBe(false)
    expect(wrapper.text()).toContain('正在读取服务器版本')
    pending.reject(new ApiError(503, { code: 'TEST', message: '测试重读失败' }))
    await flushPromises()
    expect(wrapper.text()).toContain('测试重读失败')
    expect(wrapper.text()).toContain('已保存状态：允许被发现')
    expect(button(wrapper).attributes('disabled')).toBeDefined()
  })
  it('保存中禁止重复提交、修改和重新读取', async () => {
    const pending = deferred<DiscoverySettings>()
    vi.mocked(discoverySettingsApi.save).mockReturnValueOnce(pending.promise)
    const { wrapper } = await setup()
    await select(wrapper)
    await wrapper.get('form').trigger('submit')
    await wrapper.get('form').trigger('submit')
    expect(discoverySettingsApi.save).toHaveBeenCalledTimes(1)
    expect(wrapper.get('fieldset').attributes('disabled')).toBeDefined()
    expect(button(wrapper, '读取服务器版本').attributes('disabled')).toBeDefined()
    pending.resolve({ enabled: true, version: 1 })
    await flushPromises()
  })
  it('读取失败和登录状态错误可通过明确重试恢复', async () => {
    vi.mocked(discoverySettingsApi.read).mockRejectedValueOnce(
      new ApiError(503, { code: 'TEST', message: '测试读取失败' }),
    )
    const { wrapper, session } = await setup()
    expect(wrapper.text()).toContain('测试读取失败')
    await button(wrapper, '重新加载').trigger('click')
    await flushPromises()
    expect(wrapper.find('form').exists()).toBe(true)
    session.error = '测试会话读取失败'
    await flushPromises()
    vi.spyOn(session, 'restoreSession').mockImplementationOnce(async () => {
      session.error = ''
    })
    await button(wrapper, '重新加载').trigger('click')
    await flushPromises()
    expect(wrapper.find('form').exists()).toBe(true)
  })
  it('读取401提供登录入口而不显示编辑器', async () => {
    vi.mocked(discoverySettingsApi.read).mockRejectedValueOnce(
      new ApiError(401, { code: 'AUTH_REQUIRED', message: '测试登录失效' }),
    )
    const { wrapper } = await setup()
    expect(wrapper.find('form').exists()).toBe(false)
    expect(wrapper.get('a[href="/login"]').text()).toBe('重新登录')
  })
  it('冲突保留本页选择与原已保存状态，重读成功才重置确认', async () => {
    vi.mocked(discoverySettingsApi.save).mockRejectedValueOnce(
      new ApiError(409, { code: 'DISCOVERY_SETTINGS_CHANGED', message: '冲突' }),
    )
    const { wrapper } = await setup()
    await select(wrapper)
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(wrapper.text()).toContain('本页选择已保留')
    expect(wrapper.text()).toContain('已保存状态：不允许被发现')
    expect((choice(wrapper).element as HTMLInputElement).checked).toBe(true)
    expect(button(wrapper).attributes('disabled')).toBeDefined()
    vi.mocked(discoverySettingsApi.read).mockResolvedValueOnce({ enabled: true, version: 1 })
    await button(wrapper, '读取服务器版本').trigger('click')
    await flushPromises()
    expect(wrapper.text()).toContain('已保存状态：允许被发现')
    expect((confirm(wrapper).element as HTMLInputElement).checked).toBe(false)
    await select(wrapper, false)
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(discoverySettingsApi.save).toHaveBeenLastCalledWith({
      expectedVersion: 1,
      enabled: false,
    })
  })
  it.each([0, 401, 403, 429, 500])('失败%s不自动重试，不乐观更新会话', async (status) => {
    vi.mocked(discoverySettingsApi.save).mockRejectedValueOnce(
      new ApiError(status, { code: 'TEST', message: '测试拒绝或失败' }),
    )
    const { wrapper, session } = await setup()
    await select(wrapper)
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(wrapper.text()).toContain('页面不会自动重试保存')
    expect(session.user?.discoverable).toBe(false)
    await wrapper.get('form').trigger('submit')
    expect(discoverySettingsApi.save).toHaveBeenCalledTimes(1)
    expect(button(wrapper).attributes('disabled')).toBeDefined()
  })
  it('400允许修正后重新确认，仍不自动提交', async () => {
    vi.mocked(discoverySettingsApi.save).mockRejectedValueOnce(
      new ApiError(400, { code: 'TEST', message: '请核对字段' }),
    )
    const { wrapper } = await setup()
    await select(wrapper)
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(wrapper.text()).toContain('请核对字段')
    expect((confirm(wrapper).element as HTMLInputElement).checked).toBe(false)
    await confirm(wrapper).setValue(true)
    expect(button(wrapper).attributes('disabled')).toBeUndefined()
  })
  it('冲突后重读失败仍保留草稿并禁止保存', async () => {
    vi.mocked(discoverySettingsApi.save).mockRejectedValueOnce(
      new ApiError(409, { code: 'TEST', message: '冲突' }),
    )
    const { wrapper } = await setup()
    await select(wrapper)
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    vi.mocked(discoverySettingsApi.read).mockRejectedValueOnce(
      new ApiError(503, { code: 'TEST', message: '重读失败' }),
    )
    await button(wrapper, '读取服务器版本').trigger('click')
    await flushPromises()
    expect((choice(wrapper).element as HTMLInputElement).checked).toBe(true)
    expect(button(wrapper).attributes('disabled')).toBeDefined()
  })
  it('账号切换后的迟到读取不能改变新账号设置或会话字段', async () => {
    const pending = deferred<DiscoverySettings>()
    vi.mocked(discoverySettingsApi.read).mockReturnValueOnce(pending.promise)
    const { wrapper, session } = await setup()
    session.user = { ...session.user!, id: '2' }
    await flushPromises()
    pending.resolve({ enabled: true, version: 4 })
    await flushPromises()
    expect((choice(wrapper).element as HTMLInputElement).checked).toBe(false)
    expect(session.user.discoverable).toBe(false)
  })
  it('同账号重新登录也丢弃旧保存响应', async () => {
    const pending = deferred<DiscoverySettings>()
    vi.mocked(discoverySettingsApi.save).mockReturnValueOnce(pending.promise)
    const { wrapper, session } = await setup()
    await select(wrapper)
    await wrapper.get('form').trigger('submit')
    session.authGeneration++
    await flushPromises()
    pending.resolve({ enabled: true, version: 1 })
    await flushPromises()
    expect((choice(wrapper).element as HTMLInputElement).checked).toBe(false)
    expect(session.user?.discoverable).toBe(false)
    expect(wrapper.text()).not.toContain('被发现设置已保存')
  })
  it('退出后丢弃旧保存失败提示', async () => {
    const pending = deferred<DiscoverySettings>()
    vi.mocked(discoverySettingsApi.save).mockReturnValueOnce(pending.promise)
    const { wrapper, session } = await setup()
    await select(wrapper)
    await wrapper.get('form').trigger('submit')
    session.user = null
    await flushPromises()
    pending.reject(new ApiError(403, { code: 'TEST', message: '旧保存错误' }))
    await flushPromises()
    expect(wrapper.text()).toContain('登录后管理被发现设置')
    expect(wrapper.text()).not.toContain('旧保存错误')
  })
  it('迟到成功只更新发现字段，不覆盖并行已更新的昵称和资料版本', async () => {
    const pending = deferred<DiscoverySettings>()
    vi.mocked(discoverySettingsApi.save).mockReturnValueOnce(pending.promise)
    const { wrapper, session } = await setup()
    await select(wrapper)
    await wrapper.get('form').trigger('submit')
    session.user = { ...session.user!, nickname: '刚更新的昵称', version: 9 }
    pending.resolve({ enabled: true, version: 1 })
    await flushPromises()
    expect(session.user?.nickname).toBe('刚更新的昵称')
    expect(session.user?.version).toBe(9)
    expect(session.user?.discoverable).toBe(true)
  })
})

import { beforeEach, afterEach, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createRouter, createMemoryHistory } from 'vue-router'
import { mount, flushPromises, type VueWrapper } from '@vue/test-utils'
import { useSessionStore } from '../../../stores/session'
import { ApiError } from '../../../api/http'
import { gamePlatformConsentApi as api } from './api'
import Page from './GamePlatformConsentPage.vue'
vi.mock('./api', () => ({ gamePlatformConsentApi: { read: vi.fn(), save: vi.fn() } }))
const wrappers: VueWrapper[] = []
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(api.read).mockResolvedValue({ version: 0, useForMatching: false })
  vi.mocked(api.save).mockImplementation(async (version, useForMatching) => ({
    version: version + 1,
    useForMatching,
  }))
})

afterEach(() => {
  wrappers.splice(0).forEach((w) => w.unmount())
  vi.restoreAllMocks()
})
async function setup(guest = false) {
  const pinia = createPinia()
  setActivePinia(pinia)
  const session = useSessionStore()
  session.initialized = true
  if (!guest)
    session.user = {
      id: '1',
      email: 'synthetic@example.invalid',
      nickname: '合成',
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
      { path: '/account/game-platform-matching', component: Page },
      { path: '/:pathMatch(.*)*', component: { template: '<p>其他页</p>' } },
    ],
  })
  await router.push('/account/game-platform-matching')
  const w = mount({ template: '<router-view />' }, { global: { plugins: [pinia, router] } })
  wrappers.push(w)
  await flushPromises()
  return { w, session, router }
}

const button = (w: VueWrapper, name: string) => w.findAll('button').find((b) => b.text() === name)!
async function choose(w: VueWrapper) {
  await w.get('#game-platform-consent-use').setValue(true)
  await w.get('#game-platform-consent-confirm').setValue(true)
}
async function save(w: VueWrapper) {
  await w.get('form').trigger('submit')
  await flushPromises()
}
it('游客不读取授权也不显示表单', async () => {
  const { w } = await setup(true)
  expect(api.read).not.toHaveBeenCalled()
  expect(w.find('form').exists()).toBe(false)
})
it('独立开关默认关闭，必须明确确认', async () => {
  const { w } = await setup()
  expect(w.get('#game-platform-consent-use').element).toHaveProperty('checked', false)
  await w.get('#game-platform-consent-use').setValue(true)
  await save(w)
  expect(api.save).not.toHaveBeenCalled()
  await w.get('#game-platform-consent-confirm').setValue(true)
  await save(w)
  expect(api.save).toHaveBeenCalledExactlyOnceWith(0, true)
  expect(w.text()).toContain('服务器已保存：允许使用')
  expect(w.text()).toContain('游戏平台意愿使用授权已保存，其他授权未改变。')
})
it('任何编辑重置确认', async () => {
  const { w } = await setup()
  await choose(w)
  await w.get('#game-platform-consent-use').setValue(false)
  expect(w.get('#game-platform-consent-confirm').element).toHaveProperty('checked', false)
  await save(w)
  expect(api.save).not.toHaveBeenCalled()
})
it('明确关闭沿用独立版本', async () => {
  vi.mocked(api.read).mockResolvedValue({ version: 7, useForMatching: true })
  const { w } = await setup()
  await w.get('#game-platform-consent-use').setValue(false)
  await w.get('#game-platform-consent-confirm').setValue(true)
  await save(w)
  expect(api.save).toHaveBeenCalledExactlyOnceWith(7, false)
})
it.each([409, 429, 500])('失败%s禁止盲目重发', async (status) => {
  vi.mocked(api.save).mockRejectedValueOnce(
    new ApiError(status, { code: 'SYNTHETIC', message: '合成失败' }),
  )
  const { w } = await setup()
  await choose(w)
  await save(w)
  expect(button(w, '保存平台授权').attributes('disabled')).toBeDefined()
  await save(w)
  expect(api.save).toHaveBeenCalledTimes(1)
})
it('网络未知结果重读不假称已保存', async () => {
  vi.mocked(api.save).mockRejectedValueOnce(new Error('合成断开'))
  const { w } = await setup()
  await choose(w)
  await save(w)
  expect(w.text()).toContain('保存结果尚未确认')
  await button(w, '重新读取平台授权').trigger('click')
  await button(w, '确认放弃并重新读取授权').trigger('click')
  await flushPromises()
  expect(w.text()).toContain('不会自动恢复或重试上次保存')
  expect(w.text()).not.toContain('游戏平台意愿使用授权已保存')
  expect(api.save).toHaveBeenCalledTimes(1)
})
it.each([401, 403, 404])('权限%s丢失清空私有数据', async (status) => {
  vi.mocked(api.save).mockRejectedValueOnce(
    new ApiError(status, { code: 'SYNTHETIC', message: '合成拒绝' }),
  )
  const { w } = await setup()
  await choose(w)
  await save(w)
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).not.toContain('授权版本')
})
it('年龄拒绝保留选择但不显示保存成功', async () => {
  vi.mocked(api.save).mockRejectedValueOnce(
    new ApiError(403, { code: 'AGE_FLOW_UNAVAILABLE', message: '仅有效成年账号可开启授权' }),
  )
  const { w } = await setup()
  await choose(w)
  await save(w)
  expect(w.find('form').exists()).toBe(true)
  expect(w.text()).toContain('请调整后重新确认')
  expect(w.text()).not.toContain('游戏平台意愿使用授权已保存')
})
it('身份切换不接纳迟到成功响应', async () => {
  let finish!: (v: { version: number; useForMatching: boolean }) => void
  vi.mocked(api.save).mockImplementationOnce(() => new Promise((r) => (finish = r)))
  const { w, session } = await setup()
  await choose(w)
  await w.get('form').trigger('submit')
  session.user = null
  await flushPromises()
  finish({ version: 1, useForMatching: true })
  await flushPromises()
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).not.toContain('游戏平台意愿使用授权已保存')
})
it('读取失败不能以默认关闭伪装实际状态', async () => {
  vi.mocked(api.read).mockRejectedValueOnce(
    new ApiError(500, { code: 'SYNTHETIC', message: '无法读取' }),
  )
  const { w } = await setup()
  expect(w.text()).toContain('无法读取')
  expect(w.find('form').exists()).toBe(false)
})

it('读取完成前不把未读状态显示为默认关闭', async () => {
  let finish!: (v: { version: number; useForMatching: boolean }) => void
  vi.mocked(api.read).mockImplementationOnce(() => new Promise((r) => (finish = r)))
  const { w } = await setup()
  expect(w.find('form').exists()).toBe(false)
  finish({ version: 0, useForMatching: false })
  await flushPromises()
  expect(w.get('#game-platform-consent-use').element).toHaveProperty('checked', false)
})
it('未保存离开须确认，拒绝后保留选择', async () => {
  const { w, router } = await setup()
  await w.get('#game-platform-consent-use').setValue(true)
  const confirm = vi.spyOn(globalThis.window, 'confirm').mockReturnValue(false)
  await router.push('/teams')
  expect(confirm).toHaveBeenCalledTimes(1)
  expect(router.currentRoute.value.path).toBe('/account/game-platform-matching')
  expect(w.get('#game-platform-consent-use').element).toHaveProperty('checked', true)
})
it('保存期间不允许路由离开或重复提交', async () => {
  let finish!: (v: { version: number; useForMatching: boolean }) => void
  vi.mocked(api.save).mockImplementationOnce(() => new Promise((r) => (finish = r)))
  const { w, router } = await setup()
  await choose(w)
  await w.get('form').trigger('submit')
  await router.push('/teams')
  expect(router.currentRoute.value.path).toBe('/account/game-platform-matching')
  await w.get('form').trigger('submit')
  expect(api.save).toHaveBeenCalledTimes(1)
  finish({ version: 1, useForMatching: true })
  await flushPromises()
})

it('只读独立授权并给出平台领域与私人意愿入口', async () => {
  const { w } = await setup()
  expect(api.read).toHaveBeenCalledTimes(1)
  expect(api.save).not.toHaveBeenCalled()
  expect(w.get('a[href="/account/game-platforms"]').text()).toBe('编辑私人平台意愿')
  expect(w.text()).toContain('参与电竞推荐需另行授权')
  expect(w.text()).toContain('不向队长或其他人展示私人平台选择')
})
it('同账号登录代际改变后不接纳旧保存回执', async () => {
  let finish!: (v: { version: number; useForMatching: boolean }) => void
  vi.mocked(api.save).mockImplementationOnce(() => new Promise((r) => (finish = r)))
  const { w, session } = await setup()
  await choose(w)
  await w.get('form').trigger('submit')
  session.authGeneration++
  await flushPromises()
  finish({ version: 1, useForMatching: true })
  await flushPromises()
  expect(w.text()).not.toContain('游戏平台意愿使用授权已保存')
})

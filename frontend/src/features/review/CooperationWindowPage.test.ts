import { beforeEach, afterEach, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import { mount, flushPromises, type VueWrapper } from '@vue/test-utils'
import { useSessionStore } from '../../stores/session'
import { ApiError } from '../../api/http'
import { windowApi, type WindowView } from './window-api'
import Page from './CooperationWindowPage.vue'
vi.mock('./window-api', () => ({
  windowApi: { read: vi.fn(), prepare: vi.fn(), checkPreparation: vi.fn() },
}))
const wrappers: VueWrapper[] = []
const empty: WindowView = {
  state: 'NOT_PREPARED',
  policyVersion: 'P10_V1',
  terminationAt: null,
  opensAt: null,
  closesAt: null,
}
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(windowApi.read).mockResolvedValue({ ...empty })
  vi.mocked(windowApi.checkPreparation).mockResolvedValue({
    state: 'READY_TO_PREPARE',
    policyVersion: 'P10_V1',
  })
  vi.mocked(windowApi.prepare).mockResolvedValue({
    prepared: true,
    policyVersion: 'P10_V1',
    terminationAt: '2026-11-01T00:00:00Z',
    opensAt: '2026-11-03T00:00:00Z',
    closesAt: '2026-12-01T00:00:00Z',
  })
})
afterEach(() => {
  wrappers.splice(0).forEach((w) => w.unmount())
})
async function setup(signedIn = true) {
  const pinia = createPinia()
  setActivePinia(pinia)
  const session = useSessionStore()
  session.initialized = true
  if (signedIn)
    session.user = {
      id: '1',
      email: 'synthetic@example.test',
      nickname: '合成成员',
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
      { path: '/window/:id/:target', component: Page },
      { path: '/:pathMatch(.*)*', component: { template: '<p>test</p>' } },
    ],
  })
  await router.push('/window/11/2')
  const w = mount({ template: '<RouterView />' }, { global: { plugins: [pinia, router] } })
  wrappers.push(w)
  await flushPromises()
  return { w, session, router }
}
const button = (w: VueWrapper, name: string) => w.findAll('button').find((b) => b.text() === name)!
async function submit(w: VueWrapper) {
  await w.get('form').trigger('submit')
  await flushPromises()
}
it('starts unchecked, GET never prepares, forged submit cannot bypass confirmation', async () => {
  const { w } = await setup()
  expect(w.get('input[type=checkbox]').element).toHaveProperty('checked', false)
  expect(w.text()).toContain('窗口开放不代表已获得评分资格')
  expect(w.find('a[href="/account/teams/11/reviews/2/eligibility"]').exists()).toBe(true)
  await submit(w)
  expect(windowApi.prepare).not.toHaveBeenCalled()
})
it('explicit preparation shows only a fixed receipt, then rereads current state', async () => {
  const { w } = await setup()
  await w.get('input[type=checkbox]').setValue(true)
  await submit(w)
  expect(windowApi.prepare).toHaveBeenCalledWith('11', '2', expect.any(String))
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).toContain('准备回执已确认')
  await button(w, '重新读取合作窗口').trigger('click')
  await flushPromises()
  expect(windowApi.read).toHaveBeenCalledTimes(2)
})
it.each(['COOLING_OFF', 'WINDOW_OPEN', 'WINDOW_EXPIRED'] as const)(
  'existing %s window has dates without scoring or preparation form',
  async (state) => {
    vi.mocked(windowApi.read).mockResolvedValue({
      ...empty,
      state,
      terminationAt: '2026-11-01T00:00:00Z',
      opensAt: '2026-11-03T00:00:00Z',
      closesAt: '2026-12-01T00:00:00Z',
    })
    const { w } = await setup()
    expect(w.find('form').exists()).toBe(false)
    expect(windowApi.checkPreparation).not.toHaveBeenCalled()
    expect(w.text()).toContain('窗口截止时间（不含）')
    expect(w.text()).not.toContain('提交评分')
  },
)
it('unknown response retries exact team, target and original key', async () => {
  vi.mocked(windowApi.prepare).mockRejectedValueOnce(
    new ApiError(0, { code: 'TEST', message: '网络中断' }),
  )
  const { w } = await setup()
  await w.get('input[type=checkbox]').setValue(true)
  await submit(w)
  const original = vi.mocked(windowApi.prepare).mock.calls[0]
  expect(w.text()).toContain('结果尚未确认')
  await button(w, '重试原请求').trigger('click')
  await flushPromises()
  expect(vi.mocked(windowApi.prepare).mock.calls[1]).toEqual(original)
})
it.each([409, 429])('known conflict %s requires reread before another attempt', async (status) => {
  vi.mocked(windowApi.prepare).mockRejectedValue(
    new ApiError(status, { code: 'TEST', message: '需要核对' }),
  )
  const { w } = await setup()
  await w.get('input[type=checkbox]').setValue(true)
  await submit(w)
  await submit(w)
  expect(windowApi.prepare).toHaveBeenCalledTimes(1)
})
it.each([401, 403, 404])('write denial %s clears private form', async (status) => {
  vi.mocked(windowApi.prepare).mockRejectedValue(
    new ApiError(status, { code: 'TEST', message: '拒绝' }),
  )
  const { w } = await setup()
  await w.get('input[type=checkbox]').setValue(true)
  await submit(w)
  expect(w.find('form').exists()).toBe(false)
})
it('guest sees login and does not query private endpoint', async () => {
  const { w } = await setup(false)
  expect(w.text()).toContain('登录后继续')
  expect(windowApi.read).not.toHaveBeenCalled()
  expect(windowApi.checkPreparation).not.toHaveBeenCalled()
})
it.each([
  'INSUFFICIENT_OVERLAP',
  'COOPERATION_NOT_ENDED',
  'SOURCE_UNAVAILABLE',
  'ALREADY_PREPARED',
] as const)('%s blocks both confirmation and forged preparation submit', async (state) => {
  vi.mocked(windowApi.checkPreparation).mockResolvedValue({ state, policyVersion: 'P10_V1' })
  const { w } = await setup()
  expect(w.get('input[type=checkbox]').element).toHaveProperty('disabled', true)
  expect(button(w, '确认准备合作窗口').element).toHaveProperty('disabled', true)
  await submit(w)
  expect(windowApi.prepare).not.toHaveBeenCalled()
})
it('failed check exposes retry without a preparation form', async () => {
  vi.mocked(windowApi.checkPreparation).mockRejectedValueOnce(
    new ApiError(500, { code: 'TEST', message: '检查未完成' }),
  )
  const { w } = await setup()
  expect(w.text()).toContain('检查未完成')
  expect(w.find('form').exists()).toBe(false)
  await button(w, '重新加载').trigger('click')
  await flushPromises()
  expect(w.text()).toContain('当前符合窗口准备条件')
})
it('late check after logout cannot reveal its result', async () => {
  let resolve!: (value: Awaited<ReturnType<typeof windowApi.checkPreparation>>) => void
  vi.mocked(windowApi.checkPreparation).mockReturnValue(
    new Promise((r) => {
      resolve = r
    }),
  )
  const { w, session } = await setup()
  session.user = null
  await flushPromises()
  resolve({ state: 'READY_TO_PREPARE', policyVersion: 'P10_V1' })
  await flushPromises()
  expect(w.text()).not.toContain('当前符合窗口准备条件')
  expect(w.find('form').exists()).toBe(false)
})
it('logout before the window read completes prevents a follow-up private check', async () => {
  let resolve!: (value: WindowView) => void
  vi.mocked(windowApi.read).mockReturnValue(
    new Promise((r) => {
      resolve = r
    }),
  )
  const { w, session } = await setup()
  session.user = null
  await flushPromises()
  resolve({ ...empty })
  await flushPromises()
  expect(windowApi.checkPreparation).not.toHaveBeenCalled()
  expect(w.find('form').exists()).toBe(false)
})
it('route changes clear confirmation and bind the new target', async () => {
  const { w, router } = await setup()
  await w.get('input[type=checkbox]').setValue(true)
  await router.push('/window/11/3')
  await flushPromises()
  expect(w.get('input[type=checkbox]').element).toHaveProperty('checked', false)
  expect(windowApi.read).toHaveBeenLastCalledWith('11', '3')
})
it('late receipt after logout is ignored', async () => {
  let finish!: (value: Awaited<ReturnType<typeof windowApi.prepare>>) => void
  vi.mocked(windowApi.prepare).mockReturnValue(
    new Promise((resolve) => {
      finish = resolve
    }),
  )
  const { w, session } = await setup()
  await w.get('input[type=checkbox]').setValue(true)
  await w.get('form').trigger('submit')
  session.user = null
  await flushPromises()
  finish({
    prepared: true,
    policyVersion: 'P10_V1',
    terminationAt: null,
    opensAt: null,
    closesAt: null,
  })
  await flushPromises()
  expect(w.text()).not.toContain('准备回执已确认')
  expect(w.find('form').exists()).toBe(false)
})

import { beforeEach, afterEach, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import { mount, flushPromises, type VueWrapper } from '@vue/test-utils'
import { useSessionStore } from '../../stores/session'
import { ApiError } from '../../api/http'
import { eligibilityApi } from './eligibility-api'
import Page from './ReviewEligibilityPage.vue'
vi.mock('./eligibility-api', () => ({ eligibilityApi: { read: vi.fn() } }))
const sample = () => ({
  state: 'PREPARATION_REQUIRED' as const,
  policyVersion: 'P10_V1' as const,
  submissionAvailable: false as const,
  terminationAt: null,
  opensAt: null,
  closesAt: null,
})
const wrappers: VueWrapper[] = []
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(eligibilityApi.read).mockResolvedValue(sample())
})
afterEach(() => wrappers.splice(0).forEach((w) => w.unmount()))
async function setup(signedIn = true) {
  const pinia = createPinia()
  setActivePinia(pinia)
  const session = useSessionStore()
  session.initialized = true
  if (signedIn)
    session.user = {
      id: '1',
      email: 'synthetic@example.test',
      nickname: '合成用户',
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
      { path: '/partners/:id/:target', component: Page },
      { path: '/:pathMatch(.*)*', component: { template: '<p>test</p>' } },
    ],
  })
  await router.push('/partners/11/2')
  const w = mount({ template: '<RouterView />' }, { global: { plugins: [pinia, router] } })
  wrappers.push(w)
  await flushPromises()
  return { w, router, session }
}
it('unprepared is read only and links back to explicit preparation', async () => {
  const { w } = await setup()
  expect(w.text()).toContain('需要先准备合作窗口')
  expect(w.find('form').exists()).toBe(false)
  expect(w.find('a[href="/account/teams/11/cooperation-windows/2"]').exists()).toBe(true)
})
it.each(['ALREADY_REVIEWED', 'COOLING_OFF', 'ELIGIBLE', 'WINDOW_EXPIRED'] as const)(
  'displays %s without a scoring form',
  async (state) => {
    vi.mocked(eligibilityApi.read).mockResolvedValue({
      ...sample(),
      state,
      terminationAt: '2026-11-01T00:00:00Z',
      opensAt: '2026-11-03T00:00:00Z',
      closesAt: '2026-12-01T00:00:00Z',
    })
    const { w } = await setup()
    expect(w.text()).toContain('不展示对方评价或提交情况')
    expect(w.text()).toContain('截止时间（不含）')
    expect(w.find('form').exists()).toBe(false)
  },
)
it('guest never requests eligibility', async () => {
  const { w } = await setup(false)
  expect(w.text()).toContain('登录后继续')
  expect(eligibilityApi.read).not.toHaveBeenCalled()
})
it('target changes bind a new private read', async () => {
  const { router } = await setup()
  await router.push('/partners/11/3')
  await flushPromises()
  expect(eligibilityApi.read).toHaveBeenLastCalledWith('11', '3')
})
it('denial hides all private state', async () => {
  vi.mocked(eligibilityApi.read).mockRejectedValue(
    new ApiError(404, { code: 'TEST', message: '拒绝' }),
  )
  const { w } = await setup()
  expect(w.text()).toContain('未找到可访问的资料')
  expect(w.text()).not.toContain('需要先准备合作窗口')
})
it('failed reread hides old result then retry recovers', async () => {
  const { w } = await setup()
  vi.mocked(eligibilityApi.read).mockRejectedValueOnce(
    new ApiError(500, { code: 'TEST', message: '读取失败' }),
  )
  await w
    .findAll('button')
    .find((b) => b.text() === '重新读取评分资格')!
    .trigger('click')
  await flushPromises()
  expect(w.text()).not.toContain('需要先准备合作窗口')
  await w
    .findAll('button')
    .find((b) => b.text() === '重新加载')!
    .trigger('click')
  await flushPromises()
  expect(w.text()).toContain('需要先准备合作窗口')
})
it('logout ignores late private read', async () => {
  let finish!: (v: ReturnType<typeof sample>) => void
  vi.mocked(eligibilityApi.read).mockReturnValue(
    new Promise((r) => {
      finish = r
    }),
  )
  const { w, session } = await setup()
  session.user = null
  await flushPromises()
  finish(sample())
  await flushPromises()
  expect(w.text()).not.toContain('需要先准备合作窗口')
})

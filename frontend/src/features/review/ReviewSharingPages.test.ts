import { beforeEach, afterEach, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import { mount, flushPromises, type VueWrapper } from '@vue/test-utils'
import { ApiError } from '../../api/http'
import { useSessionStore } from '../../stores/session'
import Sharing from './ReviewSharingPage.vue'
import Received from './ReceivedReviewPage.vue'
import { sharingApi, sharingPolicy, receivedNotice, type ReceivedScores } from './sharing-api'
vi.mock('./sharing-api', async (original) => ({
  ...(await original<typeof import('./sharing-api')>()),
  sharingApi: { settings: vi.fn(), save: vi.fn(), received: vi.fn() },
}))
const settings = () => ({ policyVersion: sharingPolicy, allowScores: false, version: 0 })
const received = (): ReceivedScores => ({
  scores: { completion: 1, communication: 2, punctuality: 3, collaboration: 4, responsibility: 5 },
  notice: receivedNotice,
})
const wrappers: VueWrapper[] = []
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(sharingApi.settings).mockResolvedValue(settings())
  vi.mocked(sharingApi.received).mockResolvedValue(received())
  vi.mocked(sharingApi.save).mockImplementation(async (_t, _u, b) => ({
    policyVersion: sharingPolicy,
    allowScores: b.allowScores,
    version: b.expectedVersion + 1,
  }))
})
afterEach(() => wrappers.splice(0).forEach((w) => w.unmount()))
async function setup(mode: 'sharing' | 'received' = 'sharing', signedIn = true) {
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
      { path: '/partners/:id/:target', component: mode === 'sharing' ? Sharing : Received },
      { path: '/:pathMatch(.*)*', component: { template: '<p>test</p>' } },
    ],
  })
  await router.push('/partners/11/2')
  const w = mount({ template: '<RouterView />' }, { global: { plugins: [pinia, router] } })
  wrappers.push(w)
  await flushPromises()
  return { w, router, session }
}
const button = (w: VueWrapper, name: string) => w.findAll('button').find((b) => b.text() === name)!
const choice = (w: VueWrapper) => w.findAll('input[type=checkbox]')[0]!
const confirm = (w: VueWrapper) => w.findAll('input[type=checkbox]')[1]!
async function ready(w: VueWrapper) {
  await choice(w).setValue(true)
  await confirm(w).setValue(true)
}
it('initial off is unconfirmed and forged submit does not save', async () => {
  const { w } = await setup()
  expect(w.text()).toContain('本次读取：未授权')
  expect(choice(w).element).toHaveProperty('checked', false)
  expect(confirm(w).element).toHaveProperty('checked', false)
  await w.get('form').trigger('submit')
  expect(sharingApi.save).not.toHaveBeenCalled()
})
it('explicit save sends server version and shows receipt instead of claiming current state', async () => {
  vi.mocked(sharingApi.settings).mockResolvedValue({ ...settings(), version: 7 })
  const { w } = await setup()
  await ready(w)
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(sharingApi.save).toHaveBeenCalledWith(
    '11',
    '2',
    { policyVersion: sharingPolicy, expectedVersion: 7, allowScores: true, confirmed: true },
    expect.any(String),
  )
  expect(w.text()).toContain('回执不是当前状态')
  expect(w.find('form').exists()).toBe(false)
})
it('changing the choice clears explicit confirmation', async () => {
  const { w } = await setup()
  await ready(w)
  await choice(w).setValue(false)
  expect(confirm(w).element).toHaveProperty('checked', false)
})
it('revocation requires confirmation and preserves original scoring', async () => {
  vi.mocked(sharingApi.settings).mockResolvedValue({ ...settings(), allowScores: true, version: 3 })
  const { w } = await setup()
  await choice(w).setValue(false)
  await confirm(w).setValue(true)
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(sharingApi.save).toHaveBeenCalledWith(
    '11',
    '2',
    expect.objectContaining({ allowScores: false, expectedVersion: 3 }),
    expect.any(String),
  )
})
it('unknown outcome locks choice and retries the exact body and key', async () => {
  vi.mocked(sharingApi.save).mockRejectedValueOnce(
    new ApiError(0, { code: 'TEST', message: '断网' }),
  )
  const { w } = await setup()
  await ready(w)
  await w.get('form').trigger('submit')
  await flushPromises()
  const first = vi.mocked(sharingApi.save).mock.calls[0]
  expect(choice(w).element).toHaveProperty('disabled', true)
  await button(w, '重试原请求').trigger('click')
  await flushPromises()
  expect(vi.mocked(sharingApi.save).mock.calls[1]).toEqual(first)
})
it.each([400, 409, 429])(
  'known failure %s retains choice and clears confirmation',
  async (status) => {
    vi.mocked(sharingApi.save).mockRejectedValue(
      new ApiError(status, { code: 'TEST', message: '拒绝' }),
    )
    const { w } = await setup()
    await ready(w)
    await w.get('form').trigger('submit')
    await flushPromises()
    expect(choice(w).element).toHaveProperty('checked', true)
    expect(confirm(w).element).toHaveProperty('checked', false)
  },
)
it('dirty reread asks before discard and restores current server choice', async () => {
  const { w } = await setup()
  await ready(w)
  await button(w, '重新读取当前设置').trigger('click')
  expect(sharingApi.settings).toHaveBeenCalledTimes(1)
  await button(w, '确认放弃并重新读取').trigger('click')
  await flushPromises()
  expect(choice(w).element).toHaveProperty('checked', false)
})
it.each(['sharing', 'received'] as const)('guest never reads %s', async (mode) => {
  const { w } = await setup(mode, false)
  expect(w.text()).toContain('登录后继续')
  expect(sharingApi.settings).not.toHaveBeenCalled()
  expect(sharingApi.received).not.toHaveBeenCalled()
})
it('received has only five scores, fixed notice and no form', async () => {
  const { w } = await setup('received')
  expect(w.findAll('dd').map((d) => d.text())).toEqual(['1 分', '2 分', '3 分', '4 分', '5 分'])
  expect(w.text()).toContain(receivedNotice)
  expect(w.find('form').exists()).toBe(false)
})
it('unavailable received does not infer why, reveal scores or query opposite submission', async () => {
  vi.mocked(sharingApi.received).mockRejectedValue(
    new ApiError(404, { code: 'NOT_FOUND', message: '未找到可访问的评价展示资料' }),
  )
  const { w } = await setup('received')
  expect(w.text()).toContain('未找到可访问的资料')
  expect(w.findAll('dd')).toHaveLength(0)
  expect(sharingApi.settings).not.toHaveBeenCalled()
  expect(w.text()).not.toContain('对方尚未提交')
  expect(w.find('a[href="/account/teams/11/received-reviews/2/appeal"]').text()).toBe(
    '查看本人申诉日期与记录',
  )
})
it.each(['sharing', 'received'] as const)(
  'failed reread hides old %s and retry recovers',
  async (mode) => {
    const { w } = await setup(mode)
    const api = mode === 'sharing' ? sharingApi.settings : sharingApi.received
    vi.mocked(api).mockRejectedValueOnce(new ApiError(500, { code: 'TEST', message: '失败' }))
    await button(w, mode === 'sharing' ? '重新读取当前设置' : '重新读取收到评价').trigger('click')
    await flushPromises()
    expect(w.find('form').exists()).toBe(false)
    expect(w.findAll('dd')).toHaveLength(0)
    await button(w, '重新加载').trigger('click')
    await flushPromises()
    expect(w.text()).toContain(mode === 'sharing' ? '本次读取：未授权' : '该对象给本人的五维')
  },
)
it('target switch clears choice and binds a new read', async () => {
  const { w, router } = await setup()
  await ready(w)
  await router.push('/partners/11/3')
  await flushPromises()
  expect(sharingApi.settings).toHaveBeenLastCalledWith('11', '3')
  expect(choice(w).element).toHaveProperty('checked', false)
  expect(confirm(w).element).toHaveProperty('checked', false)
})
it('logout ignores late sharing receipt', async () => {
  let finish!: (v: ReturnType<typeof settings>) => void
  vi.mocked(sharingApi.save).mockReturnValue(
    new Promise((r) => {
      finish = r
    }),
  )
  const { w, session } = await setup()
  await ready(w)
  await w.get('form').trigger('submit')
  session.user = null
  await flushPromises()
  finish({ ...settings(), allowScores: true, version: 1 })
  await flushPromises()
  expect(w.text()).not.toContain('操作回执已确认')
  expect(w.find('form').exists()).toBe(false)
})
it('received target change ignores late old scores', async () => {
  let finish!: (v: ReturnType<typeof received>) => void
  vi.mocked(sharingApi.received)
    .mockReturnValueOnce(
      new Promise((r) => {
        finish = r
      }),
    )
    .mockRejectedValueOnce(new ApiError(404, { code: 'NOT_FOUND', message: '不可读' }))
  const { w, router } = await setup('received')
  expect(w.text()).not.toContain('该对象给本人的五维')
  await router.push('/partners/11/3')
  await flushPromises()
  finish(received())
  await flushPromises()
  expect(w.findAll('dd')).toHaveLength(0)
})
it('permission failure on save hides old settings and stops the form', async () => {
  vi.mocked(sharingApi.save).mockRejectedValue(new ApiError(403, { code: 'TEST', message: '拒绝' }))
  const { w } = await setup()
  await ready(w)
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(w.text()).toContain('没有此页面的操作权限')
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).not.toContain('本次读取：未授权')
})
it('logout ignores late received scores', async () => {
  let finish!: (v: ReceivedScores) => void
  vi.mocked(sharingApi.received).mockReturnValue(
    new Promise((r) => {
      finish = r
    }),
  )
  const { w, session } = await setup('received')
  session.user = null
  await flushPromises()
  finish(received())
  await flushPromises()
  expect(w.findAll('dd')).toHaveLength(0)
  expect(w.text()).toContain('登录后继续')
})

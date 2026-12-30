import { beforeEach, afterEach, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import { mount, flushPromises, type VueWrapper } from '@vue/test-utils'
import { ApiError } from '../../api/http'
import { useSessionStore } from '../../stores/session'
import Sharing from './ReviewAppealAuthorizationPage.vue'

import { appealAccessApi as sharingApi, accessPolicy as sharingPolicy } from './appeal-access-api'
import { appealDecisionApi } from './appeal-decision-api'
vi.mock('./appeal-decision-api', async (original) => ({
  ...(await original<typeof import('./appeal-decision-api')>()),
  appealDecisionApi: { received: vi.fn() },
}))
vi.mock('./appeal-access-api', async (original) => ({
  ...(await original<typeof import('./appeal-access-api')>()),
  appealAccessApi: { authorization: vi.fn(), save: vi.fn() },
}))
const settings = () => ({ policyVersion: sharingPolicy, allowReview: false, version: 0 })
const wrappers: VueWrapper[] = []
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(appealDecisionApi.received).mockRejectedValue(
    new ApiError(404, { code: 'UNAVAILABLE', message: '无可访问结果' }),
  )
  vi.mocked(sharingApi.authorization).mockResolvedValue(settings())
  vi.mocked(sharingApi.save).mockImplementation(async (_t, _u, b) => ({
    policyVersion: sharingPolicy,
    allowReview: b.allowReview,
    version: b.expectedVersion + 1,
  }))
})
afterEach(() => wrappers.splice(0).forEach((w) => w.unmount()))
it('closed decision keeps historical grant from reopening a task', async () => {
  vi.mocked(appealDecisionApi.received).mockResolvedValue({
    outcome: 'HIDE_RECEIVED',
    explanation: '双方说明',
    decidedAt: '2026-11-30T02:00:00Z',
  })
  vi.mocked(sharingApi.authorization).mockResolvedValue({
    ...settings(),
    allowReview: true,
    version: 7,
  })
  const { w } = await setup()
  expect(w.text()).toContain('任务已结案')
  expect(w.text()).not.toContain('重新授权仍由原人处理')
  expect(confirm(w).element).toHaveProperty('disabled', true)
  await w.get('form').trigger('submit')
  expect(sharingApi.save).not.toHaveBeenCalled()
  await choice(w).setValue(false)
  await confirm(w).setValue(true)
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(sharingApi.save).toHaveBeenCalledWith(
    '11',
    '2',
    expect.objectContaining({ allowReview: false, expectedVersion: 7 }),
    expect.any(String),
  )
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
      { path: '/partners/:id/:target', component: Sharing },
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
  vi.mocked(sharingApi.authorization).mockResolvedValue({ ...settings(), version: 7 })
  const { w } = await setup()
  await ready(w)
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(sharingApi.save).toHaveBeenCalledWith(
    '11',
    '2',
    { policyVersion: sharingPolicy, expectedVersion: 7, allowReview: true, confirmed: true },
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
  vi.mocked(sharingApi.authorization).mockResolvedValue({
    ...settings(),
    allowReview: true,
    version: 3,
  })
  const { w } = await setup()
  await choice(w).setValue(false)
  await confirm(w).setValue(true)
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(sharingApi.save).toHaveBeenCalledWith(
    '11',
    '2',
    expect.objectContaining({ allowReview: false, expectedVersion: 3 }),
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
  expect(sharingApi.authorization).toHaveBeenCalledTimes(1)
  await button(w, '确认放弃并重新读取').trigger('click')
  await flushPromises()
  expect(choice(w).element).toHaveProperty('checked', false)
})
it('guest never reads private authorization', async () => {
  const { w } = await setup(false)
  expect(w.text()).toContain('登录后继续')
  expect(sharingApi.authorization).not.toHaveBeenCalled()
})
it('logout ignores late authorization receipt', async () => {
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
  finish({ ...settings(), allowReview: true, version: 1 })
  await flushPromises()
  expect(w.text()).not.toContain('回执已确认')
  expect(w.find('form').exists()).toBe(false)
})

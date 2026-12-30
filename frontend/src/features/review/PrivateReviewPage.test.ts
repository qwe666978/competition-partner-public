import { beforeEach, afterEach, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import { mount, flushPromises, type VueWrapper } from '@vue/test-utils'
import { useSessionStore } from '../../stores/session'
import { ApiError } from '../../api/http'
import { eligibilityApi } from './eligibility-api'
import Page from './PrivateReviewPage.vue'
import { privateApi } from './private-api'
vi.mock('./private-api', async (original) => ({
  ...(await original<typeof import('./private-api')>()),
  privateApi: { read: vi.fn(), submit: vi.fn() },
}))
vi.mock('./eligibility-api', () => ({ eligibilityApi: { read: vi.fn() } }))
const sample = () => ({
  state: 'ELIGIBLE' as const,
  policyVersion: 'P10_V1' as const,
  submissionAvailable: true,
  terminationAt: '2026-11-01T00:00:00Z',
  opensAt: '2026-11-03T00:00:00Z',
  closesAt: '2026-12-01T00:00:00Z',
})
const wrappers: VueWrapper[] = []
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(eligibilityApi.read).mockResolvedValue(sample())
  vi.mocked(privateApi.submit).mockResolvedValue({
    submitted: true,
    policyVersion: 'P10_V1',
    submittedAt: '2026-11-04T00:00:00Z',
  })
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
const button = (w: VueWrapper, name: string) => w.findAll('button').find((b) => b.text() === name)!
async function fill(w: VueWrapper) {
  for (const select of w.findAll('select')) await select.setValue('3')
  await w.get('input[type=checkbox]').setValue(true)
}
it('starts with five empty scores and no confirmation; forged submit cannot write', async () => {
  const { w } = await setup()
  expect(w.findAll('select')).toHaveLength(5)
  expect(w.findAll('select').every((s) => (s.element as HTMLSelectElement).value === '')).toBe(true)
  await w.get('form').trigger('submit')
  expect(privateApi.submit).not.toHaveBeenCalled()
})
it('confirmed submit freezes body and shows receipt before reread', async () => {
  const { w } = await setup()
  await fill(w)
  await w.get('textarea').setValue('本人事实')
  await w.get('input[type=checkbox]').setValue(true)
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(privateApi.submit).toHaveBeenCalledWith(
    '11',
    '2',
    expect.objectContaining({
      confirmed: true,
      explanation: '本人事实',
      scores: expect.objectContaining({ completion: 3 }),
    }),
    expect.any(String),
  )
  expect(w.text()).toContain('提交回执已确认')
  expect(w.find('form').exists()).toBe(false)
})
it('unknown result locks input and retries the original body and key', async () => {
  vi.mocked(privateApi.submit).mockRejectedValueOnce(
    new ApiError(0, { code: 'TEST', message: '断网' }),
  )
  const { w } = await setup()
  await fill(w)
  await w.get('form').trigger('submit')
  await flushPromises()
  const first = vi.mocked(privateApi.submit).mock.calls[0]
  expect(w.get('fieldset').element).toHaveProperty('disabled', true)
  await button(w, '重试原请求').trigger('click')
  await flushPromises()
  expect(vi.mocked(privateApi.submit).mock.calls[1]).toEqual(first)
})
it.each([400, 409, 429])('known failure %s preserves input', async (status) => {
  vi.mocked(privateApi.submit).mockRejectedValue(
    new ApiError(status, { code: 'TEST', message: '拒绝' }),
  )
  const { w } = await setup()
  await fill(w)
  await w.get('form').trigger('submit')
  await flushPromises()
  expect((w.find('select').element as HTMLSelectElement).value).toBe('3')
  expect(w.get('input[type=checkbox]').element).toHaveProperty('checked', false)
})
it('too long explanation blocks writes', async () => {
  const { w } = await setup()
  await fill(w)
  await w.get('textarea').setValue('字'.repeat(1001))
  await w.get('form').trigger('submit')
  expect(privateApi.submit).not.toHaveBeenCalled()
})
it('own saved text renders as text and has no editing form', async () => {
  vi.mocked(eligibilityApi.read).mockResolvedValue({
    ...sample(),
    state: 'ALREADY_REVIEWED',
    submissionAvailable: false,
  })
  vi.mocked(privateApi.read).mockResolvedValue({
    policyVersion: 'P10_V1',
    submittedAt: '2026-11-04T00:00:00Z',
    scores: {
      completion: 1,
      communication: 2,
      punctuality: 3,
      collaboration: 4,
      responsibility: 5,
    },
    explanation: '<script>私有内容</script>',
  })
  const { w } = await setup()
  expect(w.text()).toContain('<script>私有内容</script>')
  expect(w.find('script').exists()).toBe(false)
  expect(w.find('form').exists()).toBe(false)
})
it('reread requires explicit discard when input is dirty', async () => {
  const { w } = await setup()
  await w.find('select').setValue('2')
  await button(w, '读取本人已保存评价').trigger('click')
  expect(w.text()).toContain('会放弃当前输入')
  expect(eligibilityApi.read).toHaveBeenCalledTimes(1)
  await button(w, '确认放弃并重新读取').trigger('click')
  await flushPromises()
  expect(w.findAll('select').every((s) => (s.element as HTMLSelectElement).value === '')).toBe(true)
})
it('guest never reads or writes private review', async () => {
  await setup(false)
  expect(eligibilityApi.read).not.toHaveBeenCalled()
  expect(privateApi.read).not.toHaveBeenCalled()
  expect(privateApi.submit).not.toHaveBeenCalled()
})
it('disabled rollout shows no form and never reads saved content', async () => {
  vi.mocked(eligibilityApi.read).mockResolvedValue({ ...sample(), submissionAvailable: false })
  const { w } = await setup()
  expect(w.text()).toContain('当前不能提交评价')
  expect(w.find('form').exists()).toBe(false)
  expect(privateApi.read).not.toHaveBeenCalled()
})
it('own read denied does not retain a scoring form or private result', async () => {
  vi.mocked(eligibilityApi.read).mockResolvedValue({
    ...sample(),
    state: 'ALREADY_REVIEWED',
    submissionAvailable: false,
  })
  vi.mocked(privateApi.read).mockRejectedValue(new ApiError(403, { code: 'TEST', message: '拒绝' }))
  const { w } = await setup()
  expect(w.text()).toContain('没有此页面的操作权限')
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).not.toContain('本人已保存的评价')
})
it('failed reread hides old form and retry obtains fresh eligibility', async () => {
  const { w } = await setup()
  vi.mocked(eligibilityApi.read).mockRejectedValueOnce(
    new ApiError(500, { code: 'TEST', message: '读取失败' }),
  )
  await button(w, '读取本人已保存评价').trigger('click')
  await flushPromises()
  expect(w.find('form').exists()).toBe(false)
  await button(w, '重新加载').trigger('click')
  await flushPromises()
  expect(w.find('form').exists()).toBe(true)
})
it('target change prevents delayed old eligibility from reading old private content', async () => {
  let finish!: (v: Awaited<ReturnType<typeof eligibilityApi.read>>) => void
  vi.mocked(eligibilityApi.read).mockReturnValueOnce(
    new Promise((r) => {
      finish = r
    }),
  )
  const { w, router } = await setup()
  expect(w.find('form').exists()).toBe(false)
  await router.push('/partners/11/3')
  await flushPromises()
  finish({ ...sample(), state: 'ALREADY_REVIEWED', submissionAvailable: false })
  await flushPromises()
  expect(privateApi.read).not.toHaveBeenCalled()
  expect(w.find('form').exists()).toBe(true)
})
it('logout clears filled scores and ignores delayed receipt', async () => {
  let finish!: (v: Awaited<ReturnType<typeof privateApi.submit>>) => void
  vi.mocked(privateApi.submit).mockReturnValue(
    new Promise((r) => {
      finish = r
    }),
  )
  const { w, session } = await setup()
  await fill(w)
  await w.get('form').trigger('submit')
  session.user = null
  await flushPromises()
  finish({ submitted: true, policyVersion: 'P10_V1', submittedAt: '2026-11-04T00:00:00Z' })
  await flushPromises()
  expect(w.text()).not.toContain('提交回执已确认')
  expect(w.find('form').exists()).toBe(false)
})

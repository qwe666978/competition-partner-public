import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createRouter, createMemoryHistory } from 'vue-router'
import { mount, flushPromises, type VueWrapper } from '@vue/test-utils'
import { useSessionStore } from '../../../stores/session'
import { ApiError } from '../../../api/http'
import { categories, policy, type Settings } from './model'
import { experienceMatchingApi } from './api'
import Page from './ExperienceMatchingPage.vue'
vi.mock('./api', () => ({ experienceMatchingApi: { read: vi.fn(), save: vi.fn() } }))
const empty = (): Settings => ({
  policyVersion: policy,
  version: 0,
  useForMatching: false,
  displaySummary: false,
  domains: categories.map((categoryCode) => ({ categoryCode, state: 'UNDECLARED', count: null })),
})
const wrappers: VueWrapper[] = []
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(experienceMatchingApi.read).mockResolvedValue(empty())
  vi.mocked(experienceMatchingApi.save).mockImplementation(async (b) => ({
    policyVersion: policy,
    version: b.expectedVersion + 1,
    useForMatching: b.useForMatching,
    displaySummary: b.displaySummary,
    zeroExperienceDomains: [...b.zeroExperienceDomains],
  }))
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
      nickname: '合成测试',
      email: 'synthetic@example.test',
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
      { path: '/settings', component: Page },
      { path: '/:pathMatch(.*)*', component: { template: '<p>test</p>' } },
    ],
  })
  await router.push('/settings')
  const w = mount(Page, { global: { plugins: [pinia, router] } })
  wrappers.push(w)
  await flushPromises()
  return { w, session }
}
const button = (w: VueWrapper, text: string) => w.findAll('button').find((b) => b.text() === text)!
const confirm = (w: VueWrapper) => w.findAll('input[type="checkbox"]').at(-1)!
async function change(w: VueWrapper) {
  await w.get('#zero-ACADEMIC').setValue(true)
  await confirm(w).setValue(true)
}
it('guests cannot load private counts or write settings', async () => {
  const { w } = await setup(false)
  expect(w.text()).toContain('登录后继续')
  expect(experienceMatchingApi.read).not.toHaveBeenCalled()
  expect(w.find('form').exists()).toBe(false)
})
it('starts with unknown domains, unchecked grants and no automatic save', async () => {
  const { w } = await setup()
  expect(w.text()).toContain('未声明')
  expect(w.get('#experience-use').element).toHaveProperty('checked', false)
  await w.get('form').trigger('submit')
  expect(experienceMatchingApi.save).not.toHaveBeenCalled()
})
it('requires a fresh confirmation after any choice changes', async () => {
  const { w } = await setup()
  await change(w)
  await w.get('#zero-ARTS').setValue(true)
  expect(confirm(w).element).toHaveProperty('checked', false)
  await w.get('form').trigger('submit')
  expect(experienceMatchingApi.save).not.toHaveBeenCalled()
})
it('rejects inconsistent display consent before sending', async () => {
  const { w } = await setup()
  await w.get('#experience-display').setValue(true)
  await confirm(w).setValue(true)
  await w.get('form').trigger('submit')
  expect(experienceMatchingApi.save).not.toHaveBeenCalled()
  expect(w.text()).toContain('展示摘要必须同时允许匹配使用')
})
it('positive counts cannot be declared zero, including forged submits', async () => {
  const data = empty()
  data.domains[0] = { categoryCode: 'ACADEMIC', state: 'SELF_REPORTED', count: 2 }
  vi.mocked(experienceMatchingApi.read).mockResolvedValue(data)
  const { w } = await setup()
  expect(w.get('#zero-ACADEMIC').attributes('disabled')).toBeDefined()
  expect(w.text()).toContain('2 条（自填）')
  const zero = w.get('#zero-ACADEMIC')
  ;(zero.element as HTMLInputElement).disabled = false
  await zero.setValue(true)
  ;(confirm(w).element as HTMLInputElement).disabled = false
  await confirm(w).setValue(true)
  await w.get('form').trigger('submit')
  expect(experienceMatchingApi.save).not.toHaveBeenCalled()
})
it('shows only a historical receipt until an explicit fresh read', async () => {
  const { w } = await setup()
  await change(w)
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(w.text()).toContain('历史保存回执')
  expect(w.find('table').exists()).toBe(false)
  expect(experienceMatchingApi.read).toHaveBeenCalledTimes(1)
  await button(w, '重新读取当前状态').trigger('click')
  await flushPromises()
  expect(w.find('table').exists()).toBe(true)
})
it('lost success retries exactly the frozen body and key without a new confirmation', async () => {
  vi.mocked(experienceMatchingApi.save).mockRejectedValueOnce(
    new ApiError(0, { code: 'NETWORK', message: '连接中断' }),
  )
  const { w } = await setup()
  await change(w)
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(w.get('#zero-ARTS').attributes('disabled')).toBeDefined()
  await button(w, '重试原请求').trigger('click')
  await flushPromises()
  const calls = vi.mocked(experienceMatchingApi.save).mock.calls
  expect(calls[1]).toEqual(calls[0])
  expect(w.text()).toContain('历史保存回执')
})
it.each([409, 429])('blocks editing after %s and requires a deliberate read', async (status) => {
  vi.mocked(experienceMatchingApi.save).mockRejectedValueOnce(
    new ApiError(status, { code: 'CHANGED', message: '请核对' }),
  )
  const { w } = await setup()
  await change(w)
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(w.get('#zero-ARTS').attributes('disabled')).toBeDefined()
  await button(w, '重新读取当前状态').trigger('click')
  expect(w.text()).toContain('放弃本页选择')
  await button(w, '确认放弃并重新读取').trigger('click')
  await flushPromises()
  expect(w.get('#zero-ARTS').attributes('disabled')).toBeUndefined()
})
it.each([401, 403, 404])('removes private fields after denied %s', async (status) => {
  vi.mocked(experienceMatchingApi.save).mockRejectedValueOnce(
    new ApiError(status, { code: 'DENIED', message: '不可访问' }),
  )
  const { w } = await setup()
  await change(w)
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(w.find('table').exists()).toBe(false)
})
it('age denial still permits closing consent after adjusting and reconfirming', async () => {
  vi.mocked(experienceMatchingApi.save).mockRejectedValueOnce(
    new ApiError(403, { code: 'AGE_FLOW_UNAVAILABLE', message: '只能关闭' }),
  )
  const { w } = await setup()
  await w.get('#experience-use').setValue(true)
  await confirm(w).setValue(true)
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(w.find('table').exists()).toBe(true)
  await w.get('#experience-use').setValue(false)
  await w.get('#zero-ARTS').setValue(true)
  await confirm(w).setValue(true)
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(w.text()).toContain('历史保存回执')
})
it('late read after identity change cannot restore the previous user state', async () => {
  let resolve!: (v: Settings) => void
  vi.mocked(experienceMatchingApi.read).mockReturnValueOnce(
    new Promise((r) => {
      resolve = r
    }),
  )
  const { w, session } = await setup()
  session.user = null
  session.authGeneration++
  await flushPromises()
  resolve({ ...empty(), version: 8, useForMatching: true })
  await flushPromises()
  expect(w.find('table').exists()).toBe(false)
})
it('late save after logout cannot reveal a receipt', async () => {
  let resolve!: (v: Awaited<ReturnType<typeof experienceMatchingApi.save>>) => void
  vi.mocked(experienceMatchingApi.save).mockReturnValueOnce(
    new Promise((r) => {
      resolve = r
    }),
  )
  const { w, session } = await setup()
  await change(w)
  await w.get('form').trigger('submit')
  session.user = null
  session.authGeneration++
  await flushPromises()
  resolve({
    policyVersion: policy,
    version: 1,
    useForMatching: false,
    displaySummary: false,
    zeroExperienceDomains: ['ACADEMIC'],
  })
  await flushPromises()
  expect(w.text()).not.toContain('历史保存回执')
})

it('loading does not show placeholder counts or enable saving', async () => {
  vi.mocked(experienceMatchingApi.read).mockReturnValueOnce(new Promise(() => {}))
  const { w } = await setup()
  expect(w.find('table').exists()).toBe(false)
  expect(w.find('form').exists()).toBe(false)
  expect(experienceMatchingApi.save).not.toHaveBeenCalled()
})
it.each([0, 403, 500])('failed read %s never exposes counts or writes', async (status) => {
  vi.mocked(experienceMatchingApi.read).mockRejectedValueOnce(
    new ApiError(status, { code: 'READ_FAILED', message: '读取未成功' }),
  )
  const { w } = await setup()
  expect(w.find('table').exists()).toBe(false)
  expect(w.find('form').exists()).toBe(false)
  expect(experienceMatchingApi.save).not.toHaveBeenCalled()
})
it('version limit stays readable and explains why editing is unavailable', async () => {
  vi.mocked(experienceMatchingApi.read).mockResolvedValueOnce({
    ...empty(),
    version: Number.MAX_SAFE_INTEGER,
  })
  const { w } = await setup()
  expect(w.text()).toContain('当前设置版本无法安全编辑')
  expect(button(w, '保存经验设置').attributes('disabled')).toBeDefined()
})

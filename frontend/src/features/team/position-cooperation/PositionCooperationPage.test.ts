import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import { mount, flushPromises, type VueWrapper } from '@vue/test-utils'
import { useSessionStore } from '../../../stores/session'
import { ApiError } from '../../../api/http'
import { positionCooperationApi } from './api'
import { context } from './testFixtures'
import Page from './PositionCooperationPage.vue'
vi.mock('./api', () => ({ positionCooperationApi: { context: vi.fn(), save: vi.fn() } }))
const wrappers: VueWrapper[] = []
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(positionCooperationApi.context).mockResolvedValue(structuredClone(context))
  vi.mocked(positionCooperationApi.save).mockResolvedValue({
    id: '11',
    version: 2,
    lifecycle: 'ACTIVE',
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
      email: 'schedule@example.test',
      nickname: '测试',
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
      { path: '/test/:id', component: Page },
      { path: '/:pathMatch(.*)*', component: { template: '<p>测试页面</p>' } },
    ],
  })
  await router.push('/test/11')
  const w = mount(Page, { global: { plugins: [pinia, router] } })
  wrappers.push(w)
  await flushPromises()
  return { w, session, router }
}
const button = (w: VueWrapper, name: string) => w.findAll('button').find((b) => b.text() === name)!
const confirm = (w: VueWrapper) => w.get('#position-cooperation-confirm')
async function choose(w: VueWrapper) {
  await w.get('#cooperation-mode-0').setValue('BOTH_REQUIRED')
  await confirm(w).setValue(true)
}
async function submit(w: VueWrapper) {
  await w.get('form').trigger('submit')
  await flushPromises()
}
function deferred<T>() {
  let resolve!: (v: T) => void, reject!: (v: unknown) => void
  const promise = new Promise<T>((yes, no) => {
    resolve = yes
    reject = no
  })
  return { resolve, reject, promise }
}
it.each(['PENDING', 'APPROVED', 'COMPLETED', 'VERSION', 'SOURCE', 'DEADLINE'])(
  '%s blocks editor and forged submit',
  async (kind) => {
    const value = structuredClone(context)
    if (['PENDING', 'APPROVED'].includes(kind))
      value.team.reviewStatus = value.draft.reviewStatus = kind
    if (kind === 'COMPLETED') value.team.lifecycle = value.draft.lifecycle = 'COMPLETED'
    if (kind === 'VERSION') value.team.version = 2
    if (kind === 'SOURCE') value.source = null
    if (kind === 'DEADLINE') value.team.recruitmentDeadline = '2000-01-01'
    vi.mocked(positionCooperationApi.context).mockResolvedValue(value)
    const { w } = await setup()
    expect(w.get('fieldset').attributes('disabled')).toBeDefined()
    await submit(w)
    expect(positionCooperationApi.save).not.toHaveBeenCalled()
  },
)
it.each([409, 429])(
  '%i preserves inputs, freezes write and requires explicit discard',
  async (code) => {
    vi.mocked(positionCooperationApi.save).mockRejectedValue(
      new ApiError(code, { code: 'TEST', message: '状态变化' }),
    )
    const { w } = await setup()
    await choose(w)
    await submit(w)
    expect(w.get('#cooperation-mode-0').element).toHaveProperty('value', 'BOTH_REQUIRED')
    await submit(w)
    expect(positionCooperationApi.save).toHaveBeenCalledTimes(1)
    await button(w, '重新读取岗位合作方式').trigger('click')
    expect(positionCooperationApi.context).toHaveBeenCalledTimes(1)
    await button(w, '保留本页要求').trigger('click')
    await button(w, '重新读取岗位合作方式').trigger('click')
    await button(w, '确认放弃并重新读取').trigger('click')
    await flushPromises()
    expect(w.get('#cooperation-mode-0').element).toHaveProperty('value', 'UNKNOWN')
  },
)
it.each([new Error('断网'), new ApiError(502, { code: 'UNKNOWN', message: '回执异常' })])(
  'unknown result freezes body and manually replays same key',
  async (cause) => {
    vi.mocked(positionCooperationApi.save).mockRejectedValueOnce(cause)
    const { w } = await setup()
    await choose(w)
    await submit(w)
    const first = vi.mocked(positionCooperationApi.save).mock.calls[0]!
    expect(w.text()).toContain('不会自动重试')
    expect(button(w, '保存岗位合作方式').attributes('disabled')).toBeDefined()
    await submit(w)
    expect(positionCooperationApi.save).toHaveBeenCalledTimes(1)
    await button(w, '重试原保存').trigger('click')
    await flushPromises()
    expect(vi.mocked(positionCooperationApi.save).mock.calls[1]).toEqual(first)
  },
)
it('unknown result reread does not pretend a successful receipt', async () => {
  vi.mocked(positionCooperationApi.save).mockRejectedValueOnce(new Error('断网'))
  const { w } = await setup()
  await choose(w)
  await submit(w)
  await button(w, '重新读取岗位合作方式').trigger('click')
  await button(w, '确认放弃并重新读取').trigger('click')
  await flushPromises()
  expect(w.text()).toContain('不将重读当作保存成功')
})
it('400 correction uses a new key for changed content', async () => {
  vi.mocked(positionCooperationApi.save).mockRejectedValueOnce(
    new ApiError(400, { code: 'BAD', message: '输入错误' }),
  )
  const { w } = await setup()
  await choose(w)
  await submit(w)
  await w.get('#cooperation-mode-0').setValue('EITHER')
  await confirm(w).setValue(true)
  await submit(w)
  expect(vi.mocked(positionCooperationApi.save).mock.calls[1]![2]).not.toBe(
    vi.mocked(positionCooperationApi.save).mock.calls[0]![2],
  )
})
it.each([401, 403, 404])('%i read removes all private form data', async (code) => {
  vi.mocked(positionCooperationApi.context).mockRejectedValue(
    new ApiError(code, { code: 'DENIED', message: '不可读取' }),
  )
  const { w } = await setup()
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).not.toContain(context.team.name)
})
it.each([401, 403, 404])('%i write clears draft and unknown result', async (code) => {
  vi.mocked(positionCooperationApi.save).mockRejectedValue(
    new ApiError(code, { code: 'DENIED', message: '不可保存' }),
  )
  const { w } = await setup()
  await choose(w)
  await submit(w)
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).not.toContain(context.team.name)
  expect(w.text()).not.toContain('重试原保存')
})
it('success receipt followed by failed reread prevents another save', async () => {
  const { w } = await setup()
  await choose(w)
  vi.mocked(positionCooperationApi.context).mockRejectedValueOnce(new Error('重读失败'))
  await submit(w)
  expect(w.text()).toContain('保存回执已收到')
  expect(w.find('form').exists()).toBe(false)
  expect(positionCooperationApi.save).toHaveBeenCalledTimes(1)
})
it.each(['route', 'account', 'auth'])('late save ignores changed %s identity', async (kind) => {
  const pending = deferred<{ id: string; version: number; lifecycle: string }>()
  vi.mocked(positionCooperationApi.save).mockReturnValueOnce(pending.promise)
  const { w, session, router } = await setup()
  await choose(w)
  await submit(w)
  if (kind === 'route') await router.push('/test/12')
  if (kind === 'account') session.user = { ...session.user!, id: '2' }
  if (kind === 'auth') session.authGeneration++
  await flushPromises()
  const reads = vi.mocked(positionCooperationApi.context).mock.calls.length
  pending.resolve({ id: '11', version: 2, lifecycle: 'ACTIVE' })
  await flushPromises()
  expect(positionCooperationApi.context).toHaveBeenCalledTimes(reads)
  expect(w.text()).not.toContain('岗位合作方式已保存')
  expect(confirm(w).element).toHaveProperty('checked', false)
})
it('logout clears in-flight values and ignores late error', async () => {
  const pending = deferred<{ id: string; version: number; lifecycle: string }>()
  vi.mocked(positionCooperationApi.save).mockReturnValueOnce(pending.promise)
  const { w, session } = await setup()
  await choose(w)
  await submit(w)
  session.user = null
  await flushPromises()
  pending.reject(new Error('旧私有错误'))
  await flushPromises()
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).not.toContain('旧私有错误')
})
it('guest and loading never expose or fabricate role data', async () => {
  const { w } = await setup(false)
  expect(positionCooperationApi.context).not.toHaveBeenCalled()
  expect(w.find('form').exists()).toBe(false)
})
it('default unknown and five explicit choices reset confirmation; stores exactly the chosen meaning', async () => {
  const { w } = await setup()
  expect(w.get('#cooperation-mode-0').element).toHaveProperty('value', 'UNKNOWN')
  expect(w.findAll('option').map((o) => o.attributes('value'))).toEqual([
    'UNKNOWN',
    'ONLINE_ONLY',
    'OFFLINE_ONLY',
    'BOTH_REQUIRED',
    'EITHER',
  ])
  await submit(w)
  expect(positionCooperationApi.save).not.toHaveBeenCalled()
  await choose(w)
  expect(w.text()).toContain('线上与线下两种合作都需要')
  await w.get('#cooperation-mode-0').setValue('EITHER')
  expect(confirm(w).element).toHaveProperty('checked', false)
  expect(w.text()).toContain('线上、线下任选一种即可')
  await confirm(w).setValue(true)
  await submit(w)
  expect(vi.mocked(positionCooperationApi.save).mock.calls[0]![1]).toEqual({
    expectedVersion: 1,
    positions: [{ positionCode: 'DEV', cooperationRequirement: 'EITHER' }],
  })
})
it('zero active roles stays readonly and exposes recruitment link', async () => {
  const value = structuredClone(context)
  value.draft.positions = []
  vi.mocked(positionCooperationApi.context).mockResolvedValue(value)
  const { w } = await setup()
  expect(w.text()).toContain('尚无启用岗位')
  expect(w.find('form').exists()).toBe(false)
})
it('loading never fabricates roles, late response supplies explicit unknown', async () => {
  const pending = deferred<typeof context>()
  vi.mocked(positionCooperationApi.context).mockReturnValueOnce(pending.promise)
  const { w } = await setup()
  expect(w.find('form').exists()).toBe(false)
  pending.resolve(context)
  await flushPromises()
  expect(w.get('#cooperation-mode-0').element).toHaveProperty('value', 'UNKNOWN')
  expect(positionCooperationApi.save).not.toHaveBeenCalled()
})

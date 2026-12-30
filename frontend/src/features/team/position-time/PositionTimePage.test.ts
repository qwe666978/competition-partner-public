import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import { mount, flushPromises, type VueWrapper } from '@vue/test-utils'
import { useSessionStore } from '../../../stores/session'
import { ApiError } from '../../../api/http'
import { positionTimeApi } from './api'
import { context } from './testFixtures'
import Page from './PositionTimePage.vue'
vi.mock('./api', () => ({ positionTimeApi: { context: vi.fn(), save: vi.fn() } }))
const wrappers: VueWrapper[] = []
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(positionTimeApi.context).mockResolvedValue(structuredClone(context))
  vi.mocked(positionTimeApi.save).mockResolvedValue({ id: '11', version: 2, lifecycle: 'ACTIVE' })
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
const confirm = (w: VueWrapper) => w.get('#position-time-confirm')
async function choose(w: VueWrapper) {
  await w.get('#sync-mode-0').setValue('REQUIRED')
  await w.get('#weekly-hours-0').setValue('2.5')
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
    vi.mocked(positionTimeApi.context).mockResolvedValue(value)
    const { w } = await setup()
    expect(w.get('fieldset').attributes('disabled')).toBeDefined()
    await submit(w)
    expect(positionTimeApi.save).not.toHaveBeenCalled()
  },
)
it.each([409, 429])(
  '%i preserves inputs, freezes write and requires explicit discard',
  async (code) => {
    vi.mocked(positionTimeApi.save).mockRejectedValue(
      new ApiError(code, { code: 'TEST', message: '状态变化' }),
    )
    const { w } = await setup()
    await choose(w)
    await submit(w)
    expect(w.get('#weekly-hours-0').element).toHaveProperty('value', '2.5')
    await submit(w)
    expect(positionTimeApi.save).toHaveBeenCalledTimes(1)
    await button(w, '重新读取岗位时间要求').trigger('click')
    expect(positionTimeApi.context).toHaveBeenCalledTimes(1)
    await button(w, '保留本页要求').trigger('click')
    await button(w, '重新读取岗位时间要求').trigger('click')
    await button(w, '确认放弃并重新读取').trigger('click')
    await flushPromises()
    expect(w.get('#weekly-hours-0').element).toHaveProperty('value', '')
  },
)
it.each([new Error('断网'), new ApiError(502, { code: 'UNKNOWN', message: '回执异常' })])(
  'unknown result freezes body and manually replays same key',
  async (cause) => {
    vi.mocked(positionTimeApi.save).mockRejectedValueOnce(cause)
    const { w } = await setup()
    await choose(w)
    await submit(w)
    const first = vi.mocked(positionTimeApi.save).mock.calls[0]!
    expect(w.text()).toContain('不会自动重试')
    expect(button(w, '保存岗位时间要求').attributes('disabled')).toBeDefined()
    await submit(w)
    expect(positionTimeApi.save).toHaveBeenCalledTimes(1)
    await button(w, '重试原保存').trigger('click')
    await flushPromises()
    expect(vi.mocked(positionTimeApi.save).mock.calls[1]).toEqual(first)
  },
)
it('unknown result reread does not pretend a successful receipt', async () => {
  vi.mocked(positionTimeApi.save).mockRejectedValueOnce(new Error('断网'))
  const { w } = await setup()
  await choose(w)
  await submit(w)
  await button(w, '重新读取岗位时间要求').trigger('click')
  await button(w, '确认放弃并重新读取').trigger('click')
  await flushPromises()
  expect(w.text()).toContain('不将重读当作保存成功')
})
it('400 correction uses a new key for changed content', async () => {
  vi.mocked(positionTimeApi.save).mockRejectedValueOnce(
    new ApiError(400, { code: 'BAD', message: '输入错误' }),
  )
  const { w } = await setup()
  await choose(w)
  await submit(w)
  await w.get('#weekly-hours-0').setValue('3')
  await confirm(w).setValue(true)
  await submit(w)
  expect(vi.mocked(positionTimeApi.save).mock.calls[1]![2]).not.toBe(
    vi.mocked(positionTimeApi.save).mock.calls[0]![2],
  )
})
it.each([401, 403, 404])('%i read removes all private form data', async (code) => {
  vi.mocked(positionTimeApi.context).mockRejectedValue(
    new ApiError(code, { code: 'DENIED', message: '不可读取' }),
  )
  const { w } = await setup()
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).not.toContain(context.team.name)
})
it.each([401, 403, 404])('%i write clears draft and unknown result', async (code) => {
  vi.mocked(positionTimeApi.save).mockRejectedValue(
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
  vi.mocked(positionTimeApi.context).mockRejectedValueOnce(new Error('重读失败'))
  await submit(w)
  expect(w.text()).toContain('保存回执已收到')
  expect(w.find('form').exists()).toBe(false)
  expect(positionTimeApi.save).toHaveBeenCalledTimes(1)
})
it.each(['route', 'account', 'auth'])('late save ignores changed %s identity', async (kind) => {
  const pending = deferred<{ id: string; version: number; lifecycle: string }>()
  vi.mocked(positionTimeApi.save).mockReturnValueOnce(pending.promise)
  const { w, session, router } = await setup()
  await choose(w)
  await submit(w)
  if (kind === 'route') await router.push('/test/12')
  if (kind === 'account') session.user = { ...session.user!, id: '2' }
  if (kind === 'auth') session.authGeneration++
  await flushPromises()
  const reads = vi.mocked(positionTimeApi.context).mock.calls.length
  pending.resolve({ id: '11', version: 2, lifecycle: 'ACTIVE' })
  await flushPromises()
  expect(positionTimeApi.context).toHaveBeenCalledTimes(reads)
  expect(w.text()).not.toContain('岗位时间要求已保存')
  expect(confirm(w).element).toHaveProperty('checked', false)
})
it('logout clears in-flight values and ignores late error', async () => {
  const pending = deferred<{ id: string; version: number; lifecycle: string }>()
  vi.mocked(positionTimeApi.save).mockReturnValueOnce(pending.promise)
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
  expect(positionTimeApi.context).not.toHaveBeenCalled()
  expect(w.find('form').exists()).toBe(false)
})
it('default unknown, explicit sync, invalid mode switch preserves data and requires reconfirmation', async () => {
  const { w } = await setup()
  expect(w.get('#sync-mode-0').element).toHaveProperty('value', 'UNKNOWN')
  await submit(w)
  expect(positionTimeApi.save).not.toHaveBeenCalled()
  await choose(w)
  await w.get('#hard-minimum-0').setValue(true)
  expect(confirm(w).element).toHaveProperty('checked', false)
  await w.get('#sync-mode-0').setValue('NOT_REQUIRED')
  expect(w.get('#weekly-hours-0').element).toHaveProperty('value', '2.5')
  await submit(w)
  expect(positionTimeApi.save).not.toHaveBeenCalled()
  await w.get('#weekly-hours-0').setValue('')
  await w.get('#hard-minimum-0').setValue(false)
  await confirm(w).setValue(true)
  await submit(w)
  expect(vi.mocked(positionTimeApi.save).mock.calls[0]![1]).toEqual({
    expectedVersion: 1,
    positions: [
      {
        positionCode: 'DEV',
        timeRequirement: { syncMode: 'NOT_REQUIRED', weeklyHours: null, hardMinimum: false },
      },
    ],
  })
})
it('zero active roles stays readonly and exposes recruitment link', async () => {
  const value = structuredClone(context)
  value.draft.positions = []
  vi.mocked(positionTimeApi.context).mockResolvedValue(value)
  const { w } = await setup()
  expect(w.text()).toContain('尚无启用岗位')
  expect(w.find('form').exists()).toBe(false)
})
it('loading and unfilled hard minimum never create fabricated hours', async () => {
  const pending = deferred<typeof context>()
  vi.mocked(positionTimeApi.context).mockReturnValueOnce(pending.promise)
  const { w } = await setup()
  expect(w.find('form').exists()).toBe(false)
  pending.resolve(context)
  await flushPromises()
  await w.get('#sync-mode-0').setValue('REQUIRED')
  await w.get('#hard-minimum-0').setValue(true)
  await submit(w)
  expect(positionTimeApi.save).not.toHaveBeenCalled()
  expect(w.get('#weekly-hours-0').element).toHaveProperty('value', '')
})

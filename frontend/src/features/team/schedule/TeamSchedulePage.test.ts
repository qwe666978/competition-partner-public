import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import { mount, flushPromises, type VueWrapper } from '@vue/test-utils'
import { useSessionStore } from '../../../stores/session'
import { ApiError } from '../../../api/http'
import { teamScheduleApi } from './api'
import { context, slot } from './testFixtures'
import Page from './TeamSchedulePage.vue'
vi.mock('./api', () => ({ teamScheduleApi: { context: vi.fn(), save: vi.fn() } }))
const wrappers: VueWrapper[] = []
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(teamScheduleApi.context).mockResolvedValue(structuredClone(context))
  vi.mocked(teamScheduleApi.save).mockResolvedValue({ id: '11', version: 2, lifecycle: 'ACTIVE' })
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
const confirm = (w: VueWrapper) => w.get('#team-schedule-confirm')
async function choose(w: VueWrapper) {
  await w.get('#team-time-zone').setValue('Asia/Shanghai')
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
it('guest does not read private data', async () => {
  const { w } = await setup(false)
  expect(w.text()).toContain('登录后继续')
  expect(teamScheduleApi.context).not.toHaveBeenCalled()
})
it('loading does not show fabricated timezone', async () => {
  const pending = deferred<typeof context>()
  vi.mocked(teamScheduleApi.context).mockReturnValueOnce(pending.promise)
  const { w } = await setup()
  expect(w.find('form').exists()).toBe(false)
  pending.resolve(context)
  await flushPromises()
  expect(w.get('#team-time-zone').element).toHaveProperty('value', '')
})
it('empty is unknown, timezone is never inferred and explicit changes must be confirmed again', async () => {
  const { w } = await setup()
  expect(w.get('#team-time-zone').element).toHaveProperty('value', '')
  expect(w.text()).toContain('不代表成员已承诺')
  await submit(w)
  expect(teamScheduleApi.save).not.toHaveBeenCalled()
  await w.get('#team-time-zone').setValue('Asia/Shanghai')
  await submit(w)
  expect(teamScheduleApi.save).not.toHaveBeenCalled()
  await confirm(w).setValue(true)
  await w.get('#team-time-zone').setValue('UTC')
  expect(confirm(w).element).toHaveProperty('checked', false)
  await confirm(w).setValue(true)
  await submit(w)
  expect(teamScheduleApi.save).toHaveBeenCalledExactlyOnceWith(
    '11',
    { expectedVersion: 1, timeZone: 'UTC', availability: [] },
    expect.any(String),
  )
  expect(confirm(w).element).toHaveProperty('checked', false)
})
it('edits a split-midnight slot and explicitly removes all slots', async () => {
  const value = structuredClone(context)
  value.draft.schedule = { timeZone: 'Asia/Shanghai', availability: [slot] }
  vi.mocked(teamScheduleApi.context).mockResolvedValue(value)
  const { w } = await setup()
  await w.findAll('input[type=checkbox]')[0]!.setValue(true)
  await confirm(w).setValue(true)
  await submit(w)
  expect(vi.mocked(teamScheduleApi.save).mock.calls[0]![1].availability[0]!.endMinute).toBe(1440)
  await button(w, '移除时段').trigger('click')
  await confirm(w).setValue(true)
  await submit(w)
  expect(vi.mocked(teamScheduleApi.save).mock.calls[1]![1].availability).toEqual([])
})
it('incomplete and overlapping rows block writes even with forced submit', async () => {
  const { w } = await setup()
  await w.get('#team-time-zone').setValue('Asia/Shanghai')
  await button(w, '添加时段').trigger('click')
  await submit(w)
  expect(teamScheduleApi.save).not.toHaveBeenCalled()
  expect(w.text()).toContain('跨日请拆分')
})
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
    vi.mocked(teamScheduleApi.context).mockResolvedValue(value)
    const { w } = await setup()
    expect(w.get('fieldset').attributes('disabled')).toBeDefined()
    await submit(w)
    expect(teamScheduleApi.save).not.toHaveBeenCalled()
  },
)
it.each([409, 429])(
  '%i preserves inputs, freezes write and requires explicit discard',
  async (code) => {
    vi.mocked(teamScheduleApi.save).mockRejectedValue(
      new ApiError(code, { code: 'TEST', message: '状态变化' }),
    )
    const { w } = await setup()
    await choose(w)
    await submit(w)
    expect(w.get('#team-time-zone').element).toHaveProperty('value', 'Asia/Shanghai')
    await submit(w)
    expect(teamScheduleApi.save).toHaveBeenCalledTimes(1)
    await button(w, '重新读取团队时间').trigger('click')
    expect(teamScheduleApi.context).toHaveBeenCalledTimes(1)
    await button(w, '保留本页时间').trigger('click')
    await button(w, '重新读取团队时间').trigger('click')
    await button(w, '确认放弃并重新读取').trigger('click')
    await flushPromises()
    expect(w.get('#team-time-zone').element).toHaveProperty('value', '')
  },
)
it.each([new Error('断网'), new ApiError(502, { code: 'UNKNOWN', message: '回执异常' })])(
  'unknown result freezes body and manually replays same key',
  async (cause) => {
    vi.mocked(teamScheduleApi.save).mockRejectedValueOnce(cause)
    const { w } = await setup()
    await choose(w)
    await submit(w)
    const first = vi.mocked(teamScheduleApi.save).mock.calls[0]!
    expect(w.text()).toContain('不会自动重试')
    expect(button(w, '添加时段').attributes('disabled')).toBeDefined()
    await submit(w)
    expect(teamScheduleApi.save).toHaveBeenCalledTimes(1)
    await button(w, '重试原保存').trigger('click')
    await flushPromises()
    expect(vi.mocked(teamScheduleApi.save).mock.calls[1]).toEqual(first)
  },
)
it('unknown result reread does not pretend a successful receipt', async () => {
  vi.mocked(teamScheduleApi.save).mockRejectedValueOnce(new Error('断网'))
  const { w } = await setup()
  await choose(w)
  await submit(w)
  await button(w, '重新读取团队时间').trigger('click')
  await button(w, '确认放弃并重新读取').trigger('click')
  await flushPromises()
  expect(w.text()).toContain('不将重读当作保存成功')
})
it('400 correction uses a new key for changed content', async () => {
  vi.mocked(teamScheduleApi.save).mockRejectedValueOnce(
    new ApiError(400, { code: 'BAD', message: '输入错误' }),
  )
  const { w } = await setup()
  await choose(w)
  await submit(w)
  await w.get('#team-time-zone').setValue('UTC')
  await confirm(w).setValue(true)
  await submit(w)
  expect(vi.mocked(teamScheduleApi.save).mock.calls[1]![2]).not.toBe(
    vi.mocked(teamScheduleApi.save).mock.calls[0]![2],
  )
})
it.each([401, 403, 404])('%i read removes all private form data', async (code) => {
  vi.mocked(teamScheduleApi.context).mockRejectedValue(
    new ApiError(code, { code: 'DENIED', message: '不可读取' }),
  )
  const { w } = await setup()
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).not.toContain(context.team.name)
})
it.each([401, 403, 404])('%i write clears draft and unknown result', async (code) => {
  vi.mocked(teamScheduleApi.save).mockRejectedValue(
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
  vi.mocked(teamScheduleApi.context).mockRejectedValueOnce(new Error('重读失败'))
  await submit(w)
  expect(w.text()).toContain('保存回执已收到')
  expect(w.find('form').exists()).toBe(false)
  expect(teamScheduleApi.save).toHaveBeenCalledTimes(1)
})
it.each(['route', 'account', 'auth'])('late save ignores changed %s identity', async (kind) => {
  const pending = deferred<{ id: string; version: number; lifecycle: string }>()
  vi.mocked(teamScheduleApi.save).mockReturnValueOnce(pending.promise)
  const { w, session, router } = await setup()
  await choose(w)
  await submit(w)
  if (kind === 'route') await router.push('/test/12')
  if (kind === 'account') session.user = { ...session.user!, id: '2' }
  if (kind === 'auth') session.authGeneration++
  await flushPromises()
  const reads = vi.mocked(teamScheduleApi.context).mock.calls.length
  pending.resolve({ id: '11', version: 2, lifecycle: 'ACTIVE' })
  await flushPromises()
  expect(teamScheduleApi.context).toHaveBeenCalledTimes(reads)
  expect(w.text()).not.toContain('团队时间已保存')
  expect(confirm(w).element).toHaveProperty('checked', false)
})
it('logout clears in-flight values and ignores late error', async () => {
  const pending = deferred<{ id: string; version: number; lifecycle: string }>()
  vi.mocked(teamScheduleApi.save).mockReturnValueOnce(pending.promise)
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
it('frozen rows cannot be removed during an unknown result', async () => {
  const value = structuredClone(context)
  value.draft.schedule = { timeZone: 'Asia/Shanghai', availability: [slot] }
  vi.mocked(teamScheduleApi.context).mockResolvedValue(value)
  vi.mocked(teamScheduleApi.save).mockRejectedValueOnce(new Error('断网'))
  const { w } = await setup()
  await w.get('#team-time-zone').setValue('UTC')
  await confirm(w).setValue(true)
  await submit(w)
  expect(button(w, '移除时段').attributes('disabled')).toBeDefined()
})

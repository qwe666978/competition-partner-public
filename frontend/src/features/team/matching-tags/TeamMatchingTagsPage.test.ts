import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import { mount, flushPromises, type VueWrapper } from '@vue/test-utils'
import { useSessionStore } from '../../../stores/session'
import { ApiError } from '../../../api/http'
import { teamMatchingApi } from './api'
import { context } from './testFixtures'
import Page from './TeamMatchingTagsPage.vue'
vi.mock('./api', async (original) => ({
  ...(await original<typeof import('./api')>()),
  teamMatchingApi: { context: vi.fn(), save: vi.fn() },
}))
const wrappers: VueWrapper[] = []
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(teamMatchingApi.context).mockResolvedValue(structuredClone(context))
  vi.mocked(teamMatchingApi.save).mockResolvedValue({ id: '11', version: 2, lifecycle: 'ACTIVE' })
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
      email: 'test@example.test',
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
  await router.isReady()
  const w = mount(Page, { global: { plugins: [pinia, router] } })
  wrappers.push(w)
  await flushPromises()
  return { w, session, router }
}
const button = (w: VueWrapper, name: string) => w.findAll('button').find((b) => b.text() === name)!
const confirm = (w: VueWrapper) => w.findAll('input[type=checkbox]').at(-1)!
async function choose(w: VueWrapper) {
  await w.get('input[value=LEARNING]').setValue(true)
  await confirm(w).setValue(true)
}
async function submit(w: VueWrapper) {
  await w.get('form').trigger('submit')
  await flushPromises()
}
function deferred<T>() {
  let resolve!: (value: T) => void
  let reject!: (value: unknown) => void
  const promise = new Promise<T>((yes, no) => {
    resolve = yes
    reject = no
  })
  return { resolve, reject, promise }
}
it('guest does not request captain data', async () => {
  const { w } = await setup(false)
  expect(w.text()).toContain('登录后继续')
  expect(teamMatchingApi.context).not.toHaveBeenCalled()
})
it('loading shows no fabricated selections', async () => {
  const pending = deferred<typeof context>()
  vi.mocked(teamMatchingApi.context).mockReturnValueOnce(pending.promise)
  const { w } = await setup()
  expect(w.find('form').exists()).toBe(false)
  pending.resolve(context)
  await flushPromises()
  expect(w.findAll('input:checked')).toHaveLength(0)
})
it('empty is unknown and requires explicit changes and confirmation', async () => {
  const { w } = await setup()
  expect(w.text()).toContain('空列表表示未填写或未知')
  expect(w.findAll('input:checked')).toHaveLength(0)
  await submit(w)
  expect(teamMatchingApi.save).not.toHaveBeenCalled()
  await w.get('input[value=LEARNING]').setValue(true)
  await submit(w)
  expect(teamMatchingApi.save).not.toHaveBeenCalled()
  await confirm(w).setValue(true)
  await w.get('input[value=AWARD]').setValue(true)
  expect(confirm(w).element).toHaveProperty('checked', false)
  await confirm(w).setValue(true)
  await submit(w)
  expect(teamMatchingApi.save).toHaveBeenCalledExactlyOnceWith(
    '11',
    { expectedVersion: 1, goals: ['AWARD', 'LEARNING'], cooperationPreferences: [] },
    expect.any(String),
  )
  expect(confirm(w).element).toHaveProperty('checked', false)
})
it('can explicitly clear all saved tags without inheriting free text', async () => {
  const value = structuredClone(context)
  value.draft.matching = { goals: ['AWARD'], cooperationPreferences: ['ASYNC'] }
  vi.mocked(teamMatchingApi.context).mockResolvedValue(value)
  const { w } = await setup()
  await w.get('input[value=AWARD]').setValue(false)
  await w.get('input[value=ASYNC]').setValue(false)
  await confirm(w).setValue(true)
  await submit(w)
  expect(teamMatchingApi.save).toHaveBeenCalledWith(
    '11',
    { expectedVersion: 1, goals: [], cooperationPreferences: [] },
    expect.any(String),
  )
})
it.each(['PENDING', 'APPROVED', 'COMPLETED', 'VERSION', 'SOURCE', 'DEADLINE'])(
  '%s blocks editing and forged submission',
  async (kind) => {
    const value = structuredClone(context)
    if (['PENDING', 'APPROVED'].includes(kind))
      value.team.reviewStatus = value.draft.reviewStatus = kind
    if (kind === 'COMPLETED') value.team.lifecycle = value.draft.lifecycle = 'COMPLETED'
    if (kind === 'VERSION') value.team.version = 2
    if (kind === 'SOURCE') value.source = null
    if (kind === 'DEADLINE') value.team.recruitmentDeadline = '2000-01-01'
    vi.mocked(teamMatchingApi.context).mockResolvedValue(value)
    const { w } = await setup()
    expect(w.get('fieldset').attributes('disabled')).toBeDefined()
    await submit(w)
    expect(teamMatchingApi.save).not.toHaveBeenCalled()
  },
)
it.each([409, 429])(
  '%i locks writes, preserves inputs and requires discard before reread',
  async (code) => {
    vi.mocked(teamMatchingApi.save).mockRejectedValue(
      new ApiError(code, { code: 'TEST', message: '状态变化' }),
    )
    const { w } = await setup()
    await choose(w)
    await submit(w)
    expect(w.get('input[value=LEARNING]').element).toHaveProperty('checked', true)
    await submit(w)
    expect(teamMatchingApi.save).toHaveBeenCalledTimes(1)
    await button(w, '重新读取目标与偏好').trigger('click')
    expect(teamMatchingApi.context).toHaveBeenCalledTimes(1)
    await button(w, '保留本页选择').trigger('click')
    expect(w.get('input[value=LEARNING]').element).toHaveProperty('checked', true)
    await button(w, '重新读取目标与偏好').trigger('click')
    await button(w, '确认放弃并重新读取').trigger('click')
    await flushPromises()
    expect(w.get('input[value=LEARNING]').element).toHaveProperty('checked', false)
  },
)
it.each([new Error('网络中断'), new ApiError(502, { code: 'UNKNOWN', message: '回执异常' })])(
  'unknown result freezes body and retries only original operation key',
  async (cause) => {
    vi.mocked(teamMatchingApi.save).mockRejectedValueOnce(cause)
    const { w } = await setup()
    await choose(w)
    await submit(w)
    const first = vi.mocked(teamMatchingApi.save).mock.calls[0]!
    expect(w.text()).toContain('不会自动重试')
    expect(w.get('fieldset').attributes('disabled')).toBeDefined()
    await submit(w)
    expect(teamMatchingApi.save).toHaveBeenCalledTimes(1)
    await button(w, '重试原保存').trigger('click')
    await flushPromises()
    expect(vi.mocked(teamMatchingApi.save).mock.calls[1]).toEqual(first)
  },
)
it('unknown result explicit reread does not claim success', async () => {
  vi.mocked(teamMatchingApi.save).mockRejectedValueOnce(new Error('未知'))
  const { w } = await setup()
  await choose(w)
  await submit(w)
  await button(w, '重新读取目标与偏好').trigger('click')
  await button(w, '确认放弃并重新读取').trigger('click')
  await flushPromises()
  expect(w.text()).toContain('不将重读当作保存成功')
  expect(w.text()).not.toContain('合作目标与偏好已保存')
})
it('400 permits correction with new body and operation key', async () => {
  vi.mocked(teamMatchingApi.save).mockRejectedValueOnce(
    new ApiError(400, { code: 'BAD', message: '输入不符' }),
  )
  const { w } = await setup()
  await choose(w)
  await submit(w)
  const key = vi.mocked(teamMatchingApi.save).mock.calls[0]![2]
  await w.get('input[value=ASYNC]').setValue(true)
  await confirm(w).setValue(true)
  await submit(w)
  expect(vi.mocked(teamMatchingApi.save).mock.calls[1]![2]).not.toBe(key)
})
it.each([401, 403, 404])('%i read clears private content', async (code) => {
  vi.mocked(teamMatchingApi.context).mockRejectedValue(
    new ApiError(code, { code: 'DENIED', message: '不可读取' }),
  )
  const { w } = await setup()
  expect(w.text()).not.toContain(context.team.name)
  expect(w.find('form').exists()).toBe(false)
})
it.each([401, 403, 404])('%i write clears private selections and retry body', async (code) => {
  vi.mocked(teamMatchingApi.save).mockRejectedValue(
    new ApiError(code, { code: 'DENIED', message: '不可保存' }),
  )
  const { w } = await setup()
  await choose(w)
  await submit(w)
  expect(w.text()).not.toContain(context.team.name)
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).not.toContain('重试原保存')
})
it('acknowledged save with failed reread cannot write again', async () => {
  const { w } = await setup()
  await choose(w)
  vi.mocked(teamMatchingApi.context).mockRejectedValueOnce(new Error('重读失败'))
  await submit(w)
  expect(w.text()).toContain('保存回执已收到')
  expect(w.find('form').exists()).toBe(false)
  expect(teamMatchingApi.save).toHaveBeenCalledTimes(1)
})
it.each(['route', 'account', 'auth'])(
  'late save cannot affect a changed %s context',
  async (kind) => {
    const pending = deferred<{ id: string; version: number; lifecycle: string }>()
    vi.mocked(teamMatchingApi.save).mockReturnValueOnce(pending.promise)
    const { w, session, router } = await setup()
    await choose(w)
    await submit(w)
    if (kind === 'route') await router.push('/test/12')
    if (kind === 'account') session.user = { ...session.user!, id: '2' }
    if (kind === 'auth') session.authGeneration++
    await flushPromises()
    const reads = vi.mocked(teamMatchingApi.context).mock.calls.length
    pending.resolve({ id: '11', version: 2, lifecycle: 'ACTIVE' })
    await flushPromises()
    expect(teamMatchingApi.context).toHaveBeenCalledTimes(reads)
    expect(w.text()).not.toContain('合作目标与偏好已保存')
    expect(confirm(w).element).toHaveProperty('checked', false)
  },
)
it('logout clears in-flight input and ignores late errors', async () => {
  const pending = deferred<{ id: string; version: number; lifecycle: string }>()
  vi.mocked(teamMatchingApi.save).mockReturnValueOnce(pending.promise)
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

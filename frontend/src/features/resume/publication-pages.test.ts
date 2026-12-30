import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { mount, flushPromises, type VueWrapper } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { createRouter, createMemoryHistory } from 'vue-router'
import { useSessionStore } from '../../stores/session'
import { ApiError } from '../../api/http'
import { publicationApi, type PublicationContext } from './publication-api'
import { item } from './testFixtures'
import Page from './ExperiencePublicationPage.vue'
vi.mock('./publication-api', async (original) => ({
  ...(await original<typeof import('./publication-api')>()),
  publicationApi: { context: vi.fn(), save: vi.fn() },
}))
const context = (): PublicationContext => ({
  title: item.title,
  currentVersion: 1,
  settings: {
    version: 0,
    contentVersion: null,
    enabled: false,
    fields: [],
    state: 'DISABLED',
    publicAvailable: false,
  },
  content: null,
})
const wrappers: VueWrapper[] = []
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(publicationApi.context).mockResolvedValue(context())
  vi.mocked(publicationApi.save).mockResolvedValue({
    version: 1,
    contentVersion: 1,
    enabled: true,
    recordedAt: '2026-11-26T00:00:00Z',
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
      nickname: '合成',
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
      { path: '/:pathMatch(.*)*', component: { template: '<p>test</p>' } },
    ],
  })
  await router.push('/test/' + item.id)
  const w = mount(Page, { global: { plugins: [pinia, router] } })
  wrappers.push(w)
  await flushPromises()
  return { w, session, router }
}
const button = (w: VueWrapper, label: string) =>
  w.findAll('button').find((b) => b.text() === label)!
async function confirm(w: VueWrapper) {
  await w.findAll('input[type=checkbox]').at(-1)!.setValue(true)
}
async function submit(w: VueWrapper) {
  await w.get('form').trigger('submit')
  await flushPromises()
}
async function enable(w: VueWrapper) {
  await w.findAll('input[type=checkbox]')[0]!.setValue(true)
}
const fail = (status: number) => new ApiError(status, { code: 'TEST', message: '合成失败' })
it('guest does not read any private context', async () => {
  const { w } = await setup(false)
  expect(w.text()).toContain('登录后继续')
  expect(publicationApi.context).not.toHaveBeenCalled()
})
it('starts private with all selections off and refuses an unconfirmed write', async () => {
  const { w } = await setup()
  for (const input of w.findAll('input[type=checkbox]'))
    expect(input.element).toHaveProperty('checked', false)
  expect(w.text()).toContain('保存不自动发布')
  await submit(w)
  expect(publicationApi.save).not.toHaveBeenCalled()
})
it('explicit selection posts exact versions and shows receipt without treating it as current state', async () => {
  const { w } = await setup()
  await enable(w)
  await w.get('input[value=ROLE]').setValue(true)
  await confirm(w)
  await submit(w)
  expect(publicationApi.save).toHaveBeenCalledWith(
    item.id,
    {
      expectedVersion: 0,
      expectedContentVersion: 1,
      enabled: true,
      fields: ['ROLE'],
      policyVersion: 'RESUME_PUBLICATION_V1',
      consentAccepted: true,
    },
    expect.any(String),
  )
  expect(w.text()).toContain('保存回执已确认')
  expect(w.text()).not.toContain(item.title)
  expect(w.find('form').exists()).toBe(false)
})
it('a conflict hides a formerly prepared preview even without local field changes', async () => {
  vi.mocked(publicationApi.context).mockResolvedValue({
    ...context(),
    settings: {
      ...context().settings,
      version: 1,
      contentVersion: 1,
      enabled: true,
      fields: ['ROLE'],
      state: 'PREPARED',
    },
    content: {
      title: item.title,
      categoryCode: 'TECHNOLOGY',
      sourceType: 'USER_CLAIM',
      roleText: '不再可信的旧预览',
      resultText: null,
      startDate: null,
      endDate: null,
      awards: [],
    },
  })
  vi.mocked(publicationApi.save).mockRejectedValue(fail(409))
  const { w } = await setup()
  expect(w.text()).toContain('不再可信的旧预览')
  await confirm(w)
  await submit(w)
  expect(w.text()).not.toContain('不再可信的旧预览')
  expect(w.text()).toContain('服务器状态需要重新核对')
})
it('changing a field clears previous confirmation', async () => {
  const { w } = await setup()
  await confirm(w)
  await w.get('input[value=RESULT]').setValue(true)
  await submit(w)
  expect(publicationApi.save).not.toHaveBeenCalled()
})
it('shows retained stale choices but never an old preview', async () => {
  vi.mocked(publicationApi.context).mockResolvedValue({
    ...context(),
    currentVersion: 2,
    settings: {
      ...context().settings,
      version: 1,
      contentVersion: 1,
      enabled: true,
      fields: ['ROLE'],
      state: 'STALE',
    },
  })
  const { w } = await setup()
  expect(w.text()).toContain('原设置绑定第 1 版')
  await confirm(w)
  await submit(w)
  expect(vi.mocked(publicationApi.save).mock.calls[0]![1].expectedContentVersion).toBe(2)
})
it('a prepared preview renders selected content as plain text and hides it while editing', async () => {
  vi.mocked(publicationApi.context).mockResolvedValue({
    ...context(),
    settings: {
      ...context().settings,
      version: 1,
      contentVersion: 1,
      enabled: true,
      fields: ['ROLE'],
      state: 'PREPARED',
    },
    content: {
      title: item.title,
      categoryCode: 'TECHNOLOGY',
      sourceType: 'USER_CLAIM',
      roleText: '<img src=x onerror=alert(1)>',
      resultText: null,
      startDate: null,
      endDate: null,
      awards: [],
    },
  })
  const { w } = await setup()
  expect(w.text()).toContain('<img src=x onerror=alert(1)>')
  expect(w.find('img').exists()).toBe(false)
  await w.get('input[value=RESULT]').setValue(true)
  expect(w.text()).not.toContain('<img src=x onerror=alert(1)>')
  expect(w.text()).toContain('选择有未保存的修改')
})
it('age-restricted state still allows an explicit close with retained fields', async () => {
  vi.mocked(publicationApi.context).mockResolvedValue({
    ...context(),
    settings: {
      ...context().settings,
      version: 1,
      contentVersion: 1,
      enabled: true,
      fields: ['ROLE'],
      state: 'AGE_RESTRICTED',
    },
  })
  const { w } = await setup()
  await w.findAll('input[type=checkbox]')[0]!.setValue(false)
  await confirm(w)
  await submit(w)
  expect(vi.mocked(publicationApi.save).mock.calls[0]![1]).toMatchObject({
    enabled: false,
    consentAccepted: false,
    fields: ['ROLE'],
  })
})
it.each([401, 403, 404, 500])('read %s never reveals a private form', async (status) => {
  vi.mocked(publicationApi.context).mockRejectedValue(fail(status))
  const { w } = await setup()
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).not.toContain(item.title)
})
it.each([401, 403, 404])('write %s clears title, selections and preview', async (status) => {
  vi.mocked(publicationApi.save).mockRejectedValue(fail(status))
  const { w } = await setup()
  await confirm(w)
  await submit(w)
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).not.toContain(item.title)
})
it.each([409, 429])('write %s blocks further saves until explicit reread', async (status) => {
  vi.mocked(publicationApi.save).mockRejectedValue(fail(status))
  const { w } = await setup()
  await confirm(w)
  await submit(w)
  await submit(w)
  expect(publicationApi.save).toHaveBeenCalledTimes(1)
  await button(w, '重新读取设置与预览').trigger('click')
  await flushPromises()
  await confirm(w)
  expect(w.findAll('input[type=checkbox]').at(-1)!.element).toHaveProperty('checked', true)
})
it.each([0, 500, 502])(
  'unknown %s freezes exact body and operation key for manual replay',
  async (status) => {
    vi.mocked(publicationApi.save).mockRejectedValueOnce(fail(status))
    const { w } = await setup()
    await enable(w)
    await confirm(w)
    await submit(w)
    const first = vi.mocked(publicationApi.save).mock.calls[0]
    expect(w.text()).toContain('原保存请求已冻结')
    expect(w.get('fieldset').element).toHaveProperty('disabled', true)
    await button(w, '重试原请求').trigger('click')
    await flushPromises()
    expect(vi.mocked(publicationApi.save).mock.calls[1]).toEqual(first)
    expect(w.text()).toContain('保存回执已确认')
  },
)
it('reread needs discard confirmation and cancellation preserves the draft', async () => {
  const { w } = await setup()
  await enable(w)
  await button(w, '重新读取设置与预览').trigger('click')
  expect(publicationApi.context).toHaveBeenCalledTimes(1)
  await button(w, '保留本页选择').trigger('click')
  expect(w.findAll('input[type=checkbox]')[0]!.element).toHaveProperty('checked', true)
  await button(w, '重新读取设置与预览').trigger('click')
  await button(w, '确认放弃并重新读取').trigger('click')
  await flushPromises()
  expect(publicationApi.context).toHaveBeenCalledTimes(2)
  expect(w.findAll('input[type=checkbox]')[0]!.element).toHaveProperty('checked', false)
})
it('failed reread removes the previous private preview instead of displaying stale data', async () => {
  const { w } = await setup()
  vi.mocked(publicationApi.context).mockRejectedValueOnce(fail(500))
  await button(w, '重新读取设置与预览').trigger('click')
  await flushPromises()
  expect(w.text()).not.toContain(item.title)
  expect(w.find('form').exists()).toBe(false)
})
it('logout while a save is pending discards the late receipt and draft', async () => {
  let resolve!: (value: Awaited<ReturnType<typeof publicationApi.save>>) => void
  vi.mocked(publicationApi.save).mockReturnValue(
    new Promise((r) => {
      resolve = r
    }),
  )
  const { w, session } = await setup()
  await confirm(w)
  await w.get('form').trigger('submit')
  session.user = null
  await flushPromises()
  resolve({ version: 1, contentVersion: 1, enabled: false, recordedAt: '2026-11-26T00:00:00Z' })
  await flushPromises()
  expect(w.text()).not.toContain(item.title)
  expect(w.text()).not.toContain('保存回执已确认')
})
it('route change clears draft and ignores the old pending save', async () => {
  let resolve!: (value: Awaited<ReturnType<typeof publicationApi.save>>) => void
  vi.mocked(publicationApi.save).mockReturnValue(
    new Promise((r) => {
      resolve = r
    }),
  )
  const { w, router } = await setup()
  await confirm(w)
  await w.get('form').trigger('submit')
  vi.mocked(publicationApi.context).mockResolvedValue({ ...context(), title: '另一条合成经历' })
  await router.push('/test/22222222-2222-4222-8222-222222222222')
  await flushPromises()
  resolve({ version: 1, contentVersion: 1, enabled: false, recordedAt: '2026-11-26T00:00:00Z' })
  await flushPromises()
  expect(w.text()).toContain('另一条合成经历')
  expect(w.text()).not.toContain('保存回执已确认')
})

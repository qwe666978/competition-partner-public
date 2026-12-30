import { afterEach, beforeEach, it, expect, vi } from 'vitest'
import { mount, flushPromises, type VueWrapper } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { createRouter, createMemoryHistory } from 'vue-router'
import { useSessionStore } from '../../stores/session'
import { ApiError } from '../../api/http'
import { experienceApi } from './api'
import { normalized } from './model'
import { item } from './testFixtures'
import Edit from './ExperienceEditPage.vue'
import History from './ExperienceHistoryPage.vue'
vi.mock('./api', () => ({ experienceApi: { detail: vi.fn(), update: vi.fn(), history: vi.fn() } }))
const wrappers: VueWrapper[] = []
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(experienceApi.detail).mockResolvedValue(item)
  vi.mocked(experienceApi.update).mockResolvedValue({ ...item, version: 2, title: '新版' })
  vi.mocked(experienceApi.history).mockResolvedValue({
    items: [
      { ...normalized(item), version: 1, sourceType: 'USER_CLAIM', recordedAt: item.createdAt },
    ],
    total: 1,
    page: 1,
    size: 20,
  })
})
afterEach(() => wrappers.splice(0).forEach((w) => w.unmount()))
async function setup(component = Edit, signedIn = true) {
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
      { path: '/test/:id', component },
      { path: '/:pathMatch(.*)*', component: { template: '<p>test</p>' } },
    ],
  })
  await router.push('/test/' + item.id)
  const w = mount(component, { global: { plugins: [pinia, router] } })
  wrappers.push(w)
  await flushPromises()
  return { w, session, router }
}
const button = (w: VueWrapper, name: string) => w.findAll('button').find((b) => b.text() === name)!
async function edit(w: VueWrapper) {
  await w.get('#experience-title').setValue('新版')
  await w.get('input[type=checkbox]').setValue(true)
}
async function submit(w: VueWrapper) {
  await w.get('form').trigger('submit')
  await flushPromises()
}
it('guest does not request private detail', async () => {
  const { w } = await setup(Edit, false)
  expect(w.text()).toContain('登录后继续')
  expect(experienceApi.detail).not.toHaveBeenCalled()
})
it('unchanged input cannot save; changed input requires confirmation', async () => {
  const { w } = await setup()
  await submit(w)
  expect(experienceApi.update).not.toHaveBeenCalled()
  await edit(w)
  await submit(w)
  expect(experienceApi.update).toHaveBeenCalledWith(
    item.id,
    { expectedVersion: 1, content: { ...normalized(item), title: '新版' } },
    expect.any(String),
  )
  expect(w.text()).toContain('生成第 2 版')
  expect(w.find('form').exists()).toBe(false)
})
it('field change cancels prior confirmation', async () => {
  const { w } = await setup()
  await edit(w)
  await w.get('#experience-role').setValue('新角色')
  await submit(w)
  expect(experienceApi.update).not.toHaveBeenCalled()
})
it.each([409, 429])('%s preserves draft and blocks save until reread', async (status) => {
  vi.mocked(experienceApi.update).mockRejectedValue(
    new ApiError(status, { code: 'CHANGED', message: '状态变化' }),
  )
  const { w } = await setup()
  await edit(w)
  await submit(w)
  expect(w.get('#experience-title').element).toHaveProperty('value', '新版')
  await submit(w)
  expect(experienceApi.update).toHaveBeenCalledTimes(1)
  await button(w, '重新读取最新版本').trigger('click')
  expect(w.text()).toContain('重新读取会放弃')
  await button(w, '确认放弃并重新读取').trigger('click')
  await flushPromises()
  expect(w.get('#experience-title').element).toHaveProperty('value', item.title)
})
it('unknown result freezes original nested body and operation key', async () => {
  vi.mocked(experienceApi.update).mockRejectedValueOnce(
    new ApiError(0, { code: 'NETWORK', message: '断网' }),
  )
  const { w } = await setup()
  await edit(w)
  await submit(w)
  const first = vi.mocked(experienceApi.update).mock.calls[0]
  expect(w.get('fieldset').attributes('disabled')).toBeDefined()
  await button(w, '重试原修改').trigger('click')
  await flushPromises()
  expect(vi.mocked(experienceApi.update).mock.calls[1]).toEqual(first)
})
it('late update after account change cannot expose private receipt', async () => {
  let done!: (v: typeof item) => void
  vi.mocked(experienceApi.update).mockReturnValue(new Promise((r) => (done = r)))
  const { w, session } = await setup()
  await edit(w)
  await w.get('form').trigger('submit')
  session.user = null
  await flushPromises()
  done({ ...item, version: 2 })
  await flushPromises()
  expect(w.find('#experience-title').exists()).toBe(false)
  expect(w.text()).not.toContain('修改已保存')
})
it.each([401, 403, 404])('private update denial %s clears fields', async (status) => {
  vi.mocked(experienceApi.update).mockRejectedValue(
    new ApiError(status, { code: 'DENIED', message: '无权' }),
  )
  const { w } = await setup()
  await edit(w)
  await submit(w)
  expect(w.find('#experience-title').exists()).toBe(false)
})
it('history displays plain text and clears on logout', async () => {
  vi.mocked(experienceApi.history).mockResolvedValue({
    items: [
      {
        ...normalized(item),
        title: '<img src=x>',
        version: 1,
        sourceType: 'USER_CLAIM',
        recordedAt: item.createdAt,
      },
    ],
    total: 1,
    page: 1,
    size: 20,
  })
  const { w, session } = await setup(History)
  expect(w.text()).toContain('<img src=x>')
  expect(w.find('img').exists()).toBe(false)
  session.user = null
  await flushPromises()
  expect(w.text()).not.toContain('<img src=x>')
})
it('history failure exposes retry without showing records', async () => {
  vi.mocked(experienceApi.history).mockRejectedValue(
    new ApiError(502, { code: 'BAD', message: '历史格式错误' }),
  )
  const { w } = await setup(History)
  expect(w.text()).toContain('暂时无法读取资料')
  expect(w.find('article').exists()).toBe(false)
})

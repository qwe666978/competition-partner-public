import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { useSessionStore } from '../../../stores/session'
import { ApiError } from '../../../api/http'
import { positionCatalogApi as api } from './api'
import Page from './AdminSportPositionsPanel.vue'
vi.mock('./api', async (original) => ({
  ...(await original<typeof import('./api')>()),
  positionCatalogApi: { list: vi.fn(), write: vi.fn() },
}))
const entry = { id: '8', sportId: '5', code: 'SYNTH', name: '合成项目', enabled: false, version: 1 }
const result = { items: [entry], page: 1, size: 20, total: 1 }
const wrappers: VueWrapper[] = []
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(api.list).mockResolvedValue(structuredClone(result))
  vi.mocked(api.write).mockResolvedValue({ ...entry })
})
afterEach(() => wrappers.splice(0).forEach((w) => w.unmount()))
async function setup(role: string | null = 'ADMIN') {
  const pinia = createPinia()
  setActivePinia(pinia)
  const session = useSessionStore()
  session.initialized = true
  if (role)
    session.user = {
      id: '1',
      email: 'synthetic@example.invalid',
      nickname: '合成',
      school: null,
      major: null,
      cityCode: null,
      bio: null,
      background: null,
      visibility: 'PRIVATE',
      discoverable: false,
      emailVerified: false,
      version: 1,
      roles: [role],
    }
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/', component: Page },
      { path: '/login', component: { template: '<p>登录</p>' } },
      { path: '/account', component: { template: '<p>个人中心</p>' } },
    ],
  })
  await router.push('/')
  const w = mount(Page, {
    props: { sport: { id: '5', code: 'PARENT', name: '合成父项目', enabled: false, version: 1 } },
    global: { plugins: [pinia, router] },
  })
  wrappers.push(w)
  await flushPromises()
  return { w, session }
}
const button = (w: VueWrapper, name: string) => w.findAll('button').find((b) => b.text() === name)!
async function fill(w: VueWrapper) {
  await w.get('#position-code').setValue('SYNTH')
  await w.get('#position-name').setValue('合成项目')
  await w.get('#position-reason').setValue('核对')
  await w.get('#position-confirm').setValue(true)
}
async function save(w: VueWrapper) {
  await w.get('.catalog-editor form').trigger('submit')
  await flushPromises()
}
it.each([null, 'USER', 'MODERATOR'])(
  'guest or non-admin cannot fetch admin list or access forms %s',
  async (role) => {
    const { w } = await setup(role)
    expect(api.list).not.toHaveBeenCalled()
    expect(w.find('form').exists()).toBe(false)
  },
)
it('does not save on load; requires explicit confirmation, resets it on edits', async () => {
  const { w } = await setup()
  await fill(w)
  await w.get('#position-name').setValue('修改')
  await save(w)
  expect(api.write).not.toHaveBeenCalled()
  await w.get('#position-confirm').setValue(true)
  await save(w)
  expect(api.write).toHaveBeenCalledExactlyOnceWith('5', {
    kind: 'create',
    code: 'SYNTH',
    name: '修改',
    reason: '核对',
  })
})
it('rename keeps immutable code and read version, state requires its own action', async () => {
  const { w } = await setup()
  await w.get('[aria-label="改名 SYNTH"]').trigger('click')
  expect(w.get('#position-code').attributes('readonly')).toBeDefined()
  await w.get('#position-name').setValue('改名')
  await w.get('#position-reason').setValue('核对')
  await w.get('#position-confirm').setValue(true)
  await save(w)
  expect(api.write).toHaveBeenCalledWith('5', {
    kind: 'name',
    position: entry,
    name: '改名',
    reason: '核对',
  })
  await w.get('[aria-label="启用 SYNTH"]').trigger('click')
  await w.get('#position-reason').setValue('启用核对')
  await w.get('#position-confirm').setValue(true)
  await save(w)
  expect(api.write).toHaveBeenLastCalledWith('5', {
    kind: 'state',
    position: entry,
    enabled: true,
    reason: '启用核对',
  })
})
it.each([0, 409, 429, 502])(
  'failed/uncertain write blocks retries until explicit reread %s',
  async (status) => {
    vi.mocked(api.write).mockRejectedValue(
      new ApiError(status, { code: 'TEST', message: '合成失败' }),
    )
    const { w } = await setup()
    await fill(w)
    await save(w)
    await save(w)
    expect(api.write).toHaveBeenCalledTimes(1)
    expect(w.get('#position-confirm').element).toHaveProperty('checked', false)
    await button(w, '重新读取词典').trigger('click')
    expect(w.text()).toContain('继续读取会放弃')
    await button(w, '确认放弃并重新读取').trigger('click')
    await flushPromises()
    expect(w.get('fieldset').attributes('disabled')).toBeUndefined()
    expect(w.text()).not.toContain('保存结果尚未确认')
    expect(w.text()).not.toContain('编码已存在或版本已变化')
  },
)
it('search is preserved across explicit discard, page reset and no writes', async () => {
  const { w } = await setup()
  await fill(w)
  await w.get('#position-search').setValue('新的搜索')
  await w.get('.catalog-search').trigger('submit')
  await w.get('.catalog-search').trigger('submit')
  expect(api.list).toHaveBeenCalledTimes(1)
  await button(w, '确认放弃并重新读取').trigger('click')
  await flushPromises()
  expect(api.list).toHaveBeenLastCalledWith('5', 1, '新的搜索')
  expect(api.write).not.toHaveBeenCalled()
})
it('permission loss clears private list and inputs; delayed response cannot refill', async () => {
  let finish!: (v: typeof result) => void
  const { w, session } = await setup()
  vi.mocked(api.list).mockImplementationOnce(
    () =>
      new Promise((r) => {
        finish = r
      }),
  )
  await button(w, '重新读取词典').trigger('click')
  session.user = { ...session.user!, roles: ['USER'] }
  await flushPromises()
  finish(result)
  await flushPromises()
  expect(w.text()).not.toContain('SYNTH')
  expect(w.find('form').exists()).toBe(false)
})
it('late write after logout cannot show success or repopulate form', async () => {
  let finish!: (v: typeof entry) => void
  vi.mocked(api.write).mockImplementationOnce(
    () =>
      new Promise((r) => {
        finish = r
      }),
  )
  const { w, session } = await setup()
  await fill(w)
  await w.get('.catalog-editor form').trigger('submit')
  session.user = null
  session.authGeneration++
  await flushPromises()
  finish(entry)
  await flushPromises()
  expect(w.text()).not.toContain('操作已保存')
  expect(w.find('form').exists()).toBe(false)
})
it('empty catalog is explicit and does not invent data', async () => {
  vi.mocked(api.list).mockResolvedValue({ items: [], page: 1, size: 20, total: 0 })
  const { w } = await setup()
  expect(w.text()).toContain('正式词典须人工录入')
  expect(w.find('table').exists()).toBe(false)
})
it('leaving a dirty position requires confirmation and does not save', async () => {
  const { w } = await setup()
  await fill(w)
  await button(w, '返回项目词典').trigger('click')
  expect(w.emitted('close')).toBeUndefined()
  await button(w, '继续维护位置').trigger('click')
  expect(w.get('#position-code').element).toHaveProperty('value', 'SYNTH')
  await button(w, '返回项目词典').trigger('click')
  await button(w, '确认放弃并返回').trigger('click')
  expect(w.emitted('close')).toHaveLength(1)
  expect(api.write).not.toHaveBeenCalled()
})
it('changing parent clears input and ignores late responses from previous project', async () => {
  let finish!: (v: typeof result) => void
  const { w } = await setup()
  vi.mocked(api.list).mockImplementationOnce(
    () =>
      new Promise((r) => {
        finish = r
      }),
  )
  await button(w, '重新读取词典').trigger('click')
  vi.mocked(api.list).mockResolvedValue({ items: [], page: 1, size: 20, total: 0 })
  await w.setProps({
    sport: { id: '6', code: 'OTHER', name: '另一个合成项目', enabled: true, version: 1 },
  })
  await flushPromises()
  finish(result)
  await flushPromises()
  expect(api.list).toHaveBeenLastCalledWith('6', 1, '')
  expect(w.text()).not.toContain('SYNTH')
  expect(w.text()).toContain('另一个合成项目')
})

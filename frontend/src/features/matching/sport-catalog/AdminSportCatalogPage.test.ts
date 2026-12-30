import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { useSessionStore } from '../../../stores/session'
import { ApiError } from '../../../api/http'
import { sportCatalogApi as api } from './api'
import Page from './AdminSportCatalogPage.vue'
import { positionCatalogApi } from '../sport-position-catalog/api'
import { scaleApi } from '../sport-level-scales/api'
vi.mock('../sport-level-scales/api', async (original) => ({
  ...(await original<typeof import('../sport-level-scales/api')>()),
  scaleApi: { list: vi.fn(), detail: vi.fn(), write: vi.fn() },
}))
vi.mock('../sport-position-catalog/api', async (original) => ({
  ...(await original<typeof import('../sport-position-catalog/api')>()),
  positionCatalogApi: { list: vi.fn(), write: vi.fn() },
}))
vi.mock('./api', async (original) => ({
  ...(await original<typeof import('./api')>()),
  sportCatalogApi: { list: vi.fn(), write: vi.fn() },
}))
const entry = { id: '8', code: 'SYNTH', name: '合成项目', enabled: false, version: 1 }
const result = { items: [entry], page: 1, size: 20, total: 1 }
const wrappers: VueWrapper[] = []
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(api.list).mockResolvedValue(structuredClone(result))
  vi.mocked(api.write).mockResolvedValue({ ...entry })
  vi.mocked(positionCatalogApi.list).mockResolvedValue({ items: [], page: 1, size: 20, total: 0 })
  vi.mocked(scaleApi.list).mockResolvedValue({ items: [], page: 1, size: 20, total: 0 })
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
  const w = mount({ template: '<router-view />' }, { global: { plugins: [pinia, router] } })
  wrappers.push(w)
  await flushPromises()
  return { w, session }
}
const button = (w: VueWrapper, name: string) => w.findAll('button').find((b) => b.text() === name)!
async function fill(w: VueWrapper) {
  await w.get('#catalog-code').setValue('SYNTH')
  await w.get('#catalog-name').setValue('合成项目')
  await w.get('#catalog-reason').setValue('核对')
  await w.get('#catalog-confirm').setValue(true)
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
  await w.get('#catalog-name').setValue('修改')
  await save(w)
  expect(api.write).not.toHaveBeenCalled()
  await w.get('#catalog-confirm').setValue(true)
  await save(w)
  expect(api.write).toHaveBeenCalledExactlyOnceWith({
    kind: 'create',
    code: 'SYNTH',
    name: '修改',
    reason: '核对',
  })
})
it('rename keeps immutable code and read version, state requires its own action', async () => {
  const { w } = await setup()
  await w.get('[aria-label="改名 SYNTH"]').trigger('click')
  expect(w.get('#catalog-code').attributes('readonly')).toBeDefined()
  await w.get('#catalog-name').setValue('改名')
  await w.get('#catalog-reason').setValue('核对')
  await w.get('#catalog-confirm').setValue(true)
  await save(w)
  expect(api.write).toHaveBeenCalledWith({
    kind: 'name',
    sport: entry,
    name: '改名',
    reason: '核对',
  })
  await w.get('[aria-label="启用 SYNTH"]').trigger('click')
  await w.get('#catalog-reason').setValue('启用核对')
  await w.get('#catalog-confirm').setValue(true)
  await save(w)
  expect(api.write).toHaveBeenLastCalledWith({
    kind: 'state',
    sport: entry,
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
    expect(w.get('#catalog-confirm').element).toHaveProperty('checked', false)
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
  await w.get('#catalog-search').setValue('新的搜索')
  await w.get('.catalog-search').trigger('submit')
  await w.get('.catalog-search').trigger('submit')
  expect(api.list).toHaveBeenCalledTimes(1)
  await button(w, '确认放弃并重新读取').trigger('click')
  await flushPromises()
  expect(api.list).toHaveBeenLastCalledWith(1, '新的搜索')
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
  expect(w.text()).not.toContain('合成项目')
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
it('opens positions only from a read project and rereads the parent after return', async () => {
  const { w } = await setup()
  await w.get('[aria-label="管理位置 SYNTH"]').trigger('click')
  await flushPromises()
  expect(positionCatalogApi.list).toHaveBeenCalledExactlyOnceWith('8', 1, '')
  expect(w.text()).toContain('所属项目：合成项目（SYNTH）')
  expect(w.find('#catalog-code').exists()).toBe(false)
  await button(w, '返回项目词典').trigger('click')
  await flushPromises()
  expect(api.list).toHaveBeenCalledTimes(2)
  expect(w.find('#position-code').exists()).toBe(false)
})
it('project input and permission loss cannot leave a position form active', async () => {
  const { w, session } = await setup()
  await fill(w)
  expect(w.get('[aria-label="管理位置 SYNTH"]').attributes('disabled')).toBeDefined()
  await button(w, '放弃编辑').trigger('click')
  await w.get('[aria-label="管理位置 SYNTH"]').trigger('click')
  await flushPromises()
  session.user = { ...session.user!, roles: ['USER'] }
  await flushPromises()
  expect(w.find('#position-code').exists()).toBe(false)
  expect(w.text()).not.toContain('所属项目')
})
it('opens level scales from a read parent and refreshes on return', async () => {
  const { w } = await setup()
  await w.get('[aria-label="水平量表 SYNTH"]').trigger('click')
  await flushPromises()
  expect(scaleApi.list).toHaveBeenCalledExactlyOnceWith('8', 1, '')
  expect(w.find('#scale-code').exists()).toBe(true)
  await button(w, '返回项目词典').trigger('click')
  await flushPromises()
  expect(api.list).toHaveBeenCalledTimes(2)
  expect(w.find('#scale-code').exists()).toBe(false)
})
it('dirty project and revoked role prevent level scale editing', async () => {
  const { w, session } = await setup()
  await fill(w)
  expect(w.get('[aria-label="水平量表 SYNTH"]').attributes('disabled')).toBeDefined()
  await button(w, '放弃编辑').trigger('click')
  await w.get('[aria-label="水平量表 SYNTH"]').trigger('click')
  await flushPromises()
  session.user = { ...session.user!, roles: ['USER'] }
  await flushPromises()
  expect(w.find('#scale-code').exists()).toBe(false)
  expect(w.text()).not.toContain('所属项目')
})

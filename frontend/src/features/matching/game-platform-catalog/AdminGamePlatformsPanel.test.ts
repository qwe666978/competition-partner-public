import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { useSessionStore } from '../../../stores/session'
import { ApiError } from '../../../api/http'
import { platformCatalogApi as api } from './api'
import Page from './AdminGamePlatformsPanel.vue'
vi.mock('../game-region-catalog/AdminGameRegionsPanel.vue', () => ({
  default: {
    props: ['game', 'platform'],
    emits: ['close'],
    template:
      '<section data-region-panel><p>{{ game.id }} {{ platform.id }} {{ platform.name }} {{ platform.enabled }}</p><button @click="$emit(\'close\')">返回平台词典</button></section>',
  },
}))
vi.mock('./api', async (original) => ({
  ...(await original<typeof import('./api')>()),
  platformCatalogApi: { list: vi.fn(), write: vi.fn() },
}))
const entry = { id: '8', gameId: '5', code: 'SYNTH', name: '合成游戏', enabled: false, version: 1 }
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
    props: { game: { id: '5', code: 'PARENT', name: '合成父游戏', enabled: false, version: 1 } },
    global: { plugins: [pinia, router] },
  })
  wrappers.push(w)
  await flushPromises()
  return { w, session }
}
const button = (w: VueWrapper, name: string) => w.findAll('button').find((b) => b.text() === name)!
async function fill(w: VueWrapper) {
  await w.get('#platform-code').setValue('SYNTH')
  await w.get('#platform-name').setValue('合成游戏')
  await w.get('#platform-reason').setValue('核对')
  await w.get('#platform-confirm').setValue(true)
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
  await w.get('#platform-name').setValue('修改')
  await save(w)
  expect(api.write).not.toHaveBeenCalled()
  await w.get('#platform-confirm').setValue(true)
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
  expect(w.get('#platform-code').attributes('readonly')).toBeDefined()
  await w.get('#platform-name').setValue('改名')
  await w.get('#platform-reason').setValue('核对')
  await w.get('#platform-confirm').setValue(true)
  await save(w)
  expect(api.write).toHaveBeenCalledWith('5', {
    kind: 'name',
    platform: entry,
    name: '改名',
    reason: '核对',
  })
  await w.get('[aria-label="启用 SYNTH"]').trigger('click')
  await w.get('#platform-reason').setValue('启用核对')
  await w.get('#platform-confirm').setValue(true)
  await save(w)
  expect(api.write).toHaveBeenLastCalledWith('5', {
    kind: 'state',
    platform: entry,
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
    expect(w.get('#platform-confirm').element).toHaveProperty('checked', false)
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
  await w.get('#platform-search').setValue('新的搜索')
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
it('leaving a dirty platform requires confirmation and does not save', async () => {
  const { w } = await setup()
  await fill(w)
  await button(w, '返回游戏词典').trigger('click')
  expect(w.emitted('close')).toBeUndefined()
  await button(w, '继续维护平台').trigger('click')
  expect(w.get('#platform-code').element).toHaveProperty('value', 'SYNTH')
  await button(w, '返回游戏词典').trigger('click')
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
    game: { id: '6', code: 'OTHER', name: '另一个合成游戏', enabled: true, version: 1 },
  })
  await flushPromises()
  finish(result)
  await flushPromises()
  expect(api.list).toHaveBeenLastCalledWith('6', 1, '')
  expect(w.text()).not.toContain('SYNTH')
  expect(w.text()).toContain('另一个合成游戏')
})
it('opens regions for the selected disabled platform and preserves the game context', async () => {
  const { w } = await setup()
  await w.get('[aria-label="管理区服 SYNTH"]').trigger('click')
  expect(w.get('[data-region-panel]').text()).toContain('5 8 合成游戏 false')
  expect(w.find('#platform-code').exists()).toBe(false)
  expect(button(w, '返回游戏词典')).toBeUndefined()
  expect(api.write).not.toHaveBeenCalled()
})
it('unsaved platform input blocks region navigation', async () => {
  const { w } = await setup()
  await fill(w)
  expect(w.get('[aria-label="管理区服 SYNTH"]').attributes('disabled')).toBeDefined()
  expect(w.find('[data-region-panel]').exists()).toBe(false)
})
it('return from regions rereads platforms instead of retaining stale parent state', async () => {
  const { w } = await setup()
  await w.get('[aria-label="管理区服 SYNTH"]').trigger('click')
  vi.mocked(api.list).mockResolvedValue({
    ...result,
    items: [{ ...entry, name: '服务器平台新名', version: 2 }],
  })
  await button(w, '返回平台词典').trigger('click')
  await flushPromises()
  expect(api.list).toHaveBeenCalledTimes(2)
  expect(w.text()).toContain('服务器平台新名')
  expect(w.find('[data-region-panel]').exists()).toBe(false)
  expect(w.emitted('close')).toBeUndefined()
})
it.each(['generation', 'role'])(
  'changing identity closes the nested region panel: %s',
  async (kind) => {
    const { w, session } = await setup()
    await w.get('[aria-label="管理区服 SYNTH"]').trigger('click')
    if (kind === 'generation') session.authGeneration++
    else session.user = { ...session.user!, roles: ['USER'] }
    await flushPromises()
    expect(w.find('[data-region-panel]').exists()).toBe(false)
    expect(api.write).not.toHaveBeenCalled()
  },
)

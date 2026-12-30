import { beforeEach, afterEach, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createRouter, createMemoryHistory } from 'vue-router'
import { mount, flushPromises, type VueWrapper } from '@vue/test-utils'
import { useSessionStore } from '../../../stores/session'
import { ApiError } from '../../../api/http'
import { platformSettingsApi as api, type Preference } from './api'
import Page from './GamePlatformsPage.vue'
vi.mock('./api', async (original) => ({
  ...(await original<typeof import('./api')>()),
  platformSettingsApi: { list: vi.fn(), read: vi.fn(), save: vi.fn(), catalog: vi.fn() },
}))
const game = { id: '1', code: 'SPORT', name: '合成游戏甲', enabled: true }
const p = (v = 0): Preference => ({
  version: v,
  mode: 'UNKNOWN',
  game,
  gameSelected: true,
  platforms: [],
})
const platform = { id: '11', code: 'ROLE', name: '合成平台', enabled: true }
const wrappers: VueWrapper[] = []
const button = (w: VueWrapper, name: string) => w.findAll('button').find((b) => b.text() === name)!
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(api.list).mockResolvedValue({ page: 1, size: 20, total: 1, items: [p()] })
  vi.mocked(api.read).mockResolvedValue(p())
  vi.mocked(api.catalog).mockResolvedValue({
    page: 1,
    size: 20,
    total: 1,
    items: [{ id: platform.id, code: platform.code, name: platform.name }],
  })
  vi.mocked(api.save).mockImplementation(async (_s, v, c) => ({
    ...p(v + 1),
    mode: c.mode,
    platforms: c.platformIds.map((id) => ({ ...platform, id })),
  }))
})
afterEach(() => {
  wrappers.splice(0).forEach((w) => w.unmount())
  vi.restoreAllMocks()
})
async function setup(guest = false) {
  const pinia = createPinia()
  setActivePinia(pinia)
  const session = useSessionStore()
  session.initialized = true
  if (!guest)
    session.user = {
      id: '1',
      email: 'test@example.invalid',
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
      { path: '/account/game-platforms', component: Page },
      { path: '/:pathMatch(.*)*', component: { template: '<p>其他页</p>' } },
    ],
  })
  await router.push('/account/game-platforms')
  const w = mount({ template: '<RouterView />' }, { global: { plugins: [pinia, router] } })
  wrappers.push(w)
  await flushPromises()
  return { w, session, router }
}
async function open(w: VueWrapper) {
  await button(w, '编辑平台 合成游戏甲').trigger('click')
  await flushPromises()
}
async function choose(w: VueWrapper) {
  await w.get('#platform-mode').setValue('NONE')
  await w.get('#platform-confirm').setValue(true)
}
async function submit(w: VueWrapper) {
  await w.get('[data-testid="platform-form"]').trigger('submit')
  await flushPromises()
}
it('guest fetches no private list or project and has no editor', async () => {
  const { w } = await setup(true)
  expect(api.list).not.toHaveBeenCalled()
  expect(api.read).not.toHaveBeenCalled()
  expect(w.text()).toContain('登录后继续')
  expect(w.find('form').exists()).toBe(false)
})
it('empty and loading list do not invent missing state', async () => {
  let finish!: (v: Awaited<ReturnType<typeof api.list>>) => void
  vi.mocked(api.list).mockReturnValue(
    new Promise((resolve) => {
      finish = resolve
    }),
  )
  const { w } = await setup()
  expect(w.text()).not.toContain('暂无可编辑游戏')
  expect(api.read).not.toHaveBeenCalled()
  finish({ page: 1, size: 20, total: 0, items: [] })
  await flushPromises()
  expect(w.text()).toContain('暂无可编辑游戏')
  expect(api.save).not.toHaveBeenCalled()
})
it('list failure is recoverable and never displays an editor', async () => {
  vi.mocked(api.list).mockRejectedValueOnce(new Error('断网'))
  const { w } = await setup()
  expect(w.text()).toContain('暂时无法读取资料')
  await button(w, '重新加载').trigger('click')
  await flushPromises()
  expect(w.text()).toContain(game.name)
})
it('form uses server state, explicit confirm and only its own version', async () => {
  const { w } = await setup()
  await open(w)
  expect(w.text()).toContain('已保存：未填写')
  await w.get('#platform-mode').setValue('NONE')
  expect(button(w, '保存平台意愿').attributes('disabled')).toBeDefined()
  await w.get('#platform-confirm').setValue(true)
  await submit(w)
  expect(api.save).toHaveBeenCalledExactlyOnceWith('1', 0, { mode: 'NONE', platformIds: [] })
  expect(w.text()).toContain('已保存：该游戏暂无愿意使用的平台')
  expect(button(w, '保存平台意愿').attributes('disabled')).toBeDefined()
})
it('selected requires one to five and catalog selections stay private', async () => {
  const { w } = await setup()
  await open(w)
  await w.get('#platform-mode').setValue('SELECTED')
  await w.get('#platform-confirm').setValue(true)
  expect(button(w, '保存平台意愿').attributes('disabled')).toBeDefined()
  await w.get('input[value="11"]').setValue(true)
  expect(w.get('#platform-confirm').element).toHaveProperty('checked', false)
  await w.get('#platform-confirm').setValue(true)
  await submit(w)
  expect(api.save).toHaveBeenLastCalledWith('1', 0, { mode: 'SELECTED', platformIds: ['11'] })
})
it('removed and disabled selections remain readable and can clear UNKNOWN', async () => {
  vi.mocked(api.read).mockResolvedValue({
    ...p(3),
    game: { ...game, enabled: false },
    gameSelected: false,
    mode: 'SELECTED',
    platforms: [{ ...platform, enabled: false }],
  })
  vi.mocked(api.catalog).mockRejectedValue(
    new ApiError(404, { code: 'NOT_FOUND', message: '不可选' }),
  )
  const { w } = await setup()
  await open(w)
  expect(w.text()).toContain('已从游戏意愿移除')
  expect(w.text()).toContain('已停用')
  await w.get('#platform-mode').setValue('NONE')
  await w.get('#platform-confirm').setValue(true)
  expect(button(w, '保存平台意愿').attributes('disabled')).toBeDefined()
  await w.get('#platform-mode').setValue('UNKNOWN')
  await w.get('#platform-confirm').setValue(true)
  await submit(w)
  expect(api.save).toHaveBeenCalledExactlyOnceWith('1', 3, { mode: 'UNKNOWN', platformIds: [] })
})
it.each([409, 429, 502, 0])(
  'blocks repeated save after uncertain/conflicting response %s',
  async (status) => {
    vi.mocked(api.save).mockRejectedValueOnce(
      new ApiError(status, { code: 'CONFLICT', message: '失败' }),
    )
    const { w } = await setup()
    await open(w)
    await choose(w)
    await submit(w)
    expect(button(w, '保存平台意愿').attributes('disabled')).toBeDefined()
    await submit(w)
    expect(api.save).toHaveBeenCalledTimes(1)
    await button(w, '重新读取平台意愿').trigger('click')
    expect(w.text()).toContain('重读将放弃')
    await button(w, '确认重读平台意愿').trigger('click')
    await flushPromises()
    expect(w.get('#platform-mode').element).toHaveProperty('value', 'UNKNOWN')
  },
)
it.each([401, 403, 404])('removes private form on denied save %s', async (status) => {
  vi.mocked(api.save).mockRejectedValue(new ApiError(status, { code: 'DENIED', message: '拒绝' }))
  const { w } = await setup()
  await open(w)
  await choose(w)
  await submit(w)
  expect(w.find('[data-testid="platform-form"]').exists()).toBe(false)
})
it('bad input preserves editable choice and needs fresh confirmation', async () => {
  vi.mocked(api.save).mockRejectedValueOnce(
    new ApiError(400, { code: 'INVALID', message: '不正确' }),
  )
  const { w } = await setup()
  await open(w)
  await choose(w)
  await submit(w)
  expect(w.get('#platform-mode').attributes('disabled')).toBeUndefined()
  expect(w.get('#platform-confirm').element).toHaveProperty('checked', false)
  expect(w.text()).toContain('已保留选择')
})
it('page switch and route leave ask before losing input', async () => {
  vi.mocked(api.list).mockResolvedValue({ page: 1, size: 20, total: 21, items: [p()] })
  const ask = vi.spyOn(window, 'confirm').mockReturnValue(false)
  const { w, router } = await setup()
  await open(w)
  await choose(w)
  await button(w, '下一页游戏').trigger('click')
  expect(api.list).toHaveBeenCalledTimes(1)
  await router.push('/account')
  expect(router.currentRoute.value.path).toBe('/account/game-platforms')
  expect(ask).toHaveBeenCalledTimes(2)
  ask.mockReturnValue(true)
  await button(w, '下一页游戏').trigger('click')
  await flushPromises()
  expect(api.list).toHaveBeenLastCalledWith(2)
  expect(w.find('[data-testid="platform-form"]').exists()).toBe(false)
})
it('session changes discard inputs and ignore delayed private saves', async () => {
  let finish!: (v: Preference) => void
  vi.mocked(api.save).mockReturnValueOnce(
    new Promise((resolve) => {
      finish = resolve
    }),
  )
  const { w, session } = await setup()
  await open(w)
  await choose(w)
  await w.get('[data-testid="platform-form"]').trigger('submit')
  session.user = null
  session.authGeneration++
  await flushPromises()
  finish({ ...p(1), mode: 'NONE' })
  await flushPromises()
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).not.toContain('已保存：该游戏暂无愿意使用的平台')
})
it('switching projects ignores old detail response', async () => {
  vi.mocked(api.list).mockResolvedValue({
    page: 1,
    size: 20,
    total: 2,
    items: [p(), { ...p(), game: { ...game, id: '2', name: '合成乙' } }],
  })
  let finish!: (v: Preference) => void
  vi.mocked(api.read)
    .mockReturnValueOnce(
      new Promise((resolve) => {
        finish = resolve
      }),
    )
    .mockResolvedValueOnce({ ...p(), game: { ...game, id: '2', name: '合成乙' } })
  const { w } = await setup()
  await open(w)
  await button(w, '编辑平台 合成乙').trigger('click')
  await flushPromises()
  finish({ ...p(1), mode: 'SELECTED', platforms: [platform] })
  await flushPromises()
  expect(w.text()).toContain('所属游戏：合成乙')
  expect(w.text()).not.toContain('已保存：指定平台')
})
it('catalog paging and searching preserve unsaved selections', async () => {
  vi.mocked(api.catalog)
    .mockResolvedValueOnce({ page: 1, size: 20, total: 21, items: [platform] })
    .mockResolvedValueOnce({ page: 2, size: 20, total: 21, items: [] })
    .mockResolvedValueOnce({ page: 1, size: 20, total: 0, items: [] })
  const { w } = await setup()
  await open(w)
  await w.get('#platform-mode').setValue('SELECTED')
  await w.get('input[value="11"]').setValue(true)
  await button(w, '下一页平台').trigger('click')
  await flushPromises()
  expect(w.get('[aria-label="本次已选平台"]').text()).toContain(platform.name)
  await w.get('#platform-search').setValue('不存在')
  await button(w, '查找平台').trigger('click')
  await flushPromises()
  expect(api.catalog).toHaveBeenLastCalledWith('1', 1, '不存在')
  expect(api.save).not.toHaveBeenCalled()
})

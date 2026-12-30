import { beforeEach, afterEach, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createRouter, createMemoryHistory } from 'vue-router'
import { mount, flushPromises, type VueWrapper } from '@vue/test-utils'
import { useSessionStore } from '../../../stores/session'
import { ApiError } from '../../../api/http'
import { gamePreferenceApi as api } from './api'
import Page from './PersonalGamePage.vue'
vi.mock('./api', () => ({
  gamePreferenceApi: {
    readIntent: vi.fn(),
    saveIntent: vi.fn(),
    catalog: vi.fn(),
  },
}))
const game = { id: '1', code: 'AA', name: '合成游戏', enabled: true }
const wrappers: VueWrapper[] = []
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(api.readIntent).mockResolvedValue({ version: 0, mode: 'UNKNOWN', games: [] })
  vi.mocked(api.catalog).mockResolvedValue({
    page: 1,
    size: 20,
    total: 1,
    items: [{ id: game.id, code: game.code, name: game.name }],
  })
  vi.mocked(api.saveIntent).mockImplementation(async (v, c) => ({
    version: v + 1,
    mode: c.mode,
    games: c.gameIds.map((id) => ({ ...game, id })),
  }))
})
afterEach(() => wrappers.splice(0).forEach((w) => w.unmount()))
async function setup(guest = false) {
  const pinia = createPinia()
  setActivePinia(pinia)
  const session = useSessionStore()
  session.initialized = true
  if (!guest)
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
      version: 0,
      emailVerified: false,
      roles: ['USER'],
    }
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/account/personal-game', component: Page },
      { path: '/:pathMatch(.*)*', component: { template: '<p>其他页</p>' } },
    ],
  })
  await router.push('/account/personal-game')
  const w = mount(Page, { global: { plugins: [pinia, router] } })
  wrappers.push(w)
  await flushPromises()
  return { w, session }
}
const button = (w: VueWrapper, name: string) => w.findAll('button').find((b) => b.text() === name)!
it('loading private intent is not shown as default or editable', async () => {
  let finish!: (v: { version: number; mode: 'UNKNOWN'; games: [] }) => void
  vi.mocked(api.readIntent).mockReturnValueOnce(
    new Promise((resolve) => {
      finish = resolve
    }),
  )
  const { w } = await setup()
  expect(w.find('[data-testid="game-intent-form"]').exists()).toBe(false)
  expect(w.text()).not.toContain('已保存：未填写')
  finish({ version: 0, mode: 'UNKNOWN', games: [] })
  await flushPromises()
  expect(w.find('[data-testid="game-intent-form"]').exists()).toBe(true)
})
it('catalog pages retain selections and search resets the page without saving', async () => {
  vi.mocked(api.catalog)
    .mockResolvedValueOnce({ page: 1, size: 20, total: 21, items: [game] })
    .mockResolvedValueOnce({
      page: 2,
      size: 20,
      total: 21,
      items: [{ id: '2', code: 'BB', name: '合成第二页' }],
    })
    .mockResolvedValueOnce({ page: 1, size: 20, total: 0, items: [] })
  const { w } = await setup()
  await w.get('#game-mode').setValue('SELECTED')
  await w.get('input[value="1"]').setValue(true)
  await button(w, '下一页游戏').trigger('click')
  await flushPromises()
  expect(api.catalog).toHaveBeenLastCalledWith(2, '')
  expect(w.get('ul[aria-label="本次已选游戏"]').text()).toContain('合成游戏')
  await w.get('#game-search').setValue('没有的游戏')
  await button(w, '查找游戏').trigger('click')
  await flushPromises()
  expect(api.catalog).toHaveBeenLastCalledWith(1, '没有的游戏')
  expect(api.saveIntent).not.toHaveBeenCalled()
})
async function submit(w: VueWrapper, panel = 'intent') {
  await w.get(`[data-testid="game-${panel}-form"]`).trigger('submit')
  await flushPromises()
}
async function chooseNone(w: VueWrapper) {
  await w.get('#game-mode').setValue('NONE')
  await w.get('#game-intent-confirm').setValue(true)
}
it('guest never fetches private intent, consent or catalog', async () => {
  const { w } = await setup(true)
  expect(api.readIntent).not.toHaveBeenCalled()
  expect(api.catalog).not.toHaveBeenCalled()
  expect(w.find('form').exists()).toBe(false)
})
it('default is not an explicit none, two independent confirmations, no automatic writes', async () => {
  const { w } = await setup()
  expect(w.get('#game-mode').element).toHaveProperty('value', 'UNKNOWN')
  await submit(w)
  expect(api.saveIntent).not.toHaveBeenCalled()
})
it('private selection needs confirmation and never saves consent', async () => {
  const { w } = await setup()
  await w.get('#game-mode').setValue('SELECTED')
  await w.get('input[value="1"]').setValue(true)
  await submit(w)
  expect(api.saveIntent).not.toHaveBeenCalled()
  await w.get('#game-intent-confirm').setValue(true)
  await submit(w)
  expect(api.saveIntent).toHaveBeenCalledExactlyOnceWith(0, { mode: 'SELECTED', gameIds: ['1'] })
  expect(w.text()).toContain('私人游戏意愿已保存')
})
it('editing after confirmation clears confirmation', async () => {
  const { w } = await setup()
  await chooseNone(w)
  await w.get('#game-mode').setValue('UNKNOWN')
  expect(w.get('#game-intent-confirm').element).toHaveProperty('checked', false)
  await submit(w)
  expect(api.saveIntent).not.toHaveBeenCalled()
})
it('disabled saved choices stay visible, cannot save selected but can explicitly clear', async () => {
  vi.mocked(api.readIntent).mockResolvedValue({
    version: 3,
    mode: 'SELECTED',
    games: [{ ...game, enabled: false }],
  })
  vi.mocked(api.catalog).mockResolvedValue({ items: [], page: 1, size: 20, total: 0 })
  const { w } = await setup()
  expect(w.text()).toContain('已停用')
  expect(button(w, '保存游戏意愿').attributes('disabled')).toBeDefined()
  await chooseNone(w)
  await submit(w)
  expect(api.saveIntent).toHaveBeenCalledExactlyOnceWith(3, { mode: 'NONE', gameIds: [] })
})
it('empty catalog never invents a choice, NONE can still be saved', async () => {
  vi.mocked(api.catalog).mockResolvedValue({ items: [], page: 1, size: 20, total: 0 })
  const { w } = await setup()
  await w.get('#game-mode').setValue('SELECTED')
  expect(w.text()).toContain('没有可选择的启用游戏')
  expect(w.text()).toContain('请联系本机管理员')
  expect(w.find('a[href="/admin/matching-games"]').exists()).toBe(false)
  await submit(w)
  expect(api.saveIntent).not.toHaveBeenCalled()
  await chooseNone(w)
  await submit(w)
  expect(api.saveIntent).toHaveBeenCalledOnce()
})
it('conflict retains draft and blocks writes until explicit confirmed reload', async () => {
  vi.mocked(api.saveIntent).mockRejectedValueOnce(
    new ApiError(409, { code: 'CHANGED', message: '版本变化' }),
  )
  const { w } = await setup()
  await chooseNone(w)
  await submit(w)
  expect(w.get('#game-mode').element).toHaveProperty('value', 'NONE')
  expect(w.text()).toContain('尚未保存')
  await submit(w)
  expect(api.saveIntent).toHaveBeenCalledOnce()
  await button(w, '读取游戏意愿').trigger('click')
  expect(w.text()).toContain('放弃本项')
  await button(w, '确认重读游戏意愿').trigger('click')
  await flushPromises()
  expect(w.get('#game-mode').element).toHaveProperty('value', 'UNKNOWN')
})
it.each([401, 403, 404])('read %i exposes no editable intent', async (status) => {
  vi.mocked(api.readIntent).mockRejectedValue(
    new ApiError(status, { code: 'DENIED', message: '不可读' }),
  )
  const { w } = await setup()
  expect(w.find('[data-testid="game-intent-form"]').exists()).toBe(false)
})
it('late save after logout cannot restore private data or success feedback', async () => {
  let finish!: (v: { version: number; mode: 'NONE'; games: [] }) => void
  vi.mocked(api.saveIntent).mockReturnValueOnce(
    new Promise((resolve) => {
      finish = resolve
    }),
  )
  const { w, session } = await setup()
  await chooseNone(w)
  await w.get('[data-testid="game-intent-form"]').trigger('submit')
  session.user = null
  await flushPromises()
  finish({ version: 1, mode: 'NONE', games: [] })
  await flushPromises()
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).not.toContain('私人游戏意愿已保存')
})
it.each([0, 429, 502])('uncertain or limited save blocks repeated writes %i', async (status) => {
  vi.mocked(api.saveIntent).mockRejectedValueOnce(
    new ApiError(status, { code: 'TEST', message: '合成失败' }),
  )
  const { w } = await setup()
  await chooseNone(w)
  await submit(w)
  await submit(w)
  expect(api.saveIntent).toHaveBeenCalledTimes(1)
  expect(button(w, '保存游戏意愿').attributes('disabled')).toBeDefined()
  expect(w.get('#game-intent-confirm').element).toHaveProperty('checked', false)
  await button(w, '读取游戏意愿').trigger('click')
  await button(w, '确认重读游戏意愿').trigger('click')
  await flushPromises()
  expect(w.get('#game-mode').element).toHaveProperty('value', 'UNKNOWN')
})
it('sixth choice is disabled but an existing choice can still be removed', async () => {
  vi.mocked(api.catalog).mockResolvedValue({
    page: 1,
    size: 20,
    total: 6,
    items: Array.from({ length: 6 }, (_, i) => ({
      id: String(i + 1),
      code: 'AA_' + i,
      name: '合成游戏' + i,
    })),
  })
  const { w } = await setup()
  await w.get('#game-mode').setValue('SELECTED')
  for (let i = 1; i <= 5; i++) await w.get(`input[value="${i}"]`).setValue(true)
  expect(w.get('input[value="6"]').attributes('disabled')).toBeDefined()
  await w.get('button[aria-label="移除合成游戏0"]').trigger('click')
  expect(w.get('input[value="6"]').attributes('disabled')).toBeUndefined()
})
it('a late read from a previous account cannot restore private selections or search', async () => {
  let finish!: (v: { version: number; mode: 'SELECTED'; games: (typeof game)[] }) => void
  vi.mocked(api.readIntent).mockReturnValueOnce(
    new Promise((r) => {
      finish = r
    }),
  )
  const { w, session } = await setup()
  session.user = { ...session.user!, id: '2' }
  session.authGeneration++
  await flushPromises()
  finish({ version: 7, mode: 'SELECTED', games: [game] })
  await flushPromises()
  expect(w.get('#game-mode').element).toHaveProperty('value', 'UNKNOWN')
  expect(w.text()).not.toContain('已保存：选择电竞游戏')
})
it('no matching grant is offered or sent when private choices change', async () => {
  const { w } = await setup()
  expect(w.find('#game-use').exists()).toBe(false)
  expect(w.text()).not.toContain('保存使用授权')
  await chooseNone(w)
  await submit(w)
  expect(api.saveIntent).toHaveBeenCalledExactlyOnceWith(0, { mode: 'NONE', gameIds: [] })
})

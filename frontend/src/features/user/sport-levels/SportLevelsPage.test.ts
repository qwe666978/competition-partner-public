import { beforeEach, afterEach, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createRouter, createMemoryHistory } from 'vue-router'
import { mount, flushPromises, type VueWrapper } from '@vue/test-utils'
import { useSessionStore } from '../../../stores/session'
import { ApiError } from '../../../api/http'
import { levelSettingsApi as api, type Preference } from './api'
import Page from './SportLevelsPage.vue'
vi.mock('./api', async (original) => ({
  ...(await original<typeof import('./api')>()),
  levelSettingsApi: { list: vi.fn(), read: vi.fn(), save: vi.fn(), available: vi.fn() },
}))
const sport = { id: '1', code: 'SPORT', name: '合成项目甲', enabled: true }
const p = (v = 0): Preference => ({
  version: v,
  mode: 'UNKNOWN',
  sport,
  sportSelected: true,
  selection: null,
})
const available = {
  sportId: '1',
  scale: {
    id: '10',
    code: 'SCALE_V1',
    name: '合成量表',
    levels: [
      { index: 0, code: 'LEVEL_0', name: '合成最低级' },
      { index: 1, code: 'LEVEL_1', name: '合成第二级' },
    ],
  },
}
const picked = (v = 1): Preference => ({
  ...p(v),
  mode: 'SELECTED',
  selection: {
    scaleId: '10',
    scaleCode: 'SCALE_V1',
    scaleName: '合成量表',
    scaleEnabled: true,
    level: available.scale.levels[0]!,
  },
})
const wrappers: VueWrapper[] = []
const button = (w: VueWrapper, name: string) => w.findAll('button').find((b) => b.text() === name)!
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(api.list).mockResolvedValue({ page: 1, size: 20, total: 1, items: [p()] })
  vi.mocked(api.read).mockResolvedValue(p())
  vi.mocked(api.available).mockResolvedValue(structuredClone(available))
  vi.mocked(api.save).mockImplementation(async (_s, v, c) => ({
    ...p(v + 1),
    mode: c.mode,
    selection:
      c.mode === 'UNKNOWN'
        ? null
        : {
            ...picked().selection!,
            scaleId: c.scaleId!,
            level: available.scale.levels[c.levelIndex!]!,
          },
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
      { path: '/account/sport-levels', component: Page },
      { path: '/:pathMatch(.*)*', component: { template: '<p>其他页</p>' } },
    ],
  })
  await router.push('/account/sport-levels')
  const w = mount({ template: '<RouterView />' }, { global: { plugins: [pinia, router] } })
  wrappers.push(w)
  await flushPromises()
  return { w, session, router }
}
async function open(w: VueWrapper) {
  await button(w, '填写水平 合成项目甲').trigger('click')
  await flushPromises()
}
async function choose(w: VueWrapper) {
  await w.get('#level-mode').setValue('SELECTED')
  await w.get('#level-scale').setValue('10')
  await w.get('#level-index').setValue('0')
  await w.get('#level-confirm').setValue(true)
}
async function submit(w: VueWrapper) {
  await w.get('[data-testid="level-form"]').trigger('submit')
  await flushPromises()
}
it('guest makes no private calls and empty list invents no sport', async () => {
  const { w } = await setup(true)
  expect(api.list).not.toHaveBeenCalled()
  expect(api.read).not.toHaveBeenCalled()
  expect(w.find('form').exists()).toBe(false)
})
it('only opens a read project; requires explicit scale, grade and confirmation including index zero', async () => {
  const { w } = await setup()
  expect(api.read).not.toHaveBeenCalled()
  await open(w)
  await w.get('#level-mode').setValue('SELECTED')
  expect(w.get('#level-scale').element).toHaveProperty('value', '')
  expect(w.get('#level-index').element).toHaveProperty('value', '')
  expect(api.save).not.toHaveBeenCalled()
  await w.get('#level-scale').setValue('10')
  await w.get('#level-index').setValue('0')
  await submit(w)
  expect(api.save).not.toHaveBeenCalled()
  await w.get('#level-confirm').setValue(true)
  await submit(w)
  expect(api.save).toHaveBeenCalledExactlyOnceWith('1', 0, {
    mode: 'SELECTED',
    scaleId: '10',
    levelIndex: 0,
  })
  expect(w.get('[aria-label="已保存自评水平"]').text()).toContain('合成最低级')
})
it('editing cancels confirmation and clearing uses explicit unknown nulls', async () => {
  const { w } = await setup()
  await open(w)
  await choose(w)
  await w.get('#level-index').setValue('1')
  expect(w.get('#level-confirm').element).toHaveProperty('checked', false)
  await w.get('#level-confirm').setValue(true)
  await submit(w)
  await w.get('#level-mode').setValue('UNKNOWN')
  await w.get('#level-confirm').setValue(true)
  await submit(w)
  expect(api.save).toHaveBeenLastCalledWith('1', 1, {
    mode: 'UNKNOWN',
    scaleId: null,
    levelIndex: null,
  })
})
it('retained stopped or removed project is readable and can clear without querying available scale', async () => {
  const old = { ...picked(), sportSelected: false, sport: { ...sport, enabled: false } }
  vi.mocked(api.read).mockResolvedValue(old)
  const { w } = await setup()
  await open(w)
  expect(api.available).not.toHaveBeenCalled()
  expect(w.text()).toContain('已从运动意愿移除')
  await w.get('#level-mode').setValue('UNKNOWN')
  await w.get('#level-confirm').setValue(true)
  await submit(w)
  expect(api.save).toHaveBeenCalledWith('1', 1, {
    mode: 'UNKNOWN',
    scaleId: null,
    levelIndex: null,
  })
})
it('new enabled scale never replaces saved selection implicitly', async () => {
  vi.mocked(api.read).mockResolvedValue({
    ...picked(),
    selection: { ...picked().selection!, scaleEnabled: false },
  })
  vi.mocked(api.available).mockResolvedValue({
    ...available,
    scale: { ...available.scale, id: '11', code: 'SCALE_V2' },
  })
  const { w } = await setup()
  await open(w)
  expect(w.get('[aria-label="已保存自评水平"]').text()).toContain('SCALE_V1')
  expect(w.get('#level-scale').element).toHaveProperty('value', '')
  expect(button(w, '保存自评水平').attributes('disabled')).toBeDefined()
  await w.get('#level-scale').setValue('11')
  expect(w.get('#level-index').element).toHaveProperty('value', '')
  expect(api.save).not.toHaveBeenCalled()
})
it('no active scale is distinct from read failure, both prevent selected save while allowing explicit clear', async () => {
  vi.mocked(api.read).mockResolvedValue(picked())
  vi.mocked(api.available).mockResolvedValue({ sportId: '1', scale: null })
  const { w } = await setup()
  await open(w)
  expect(w.text()).toContain('当前没有启用量表')
  vi.mocked(api.available).mockRejectedValue(
    new ApiError(500, { code: 'TEST', message: '读取量表失败' }),
  )
  await button(w, '重新读取可选量表').trigger('click')
  await flushPromises()
  expect(w.text()).not.toContain('当前没有启用量表')
  expect(w.text()).toContain('读取量表失败')
  await w.get('#level-mode').setValue('UNKNOWN')
  await w.get('#level-confirm').setValue(true)
  await submit(w)
  expect(api.save).toHaveBeenCalledTimes(1)
})
it.each([0, 409, 429, 500])(
  'uncertain or conflicting save is not resent and reread does not recover receipt %s',
  async (status) => {
    vi.mocked(api.save).mockRejectedValue(
      new ApiError(status, { code: 'TEST', message: '合成失败' }),
    )
    const { w } = await setup()
    await open(w)
    await choose(w)
    await submit(w)
    await submit(w)
    expect(api.save).toHaveBeenCalledTimes(1)
    await button(w, '重新读取自评水平').trigger('click')
    expect(w.text()).toContain('重读将放弃')
    await button(w, '确认重读自评水平').trigger('click')
    await flushPromises()
    expect(w.get('#level-mode').element).toHaveProperty('value', 'UNKNOWN')
    expect(w.text()).not.toContain('本项设置已保存')
  },
)
it.each([401, 403])('permission loss hides list and editor %s', async (status) => {
  vi.mocked(api.save).mockRejectedValue(
    new ApiError(status, { code: 'TEST', message: '权限已变化' }),
  )
  const { w } = await setup()
  await open(w)
  await choose(w)
  await submit(w)
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).not.toContain('合成最低级')
  expect(w.find('tbody').exists()).toBe(false)
})
it('available endpoint permission loss also hides previously read private values', async () => {
  vi.mocked(api.read).mockResolvedValue(picked())
  vi.mocked(api.available).mockRejectedValue(
    new ApiError(401, { code: 'TEST', message: '会话失效' }),
  )
  const { w } = await setup()
  await open(w)
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).not.toContain('合成最低级')
})
it('failed private read is not rendered as empty choice', async () => {
  vi.mocked(api.read).mockRejectedValue(new ApiError(500, { code: 'TEST', message: '读取失败' }))
  const { w } = await setup()
  await open(w)
  expect(w.find('form').exists()).toBe(false)
  expect(api.available).not.toHaveBeenCalled()
})
it('empty own list and pagination do not create preferences', async () => {
  vi.mocked(api.list).mockResolvedValue({ items: [], page: 1, size: 20, total: 0 })
  const { w } = await setup()
  expect(w.text()).toContain('暂无可编辑项目')
  expect(api.save).not.toHaveBeenCalled()
})
it('late available response after identity changes is discarded', async () => {
  let finish!: (v: typeof available) => void
  vi.mocked(api.available).mockImplementation(
    () =>
      new Promise((r) => {
        finish = r
      }),
  )
  const { w, session } = await setup()
  await open(w)
  session.user = null
  session.authGeneration++
  await flushPromises()
  finish(available)
  await flushPromises()
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).not.toContain('合成量表')
})
it('switching projects while dirty requires explicit discard confirmation', async () => {
  vi.mocked(api.list).mockResolvedValue({
    items: [p(), { ...p(), sport: { ...sport, id: '2', name: '合成项目乙' } }],
    page: 1,
    size: 20,
    total: 2,
  })
  const { w } = await setup()
  await open(w)
  await choose(w)
  vi.spyOn(globalThis.window, 'confirm').mockReturnValue(false)
  await button(w, '填写水平 合成项目乙').trigger('click')
  expect(api.read).toHaveBeenCalledTimes(1)
})
it('busy save blocks duplicate submission and route leave', async () => {
  let finish!: (v: Preference) => void
  vi.mocked(api.save).mockImplementation(
    () =>
      new Promise((r) => {
        finish = r
      }),
  )
  const { w, router } = await setup()
  await open(w)
  await choose(w)
  await w.get('[data-testid="level-form"]').trigger('submit')
  await w.get('[data-testid="level-form"]').trigger('submit')
  await router.push('/other')
  expect(router.currentRoute.value.path).toBe('/account/sport-levels')
  expect(api.save).toHaveBeenCalledTimes(1)
  finish(picked())
  await flushPromises()
})
it('dirty route leave can be cancelled and tab navigation remains available', async () => {
  const { w, router } = await setup()
  await open(w)
  await choose(w)
  vi.spyOn(globalThis.window, 'confirm').mockReturnValue(false)
  await router.push('/other')
  expect(router.currentRoute.value.path).toBe('/account/sport-levels')
  expect(w.find('a[href="/account/personal-sport"]').exists()).toBe(true)
})

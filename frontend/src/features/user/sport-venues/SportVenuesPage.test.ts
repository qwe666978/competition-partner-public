import { beforeEach, afterEach, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createRouter, createMemoryHistory } from 'vue-router'
import { mount, flushPromises, type VueWrapper } from '@vue/test-utils'
import { useSessionStore } from '../../../stores/session'
import { ApiError } from '../../../api/http'
import { venueSettingsApi as api, type Preference } from './api'
import Page from './SportVenuesPage.vue'
vi.mock('./api', async (original) => ({
  ...(await original<typeof import('./api')>()),
  venueSettingsApi: {
    list: vi.fn(),
    read: vi.fn(),
    save: vi.fn(),
    catalog: vi.fn(),
    cities: vi.fn(),
  },
}))
const city = { id: '1', regionName: '合成地区', cityName: '合成城市甲', enabled: true }
const p = (v = 0): Preference => ({
  version: v,
  mode: 'UNKNOWN',
  city,
  venues: [],
})
const venue = { id: '11', code: 'ROLE', name: '合成场地', enabled: true }
const wrappers: VueWrapper[] = []
const button = (w: VueWrapper, name: string) => w.findAll('button').find((b) => b.text() === name)!
it('new city comes from enabled dictionary and read does not save', async () => {
  vi.mocked(api.cities).mockResolvedValue({
    page: 1,
    size: 20,
    total: 1,
    items: [{ id: '1', regionName: '合成地区', cityName: '合成城市甲' }],
  })
  vi.mocked(api.list).mockResolvedValue({ page: 1, size: 20, total: 0, items: [] })
  const { w } = await setup()
  await button(w, '填写场地 合成城市甲').trigger('click')
  await flushPromises()
  expect(api.read).toHaveBeenCalledExactlyOnceWith('1')
  expect(api.save).not.toHaveBeenCalled()
  expect(w.get('#venue-mode').element).toHaveProperty('value', 'UNKNOWN')
})
it('city search and paging do not adopt or change saved preferences', async () => {
  vi.mocked(api.cities).mockImplementation(async (n) => ({
    page: n,
    size: 20,
    total: 21,
    items: [],
  }))
  const { w } = await setup()
  await button(w, '下一页城市').trigger('click')
  await flushPromises()
  expect(api.cities).toHaveBeenLastCalledWith(2, '')
  await w.get('#venue-city-search').setValue('合成')
  await button(w, '查找城市').trigger('click')
  await flushPromises()
  expect(api.cities).toHaveBeenLastCalledWith(1, '合成')
  expect(api.save).not.toHaveBeenCalled()
})
it('city query failure is not displayed as empty city dictionary', async () => {
  vi.mocked(api.cities).mockRejectedValue(
    new ApiError(500, { code: 'SYNTH', message: '城市读取失败' }),
  )
  const { w } = await setup()
  expect(w.text()).toContain('城市读取失败')
  expect(w.text()).not.toContain('没有匹配的启用城市')
  expect(api.save).not.toHaveBeenCalled()
})
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(api.cities).mockResolvedValue({ page: 1, size: 20, total: 0, items: [] })
  vi.mocked(api.list).mockResolvedValue({ page: 1, size: 20, total: 1, items: [p()] })
  vi.mocked(api.read).mockResolvedValue(p())
  vi.mocked(api.catalog).mockResolvedValue({
    page: 1,
    size: 20,
    total: 1,
    items: [{ id: venue.id, code: venue.code, name: venue.name }],
  })
  vi.mocked(api.save).mockImplementation(async (_s, v, c) => ({
    ...p(v + 1),
    mode: c.mode,
    venues: c.venueIds.map((id) => ({ ...venue, id })),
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
      { path: '/account/sport-venues', component: Page },
      { path: '/:pathMatch(.*)*', component: { template: '<p>其他页</p>' } },
    ],
  })
  await router.push('/account/sport-venues')
  const w = mount({ template: '<RouterView />' }, { global: { plugins: [pinia, router] } })
  wrappers.push(w)
  await flushPromises()
  return { w, session, router }
}
async function open(w: VueWrapper) {
  await button(w, '编辑场地 合成城市甲').trigger('click')
  await flushPromises()
}
async function choose(w: VueWrapper) {
  await w.get('#venue-mode').setValue('NONE')
  await w.get('#venue-confirm').setValue(true)
}
async function submit(w: VueWrapper) {
  await w.get('[data-testid="venue-form"]').trigger('submit')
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
  expect(w.text()).not.toContain('尚未保存城市场地意愿')
  expect(api.read).not.toHaveBeenCalled()
  finish({ page: 1, size: 20, total: 0, items: [] })
  await flushPromises()
  expect(w.text()).toContain('尚未保存城市场地意愿')
  expect(api.save).not.toHaveBeenCalled()
})
it('list failure is recoverable and never displays an editor', async () => {
  vi.mocked(api.list).mockRejectedValueOnce(new Error('断网'))
  const { w } = await setup()
  expect(w.text()).toContain('暂时无法读取资料')
  await button(w, '重新加载').trigger('click')
  await flushPromises()
  expect(w.text()).toContain(city.cityName)
})
it('form uses server state, explicit confirm and only its own version', async () => {
  const { w } = await setup()
  await open(w)
  expect(w.text()).toContain('已保存：未填写')
  await w.get('#venue-mode').setValue('NONE')
  expect(button(w, '保存场地意愿').attributes('disabled')).toBeDefined()
  await w.get('#venue-confirm').setValue(true)
  await submit(w)
  expect(api.save).toHaveBeenCalledExactlyOnceWith('1', 0, { mode: 'NONE', venueIds: [] })
  expect(w.text()).toContain('已保存：该城市暂无可达场地')
  expect(button(w, '保存场地意愿').attributes('disabled')).toBeDefined()
})
it('selected requires one to five and catalog selections stay private', async () => {
  const { w } = await setup()
  await open(w)
  await w.get('#venue-mode').setValue('SELECTED')
  await w.get('#venue-confirm').setValue(true)
  expect(button(w, '保存场地意愿').attributes('disabled')).toBeDefined()
  await w.get('input[value="11"]').setValue(true)
  expect(w.get('#venue-confirm').element).toHaveProperty('checked', false)
  await w.get('#venue-confirm').setValue(true)
  await submit(w)
  expect(api.save).toHaveBeenLastCalledWith('1', 0, { mode: 'SELECTED', venueIds: ['11'] })
})
it('removed and disabled selections remain readable and can clear UNKNOWN', async () => {
  vi.mocked(api.read).mockResolvedValue({
    ...p(3),
    city: { ...city, enabled: false },
    mode: 'SELECTED',
    venues: [{ ...venue, enabled: false }],
  })
  vi.mocked(api.catalog).mockRejectedValue(
    new ApiError(404, { code: 'NOT_FOUND', message: '不可选' }),
  )
  const { w } = await setup()
  await open(w)
  expect(w.text()).toContain('已停用')
  expect(w.text()).toContain('已停用')
  await w.get('#venue-mode').setValue('NONE')
  await w.get('#venue-confirm').setValue(true)
  expect(button(w, '保存场地意愿').attributes('disabled')).toBeDefined()
  await w.get('#venue-mode').setValue('UNKNOWN')
  await w.get('#venue-confirm').setValue(true)
  await submit(w)
  expect(api.save).toHaveBeenCalledExactlyOnceWith('1', 3, { mode: 'UNKNOWN', venueIds: [] })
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
    expect(button(w, '保存场地意愿').attributes('disabled')).toBeDefined()
    await submit(w)
    expect(api.save).toHaveBeenCalledTimes(1)
    await button(w, '重新读取场地意愿').trigger('click')
    expect(w.text()).toContain('重读将放弃')
    await button(w, '确认重读场地意愿').trigger('click')
    await flushPromises()
    expect(w.get('#venue-mode').element).toHaveProperty('value', 'UNKNOWN')
  },
)
it.each([401, 403, 404])('removes private form on denied save %s', async (status) => {
  vi.mocked(api.save).mockRejectedValue(new ApiError(status, { code: 'DENIED', message: '拒绝' }))
  const { w } = await setup()
  await open(w)
  await choose(w)
  await submit(w)
  expect(w.find('[data-testid="venue-form"]').exists()).toBe(false)
})
it('bad input preserves editable choice and needs fresh confirmation', async () => {
  vi.mocked(api.save).mockRejectedValueOnce(
    new ApiError(400, { code: 'INVALID', message: '不正确' }),
  )
  const { w } = await setup()
  await open(w)
  await choose(w)
  await submit(w)
  expect(w.get('#venue-mode').attributes('disabled')).toBeUndefined()
  expect(w.get('#venue-confirm').element).toHaveProperty('checked', false)
  expect(w.text()).toContain('已保留选择')
})
it('page switch and route leave ask before losing input', async () => {
  vi.mocked(api.list).mockResolvedValue({ page: 1, size: 20, total: 21, items: [p()] })
  const ask = vi.spyOn(window, 'confirm').mockReturnValue(false)
  const { w, router } = await setup()
  await open(w)
  await choose(w)
  await button(w, '下一页已存城市').trigger('click')
  expect(api.list).toHaveBeenCalledTimes(1)
  await router.push('/account')
  expect(router.currentRoute.value.path).toBe('/account/sport-venues')
  expect(ask).toHaveBeenCalledTimes(2)
  ask.mockReturnValue(true)
  await button(w, '下一页已存城市').trigger('click')
  await flushPromises()
  expect(api.list).toHaveBeenLastCalledWith(2)
  expect(w.find('[data-testid="venue-form"]').exists()).toBe(false)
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
  await w.get('[data-testid="venue-form"]').trigger('submit')
  session.user = null
  session.authGeneration++
  await flushPromises()
  finish({ ...p(1), mode: 'NONE' })
  await flushPromises()
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).not.toContain('已保存：该城市暂无可达场地')
})
it('switching projects ignores old detail response', async () => {
  vi.mocked(api.list).mockResolvedValue({
    page: 1,
    size: 20,
    total: 2,
    items: [p(), { ...p(), city: { ...city, id: '2', cityName: '合成乙' } }],
  })
  let finish!: (v: Preference) => void
  vi.mocked(api.read)
    .mockReturnValueOnce(
      new Promise((resolve) => {
        finish = resolve
      }),
    )
    .mockResolvedValueOnce({ ...p(), city: { ...city, id: '2', cityName: '合成乙' } })
  const { w } = await setup()
  await open(w)
  await button(w, '编辑场地 合成乙').trigger('click')
  await flushPromises()
  finish({ ...p(1), mode: 'SELECTED', venues: [venue] })
  await flushPromises()
  expect(w.text()).toContain('所属城市：合成乙')
  expect(w.text()).not.toContain('已保存：指定场地')
})
it('catalog paging and searching preserve unsaved selections', async () => {
  vi.mocked(api.catalog)
    .mockResolvedValueOnce({ page: 1, size: 20, total: 21, items: [venue] })
    .mockResolvedValueOnce({ page: 2, size: 20, total: 21, items: [] })
    .mockResolvedValueOnce({ page: 1, size: 20, total: 0, items: [] })
  const { w } = await setup()
  await open(w)
  await w.get('#venue-mode').setValue('SELECTED')
  await w.get('input[value="11"]').setValue(true)
  await button(w, '下一页场地').trigger('click')
  await flushPromises()
  expect(w.get('[aria-label="本次已选场地"]').text()).toContain(venue.name)
  await w.get('#venue-search').setValue('不存在')
  await button(w, '查找场地').trigger('click')
  await flushPromises()
  expect(api.catalog).toHaveBeenLastCalledWith('1', 1, '不存在')
  expect(api.save).not.toHaveBeenCalled()
})

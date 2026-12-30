import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { useSessionStore } from '../../../stores/session'
import { ApiError } from '../../../api/http'
import { venueCatalogApi as api } from './api'
import Page from './AdminSportVenuesPage.vue'
import { venueCityApi as cities } from './cities'
vi.mock('./cities', () => ({ venueCityApi: { list: vi.fn() } }))
const city = { id: '5', regionName: '合成区域', cityName: '合成城市', enabled: false, version: 1 }
const cityResult = { items: [city], page: 1, size: 20, total: 1 }
vi.mock('./api', async (original) => ({
  ...(await original<typeof import('./api')>()),
  venueCatalogApi: { list: vi.fn(), write: vi.fn() },
}))
const entry = { id: '8', cityId: '5', code: 'SYNTH', name: '合成城市', enabled: false, version: 1 }
const result = { items: [entry], page: 1, size: 20, total: 1 }
const wrappers: VueWrapper[] = []
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(cities.list).mockResolvedValue(structuredClone(cityResult))
  vi.mocked(api.list).mockResolvedValue(structuredClone(result))
  vi.mocked(api.write).mockResolvedValue({ ...entry })
})
afterEach(() => {
  wrappers.splice(0).forEach((w) => w.unmount())
  vi.restoreAllMocks()
})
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
  const w = mount(
    { template: '<router-view />' },
    {
      global: { plugins: [pinia, router] },
    },
  )
  wrappers.push(w)
  await flushPromises()
  return { w, session, router }
}
const button = (w: VueWrapper, text: string) => w.findAll('button').find((b) => b.text() === text)!
async function enter(w: VueWrapper) {
  await button(w, '管理场地').trigger('click')
  await flushPromises()
}
it.each([null, 'USER', 'MODERATOR'])('只有ADMIN可读取城市和场地，当前%s', async (role) => {
  const { w } = await setup(role)
  expect(cities.list).not.toHaveBeenCalled()
  expect(api.list).not.toHaveBeenCalled()
  expect(w.find('form').exists()).toBe(false)
})
it('只可从已读城市进入场地，不自动选城或造数据', async () => {
  const { w } = await setup()
  expect(cities.list).toHaveBeenCalledExactlyOnceWith(1, '')
  expect(api.list).not.toHaveBeenCalled()
  await enter(w)
  expect(api.list).toHaveBeenCalledExactlyOnceWith('5', 1, '')
  expect(w.text()).toContain('合成城市')
  expect(api.write).not.toHaveBeenCalled()
})
it('城市为空有人工维护说明，没有场地表单', async () => {
  vi.mocked(cities.list).mockResolvedValue({ items: [], page: 1, size: 20, total: 0 })
  const { w } = await setup()
  expect(w.text()).toContain('正式城市词典须由管理员维护')
  expect(w.find('#venue-code').exists()).toBe(false)
})
it('城市失败不能伪装为空', async () => {
  vi.mocked(cities.list).mockRejectedValue(
    new ApiError(500, { code: 'SYNTH', message: '无法读取城市' }),
  )
  const { w } = await setup()
  expect(w.text()).toContain('无法读取城市')
  expect(w.text()).not.toContain('没有匹配的城市')
  expect(api.list).not.toHaveBeenCalled()
})
it('城市选择有20项分页且搜索重置页码', async () => {
  vi.mocked(cities.list).mockImplementation(async (p) => ({
    items: [city],
    page: p,
    size: 20,
    total: 21,
  }))
  const { w } = await setup()
  await button(w, '下一页城市').trigger('click')
  await flushPromises()
  expect(cities.list).toHaveBeenLastCalledWith(2, '')
  await w.get('#venue-city-search').setValue('合成')
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(cities.list).toHaveBeenLastCalledWith(1, '合成')
})
it('旧城市读取响应不越过身份变化', async () => {
  let finish!: (v: typeof cityResult) => void
  vi.mocked(cities.list).mockImplementationOnce(() => new Promise((r) => (finish = r)))
  const { w, session } = await setup()
  session.user = null
  await flushPromises()
  finish(cityResult)
  await flushPromises()
  expect(w.text()).not.toContain('合成城市')
  expect(w.find('table').exists()).toBe(false)
})
it('未存场地离开路由需要确认', async () => {
  const { w, router } = await setup()
  await enter(w)
  await w.get('#venue-code').setValue('UNSAVED')
  vi.spyOn(window, 'confirm').mockReturnValue(false)
  await router.push('/account')
  expect(window.confirm).toHaveBeenCalledOnce()
  expect(router.currentRoute.value.path).toBe('/')
  expect(w.get('#venue-code').element).toHaveProperty('value', 'UNSAVED')
  expect(api.write).not.toHaveBeenCalled()
})
it('权限撤销后父城市和场地都清空', async () => {
  const { w, session } = await setup()
  await enter(w)
  session.user = { ...session.user!, roles: ['USER'] }
  await flushPromises()
  expect(w.find('table').exists()).toBe(false)
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).not.toContain('合成城市')
})

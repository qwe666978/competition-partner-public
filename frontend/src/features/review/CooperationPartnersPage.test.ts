import { beforeEach, afterEach, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import { mount, flushPromises, type VueWrapper } from '@vue/test-utils'
import { useSessionStore } from '../../stores/session'
import { ApiError } from '../../api/http'
import { partnersApi, type PartnerPage } from './partners-api'
import Page from './CooperationPartnersPage.vue'
vi.mock('./partners-api', () => ({ partnersApi: { list: vi.fn() } }))
const wrappers: VueWrapper[] = []
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(partnersApi.list).mockResolvedValue({
    items: [{ userId: '2' }],
    total: 1,
    page: 1,
    size: 20,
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
      nickname: '合成用户',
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
      { path: '/partners/:id', component: Page },
      { path: '/:pathMatch(.*)*', component: { template: '<p>test</p>' } },
    ],
  })
  await router.push('/partners/11')
  const w = mount({ template: '<RouterView />' }, { global: { plugins: [pinia, router] } })
  wrappers.push(w)
  await flushPromises()
  return { w, router, session }
}
const button = (w: VueWrapper, name: string) => w.findAll('button').find((b) => b.text() === name)!
it('shows only ids and a precise window link, never a scoring form', async () => {
  const { w } = await setup()
  expect(w.text()).toContain('合作对象 #2')
  expect(w.text()).toContain('不代表能评分')
  expect(w.find('a[href="/account/teams/11/cooperation-windows/2"]').exists()).toBe(true)
  expect(w.find('form').exists()).toBe(false)
})
it('shows explicit empty state', async () => {
  vi.mocked(partnersApi.list).mockResolvedValue({ items: [], total: 0, page: 1, size: 20 })
  const { w } = await setup()
  expect(w.text()).toContain('当前页没有可展示')
  expect(button(w, '下一页').element).toHaveProperty('disabled', true)
})
it('paginates through URL and restores a previous page', async () => {
  vi.mocked(partnersApi.list).mockImplementation(async (_team, page = 1) => ({
    items: Array.from({ length: page === 1 ? 20 : 1 }, (_, i) => ({
      userId: String(2 + (page - 1) * 20 + i),
    })),
    total: 21,
    page,
    size: 20,
  }))
  const { w, router } = await setup()
  await button(w, '下一页').trigger('click')
  await flushPromises()
  expect(router.currentRoute.value.query.page).toBe('2')
  expect(partnersApi.list).toHaveBeenLastCalledWith('11', 2)
  expect(w.text()).toContain('合作对象 #22')
  await router.push('/partners/11')
  await flushPromises()
  expect(w.text()).toContain('合作对象 #2')
})
it('failed reread hides old objects and can recover', async () => {
  const { w } = await setup()
  vi.mocked(partnersApi.list).mockRejectedValueOnce(
    new ApiError(500, { code: 'TEST', message: '读取失败' }),
  )
  await button(w, '重新读取合作对象').trigger('click')
  await flushPromises()
  expect(w.text()).not.toContain('合作对象 #2')
  await button(w, '重新加载').trigger('click')
  await flushPromises()
  expect(w.text()).toContain('合作对象 #2')
})
it('guest does not request a private list', async () => {
  const { w } = await setup(false)
  expect(w.text()).toContain('登录后继续')
  expect(partnersApi.list).not.toHaveBeenCalled()
})
it('other member denial has no target links', async () => {
  vi.mocked(partnersApi.list).mockRejectedValue(
    new ApiError(404, { code: 'TEST', message: '未找到可访问记录' }),
  )
  const { w } = await setup()
  expect(w.text()).toContain('未找到可访问的资料')
  expect(w.find('a[href*="cooperation-windows"]').exists()).toBe(false)
})
it('rejects unknown query before making a request', async () => {
  const { router } = await setup()
  vi.mocked(partnersApi.list).mockClear()
  await router.push('/partners/11?actor=2')
  await flushPromises()
  expect(partnersApi.list).not.toHaveBeenCalled()
})
it('ignores a late private response after logout', async () => {
  let resolve!: (v: PartnerPage) => void
  vi.mocked(partnersApi.list).mockReturnValue(
    new Promise((r) => {
      resolve = r
    }),
  )
  const { w, session } = await setup()
  session.user = null
  await flushPromises()
  resolve({ items: [{ userId: '99' }], total: 1, page: 1, size: 20 })
  await flushPromises()
  expect(w.text()).not.toContain('合作对象 #99')
})

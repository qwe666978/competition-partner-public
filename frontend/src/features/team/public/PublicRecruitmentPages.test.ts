import { categoryCatalogApi } from './categoryCatalogApi'
vi.mock('./categoryCatalogApi', () => ({ categoryCatalogApi: { list: vi.fn() } }))
import { beforeEach, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import { flushPromises, mount } from '@vue/test-utils'
import { ApiError } from '../../../api/http'
import { useSessionStore } from '../../../stores/session'
import List from './PublicRecruitmentListPage.vue'
import Detail from './PublicRecruitmentDetailPage.vue'
import { publicRecruitmentApi } from './api'
import { skillCatalogApi } from './skillCatalogApi'
vi.mock('./skillCatalogApi', () => ({ skillCatalogApi: { list: vi.fn() } }))
import { detail, item } from './testFixtures'
import type { PublicRecruitmentDetail, PublicRecruitmentPage } from './types'
vi.mock('./api', () => ({ publicRecruitmentApi: { list: vi.fn(), detail: vi.fn() } }))
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(categoryCatalogApi.list).mockResolvedValue([])
  vi.mocked(skillCatalogApi.list).mockResolvedValue([])
  vi.mocked(publicRecruitmentApi.list).mockImplementation(async (_scope, page) => ({
    items: [structuredClone(item)],
    page,
    size: 20,
    total: 41,
  }))
  vi.mocked(publicRecruitmentApi.detail).mockResolvedValue(structuredClone(detail))
})
async function setup(path = '/competitions/21/teams') {
  const pinia = createPinia()
  setActivePinia(pinia)
  const session = useSessionStore()
  session.initialized = true
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/competitions/:id/teams', component: List },
      { path: '/teams/:id', component: Detail },
      { path: '/:pathMatch(.*)*', component: { template: '<p>其他页面</p>' } },
    ],
  })
  await router.push(path)
  await router.isReady()
  const w = mount({ template: '<RouterView />' }, { global: { plugins: [pinia, router] } })
  await flushPromises()
  return { w, router, session }
}
type Wrapper = Awaited<ReturnType<typeof setup>>['w']
const button = (w: Wrapper, text: string) => w.findAll('button').find((b) => b.text() === text)!
const failure = (status: number) =>
  new ApiError(status, { code: 'NOT_AVAILABLE', message: '读取失败' })
function deferred<T>() {
  let resolve!: (value: T) => void, reject!: (reason: unknown) => void
  const promise = new Promise<T>((ok, fail) => {
    resolve = ok
    reject = fail
  })
  return { promise, resolve, reject }
}
it('guests browse scoped recruitment with only a search form and no fake join action', async () => {
  const { w, session } = await setup()
  expect(session.user).toBeNull()
  expect(publicRecruitmentApi.list).toHaveBeenCalledWith('21', 1)
  expect(w.get('.public-recruitment-title').attributes('href')).toBe('/teams/11')
  expect(w.text()).toContain('站内有效成员 1/3 人（含队长）')
  expect(w.text()).toContain('不是官方报名人数')
  expect(w.text()).toContain('申请须经队长批准')
  expect(w.find('form[aria-label="招募搜索条件"]').exists()).toBe(true)
  expect(publicRecruitmentApi.detail).not.toHaveBeenCalled()
  w.unmount()
})
it('empty results explain current visibility without inventing a missing team', async () => {
  vi.mocked(publicRecruitmentApi.list).mockResolvedValue({ items: [], page: 1, size: 20, total: 0 })
  const { w } = await setup()
  expect(w.text()).toContain('当前暂无可浏览招募')
  expect(w.find('.public-recruitment-list').exists()).toBe(false)
  expect(button(w, '下一页').attributes('disabled')).toBeDefined()
  w.unmount()
})
it('pagination persists in URL, supports browser back and follows server totals', async () => {
  const { w, router } = await setup()
  expect(button(w, '上一页').attributes('disabled')).toBeDefined()
  await button(w, '下一页').trigger('click')
  await flushPromises()
  expect(router.currentRoute.value.query.page).toBe('2')
  expect(publicRecruitmentApi.list).toHaveBeenLastCalledWith('21', 2)
  expect(w.text()).toContain('第2页 · 共41条')
  await button(w, '下一页').trigger('click')
  await flushPromises()
  expect(button(w, '下一页').attributes('disabled')).toBeDefined()
  router.back()
  await flushPromises()
  expect(router.currentRoute.value.query.page).toBe('2')
  expect(w.text()).toContain('第2页')
  w.unmount()
})
it('deep link page is restored and an empty later page offers a first-page link', async () => {
  vi.mocked(publicRecruitmentApi.list).mockResolvedValue({
    items: [],
    page: 3,
    size: 20,
    total: 21,
  })
  const { w } = await setup('/competitions/21/teams?page=3')
  expect(publicRecruitmentApi.list).toHaveBeenCalledWith('21', 3)
  expect(w.text()).toContain('这一页暂无招募')
  expect(
    w
      .findAll('a')
      .some((a) => a.text() === '返回第一页' && a.attributes('href') === '/competitions/21/teams'),
  ).toBe(true)
  w.unmount()
})
it.each(['0', '-1', 'x', '', '1&page=2', '2147483648'])(
  'invalid page %s makes no API request',
  async (page) => {
    const { w } = await setup(`/competitions/21/teams?page=${page}`)
    expect(w.text()).toContain('页码不正确')
    expect(publicRecruitmentApi.list).not.toHaveBeenCalled()
    expect(w.find('.public-recruitment-list').exists()).toBe(false)
    w.unmount()
  },
)
it('list refresh hides stale rows on failure and recovers only from a new read', async () => {
  const { w } = await setup()
  vi.mocked(publicRecruitmentApi.list).mockRejectedValueOnce(new Error('offline'))
  await button(w, '刷新招募列表').trigger('click')
  await flushPromises()
  expect(w.text()).not.toContain(item.name)
  expect(w.find('.public-recruitment-pagination').exists()).toBe(false)
  await button(w, '重新加载').trigger('click')
  await flushPromises()
  expect(w.text()).toContain(item.name)
  w.unmount()
})
it('a late list from another scope cannot replace the current scope', async () => {
  const old = deferred<PublicRecruitmentPage>()
  vi.mocked(publicRecruitmentApi.list)
    .mockReturnValueOnce(old.promise)
    .mockResolvedValueOnce({
      items: [{ ...item, id: '12', scopeId: '22', name: '另一赛事招募' }],
      page: 1,
      size: 20,
      total: 1,
    })
  const { w, router } = await setup()
  expect(w.find('.el-skeleton').exists()).toBe(true)
  await router.push('/competitions/22/teams')
  await flushPromises()
  old.resolve({ items: [item], page: 1, size: 20, total: 1 })
  await flushPromises()
  expect(w.text()).toContain('另一赛事招募')
  expect(w.text()).not.toContain(item.name)
  w.unmount()
})
it('a late earlier page does not overwrite a directly selected next page', async () => {
  const old = deferred<PublicRecruitmentPage>()
  vi.mocked(publicRecruitmentApi.list).mockReturnValueOnce(old.promise)
  const { w, router } = await setup()
  await router.push('/competitions/21/teams?page=2')
  await flushPromises()
  old.resolve({ items: [{ ...item, name: '旧页内容' }], page: 1, size: 20, total: 1 })
  await flushPromises()
  expect(w.text()).toContain('第2页')
  expect(w.text()).not.toContain('旧页内容')
  w.unmount()
})
it('guests see approved positions and the source link, not operator identities', async () => {
  const { w } = await setup('/teams/11')
  expect(publicRecruitmentApi.detail).toHaveBeenCalledWith('11')
  expect(publicRecruitmentApi.list).not.toHaveBeenCalled()
  expect(w.text()).toContain('开发协作 · 目标 1 人 · 含队长主岗位')
  expect(w.text()).toContain('未填写技能标签')
  expect(w.text()).toContain('Java · 要求等级 3/5 · 重要度 2/10 · 岗位硬要求')
  expect(w.text()).toContain('不代表主办方资格确认')
  expect(w.findAll('a').some((a) => a.attributes('href') === '/competitions/21')).toBe(true)
  expect(w.find('form').exists()).toBe(false)
  w.unmount()
})
it('public text is escaped and unknown cooperation modes have a fixed fallback', async () => {
  vi.mocked(publicRecruitmentApi.detail).mockResolvedValue({
    ...detail,
    team: {
      ...item,
      name: '<img src=x>',
      goal: '<script>secret</script>',
      cityText: '<svg onload=x>',
      cooperationMode: 'constructor',
    },
    positions: [{ ...detail.positions[0]!, requirementsText: '<iframe src=x>' }],
  })
  const { w } = await setup('/teams/11')
  expect(w.text()).toContain('<img src=x>')
  expect(w.text()).toContain('<script>secret</script>')
  expect(w.text()).toContain('方式待核对')
  expect(w.find('img,script,svg,iframe').exists()).toBe(false)
  w.unmount()
})
it('list titles and goals are rendered as text', async () => {
  vi.mocked(publicRecruitmentApi.list).mockResolvedValue({
    items: [{ ...item, name: '<img src=x>', goal: '<iframe src=x>' }],
    page: 1,
    size: 20,
    total: 1,
  })
  const { w } = await setup()
  expect(w.text()).toContain('<img src=x>')
  expect(w.find('img,iframe').exists()).toBe(false)
  w.unmount()
})
it('unavailable detail gives a generic summary without exposing a server reason', async () => {
  vi.mocked(publicRecruitmentApi.detail).mockRejectedValue(failure(404))
  const { w } = await setup('/teams/11')
  expect(w.text()).toContain('该招募当前不可浏览')
  expect(w.find('.public-recruitment-content').exists()).toBe(false)
  expect(w.text()).not.toContain('读取失败')
  w.unmount()
})
it('refresh after closure removes all old content and source links', async () => {
  const { w } = await setup('/teams/11')
  vi.mocked(publicRecruitmentApi.detail).mockRejectedValueOnce(failure(404))
  await button(w, '重新读取招募').trigger('click')
  await flushPromises()
  expect(w.text()).not.toContain(item.name)
  expect(w.text()).not.toContain('开发协作')
  expect(w.findAll('a').some((a) => a.attributes('href') === '/competitions/21')).toBe(false)
  await button(w, '重新查看招募').trigger('click')
  await flushPromises()
  expect(w.text()).toContain(item.name)
  w.unmount()
})
it('failed detail refresh hides the old payload and permits retry', async () => {
  const { w } = await setup('/teams/11')
  vi.mocked(publicRecruitmentApi.detail).mockRejectedValueOnce(failure(500))
  await button(w, '重新读取招募').trigger('click')
  await flushPromises()
  expect(w.text()).not.toContain(item.name)
  await button(w, '重新加载').trigger('click')
  await flushPromises()
  expect(w.text()).toContain(item.name)
  w.unmount()
})
it.each([401, 403])('detail status %s never retains old content', async (status) => {
  const { w } = await setup('/teams/11')
  vi.mocked(publicRecruitmentApi.detail).mockRejectedValueOnce(failure(status))
  await button(w, '重新读取招募').trigger('click')
  await flushPromises()
  expect(w.text()).not.toContain(item.name)
  expect(w.find('.public-recruitment-content').exists()).toBe(false)
  w.unmount()
})
it('detail loading hides old content before a response arrives', async () => {
  const { w } = await setup('/teams/11')
  const pending = deferred<PublicRecruitmentDetail>()
  vi.mocked(publicRecruitmentApi.detail).mockReturnValueOnce(pending.promise)
  await button(w, '重新读取招募').trigger('click')
  await flushPromises()
  expect(w.find('.el-skeleton').exists()).toBe(true)
  expect(w.text()).not.toContain(item.name)
  expect(button(w, '重新读取招募').attributes('disabled')).toBeDefined()
  pending.resolve(detail)
  await flushPromises()
  w.unmount()
})
it('a late detail error cannot hide a different team', async () => {
  const old = deferred<PublicRecruitmentDetail>()
  vi.mocked(publicRecruitmentApi.detail)
    .mockReturnValueOnce(old.promise)
    .mockResolvedValueOnce({ ...detail, team: { ...item, id: '12', name: '另一队伍' } })
  const { w, router } = await setup('/teams/11')
  await router.push('/teams/12')
  await flushPromises()
  old.reject(failure(404))
  await flushPromises()
  expect(w.text()).toContain('另一队伍')
  expect(w.text()).not.toContain('该招募当前不可浏览')
  w.unmount()
})
it('session generation change discards a late public response', async () => {
  const old = deferred<PublicRecruitmentDetail>()
  vi.mocked(publicRecruitmentApi.detail)
    .mockReturnValueOnce(old.promise)
    .mockResolvedValueOnce({ ...detail, team: { ...item, name: '重新读取的内容' } })
  const { w, session } = await setup('/teams/11')
  session.authGeneration++
  await flushPromises()
  old.resolve(detail)
  await flushPromises()
  expect(w.text()).toContain('重新读取的内容')
  expect(w.text()).not.toContain(item.name)
  w.unmount()
})

it('restores applied filters from URL and does not search while editing', async () => {
  const { w } = await setup(
    '/competitions/21/teams?q=design&cooperationMode=ONLINE&sort=DEADLINE_ASC&page=2',
  )
  expect(w.get('#recruitment-query').element).toHaveProperty('value', 'design')
  expect(publicRecruitmentApi.list).toHaveBeenLastCalledWith('21', 2, {
    q: 'design',
    cooperationMode: 'ONLINE',
    sort: 'DEADLINE_ASC',
  })
  await w.get('#recruitment-query').setValue('changed')
  expect(publicRecruitmentApi.list).toHaveBeenCalledTimes(1)
  w.unmount()
})
it('submits trimmed filters at page one and preserves them on paging and back', async () => {
  const { w, router } = await setup('/competitions/21/teams?page=2')
  await w.get('#recruitment-query').setValue(' design ')
  await w.get('#recruitment-mode').setValue('OFFLINE')
  await w.get('#recruitment-sort').setValue('DEADLINE_ASC')
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(router.currentRoute.value.query).toEqual({
    q: 'design',
    cooperationMode: 'OFFLINE',
    sort: 'DEADLINE_ASC',
  })
  await button(w, '下一页').trigger('click')
  await flushPromises()
  expect(router.currentRoute.value.query.page).toBe('2')
  expect(publicRecruitmentApi.list).toHaveBeenLastCalledWith('21', 2, {
    q: 'design',
    cooperationMode: 'OFFLINE',
    sort: 'DEADLINE_ASC',
  })
  await button(w, '重置条件').trigger('click')
  await flushPromises()
  expect(router.currentRoute.value.query).toEqual({})
  router.back()
  await flushPromises()
  expect(w.get('#recruitment-query').element).toHaveProperty('value', 'design')
  w.unmount()
})
it.each([
  'q=a&q=b',
  'q=',
  'q=%20',
  'cooperationMode=unknown',
  'sort=name',
  'role=ADMIN',
  'q=%0Ahi',
])('invalid URL filters %s never reach API', async (query) => {
  const { w } = await setup('/competitions/21/teams?' + query)
  expect(w.text()).toContain('筛选参数不正确')
  expect(publicRecruitmentApi.list).not.toHaveBeenCalled()
  await button(w, '重置条件').trigger('click')
  await flushPromises()
  expect(publicRecruitmentApi.list).toHaveBeenCalledWith('21', 1)
  w.unmount()
})
it('validates long form keywords but accepts 100 Unicode code points', async () => {
  const { w } = await setup()
  await w.get('#recruitment-query').setValue('长'.repeat(101))
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(w.get('[role=alert]').text()).toContain('100')
  expect(publicRecruitmentApi.list).toHaveBeenCalledTimes(1)
  await w.get('#recruitment-query').setValue('😀'.repeat(100))
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(publicRecruitmentApi.list).toHaveBeenCalledTimes(2)
  w.unmount()
})
it('distinguishes filtered emptiness and keeps first page filter conditions', async () => {
  vi.mocked(publicRecruitmentApi.list).mockResolvedValue({ items: [], page: 3, size: 20, total: 0 })
  const { w } = await setup('/competitions/21/teams?q=missing&page=3')
  expect(w.text()).toContain('没有符合条件的招募')
  expect(
    w
      .findAll('a')
      .find((a) => a.text() === '返回第一页')!
      .attributes('href'),
  ).toBe('/competitions/21/teams?q=missing')
  w.unmount()
})
it('late results from an old filter cannot replace current rows', async () => {
  const old = deferred<PublicRecruitmentPage>()
  vi.mocked(publicRecruitmentApi.list)
    .mockReturnValueOnce(old.promise)
    .mockResolvedValueOnce({
      items: [{ ...item, name: '最新过滤结果' }],
      page: 1,
      size: 20,
      total: 1,
    })
  const { w, router } = await setup('/competitions/21/teams?q=old')
  await router.push('/competitions/21/teams?q=new')
  await flushPromises()
  old.resolve({ items: [{ ...item, name: '过期过滤结果' }], page: 1, size: 20, total: 1 })
  await flushPromises()
  expect(w.text()).toContain('最新过滤结果')
  expect(w.text()).not.toContain('过期过滤结果')
  w.unmount()
})
it('retry uses the applied URL instead of unsaved input', async () => {
  vi.mocked(publicRecruitmentApi.list).mockRejectedValueOnce(new Error('offline'))
  const { w } = await setup('/competitions/21/teams?q=applied')
  await w.get('#recruitment-query').setValue('unsaved')
  await button(w, '重新加载').trigger('click')
  await flushPromises()
  expect(publicRecruitmentApi.list).toHaveBeenLastCalledWith('21', 1, { q: 'applied' })
  w.unmount()
})
it('submitting unchanged filters explicitly refreshes once', async () => {
  const { w } = await setup('/competitions/21/teams?q=same')
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(publicRecruitmentApi.list).toHaveBeenCalledTimes(2)
  w.unmount()
})

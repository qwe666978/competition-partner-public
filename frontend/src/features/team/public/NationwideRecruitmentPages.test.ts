import { categoryCatalogApi } from './categoryCatalogApi'
vi.mock('./categoryCatalogApi', () => ({ categoryCatalogApi: { list: vi.fn() } }))
import { beforeEach, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import { flushPromises, mount } from '@vue/test-utils'
import { ApiError } from '../../../api/http'
import { useSessionStore } from '../../../stores/session'
import List from './PublicRecruitmentListPage.vue'
import { publicRecruitmentApi } from './api'
import { skillCatalogApi } from './skillCatalogApi'
vi.mock('./skillCatalogApi', () => ({ skillCatalogApi: { list: vi.fn() } }))
import { item } from './testFixtures'
import type { PublicRecruitmentPage } from './types'
vi.mock('./api', () => ({
  publicRecruitmentApi: { discover: vi.fn(), list: vi.fn(), detail: vi.fn() },
}))
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(categoryCatalogApi.list).mockResolvedValue([])
  vi.mocked(skillCatalogApi.list).mockResolvedValue([])
  vi.mocked(publicRecruitmentApi.discover).mockImplementation(async (page) => ({
    items: [structuredClone(item)],
    page,
    size: 20,
    total: 41,
  }))
  vi.mocked(publicRecruitmentApi.list).mockResolvedValue({
    items: [{ ...item, name: '另一赛事的合成招募' }],
    page: 1,
    size: 20,
    total: 1,
  })
})
async function setup(path = '/teams') {
  const pinia = createPinia()
  setActivePinia(pinia)
  const session = useSessionStore()
  session.initialized = true
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/teams', name: 'public-team-discovery', component: List },
      { path: '/competitions/:id/teams', component: List },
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
it.each(['/teams', '/competitions/21/teams'])(
  'category combines with other filters and survives paging/reset/history at %s',
  async (path) => {
    vi.mocked(categoryCatalogApi.list).mockResolvedValue([{ code: 'TECHNOLOGY', name: '科技创新' }])
    vi.mocked(publicRecruitmentApi.list).mockImplementation(async (_scope, page) => ({
      items: [structuredClone(item)],
      page,
      size: 20,
      total: 41,
    }))
    const filters = {
      categoryCode: 'TECHNOLOGY',
      skillId: '7',
      positionQ: 'DEV',
      vacancyOnly: 'true',
    }
    const { w, router } = await setup(
      path + '?categoryCode=TECHNOLOGY&skillId=7&positionQ=DEV&vacancyOnly=true&page=2',
    )
    const api = path === '/teams' ? publicRecruitmentApi.discover : publicRecruitmentApi.list
    expect(api).toHaveBeenLastCalledWith(...(path === '/teams' ? [2, filters] : ['21', 2, filters]))
    await w.get('#recruitment-category').setValue('')
    expect(router.currentRoute.value.query.categoryCode).toBe('TECHNOLOGY')
    expect(w.get('.recruitment-applied').text()).toContain('分类：TECHNOLOGY')
    await w.get('form').trigger('submit')
    await flushPromises()
    expect(router.currentRoute.value.query.categoryCode).toBeUndefined()
    await w.get('#recruitment-category').setValue('TECHNOLOGY')
    await w.get('form').trigger('submit')
    await flushPromises()
    await button(w, '下一页').trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.query).toEqual({ ...filters, page: '2' })
    await button(w, '重置条件').trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.query).toEqual({})
    router.back()
    await flushPromises()
    expect(w.get('#recruitment-category').element).toHaveProperty('value', 'TECHNOLOGY')
    w.unmount()
  },
)
it.each(['', 'arts', 'ARTS%20', 'A'.repeat(33), 'TECHNOLOGY&categoryCode=ARTS'])(
  'invalid category %s blocks list requests',
  async (value) => {
    const { w } = await setup('/teams?categoryCode=' + value)
    expect(w.text()).toContain('筛选参数不正确')
    expect(publicRecruitmentApi.discover).not.toHaveBeenCalled()
    w.unmount()
  },
)
it('category dictionary failure preserves applied code and does not block other reads', async () => {
  vi.mocked(categoryCatalogApi.list).mockRejectedValue(new Error('offline'))
  const { w } = await setup('/teams?categoryCode=TECHNOLOGY')
  expect(w.text()).toContain('分类字典暂不可用')
  expect(publicRecruitmentApi.discover).toHaveBeenLastCalledWith(1, { categoryCode: 'TECHNOLOGY' })
  expect(w.find('.public-recruitment-list').exists()).toBe(true)
  w.unmount()
})
it('category-only empty results keep unknown code and first-page link', async () => {
  vi.mocked(publicRecruitmentApi.discover).mockResolvedValue({
    items: [],
    page: 2,
    size: 20,
    total: 0,
  })
  const { w } = await setup('/teams?categoryCode=UNKNOWN_CODE&page=2')
  expect(w.text()).toContain('没有符合条件')
  expect(w.get('#recruitment-category').element).toHaveProperty('value', 'UNKNOWN_CODE')
  expect(
    w
      .findAll('a')
      .find((a) => a.text() === '返回第一页')
      ?.attributes('href'),
  ).toBe('/teams?categoryCode=UNKNOWN_CODE')
  w.unmount()
})
it.each(['/teams', '/competitions/21/teams'])(
  'vacancy draft, combination, paging, reset and history at %s',
  async (path) => {
    vi.mocked(publicRecruitmentApi.list).mockImplementation(async (_scope, page) => ({
      items: [structuredClone(item)],
      page,
      size: 20,
      total: 41,
    }))
    const { w, router } = await setup(path + '?vacancyOnly=true&positionQ=DEV&skillId=7&page=2')
    const api = path === '/teams' ? publicRecruitmentApi.discover : publicRecruitmentApi.list
    const filters = { vacancyOnly: 'true', positionQ: 'DEV', skillId: '7' }
    expect(api).toHaveBeenLastCalledWith(...(path === '/teams' ? [2, filters] : ['21', 2, filters]))
    expect(w.get('#recruitment-vacancy').element).toHaveProperty('checked', true)
    await w.get('#recruitment-vacancy').setValue(false)
    expect(router.currentRoute.value.query.vacancyOnly).toBe('true')
    expect(w.get('.recruitment-applied').text()).toContain('仅看有空缺岗位')
    await w.get('form').trigger('submit')
    await flushPromises()
    expect(router.currentRoute.value.query).toEqual({ positionQ: 'DEV', skillId: '7' })
    await w.get('#recruitment-vacancy').setValue(true)
    await w.get('form').trigger('submit')
    await flushPromises()
    await button(w, '下一页').trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.query).toEqual({ ...filters, page: '2' })
    await button(w, '重置条件').trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.query).toEqual({})
    router.back()
    await flushPromises()
    expect(w.get('#recruitment-vacancy').element).toHaveProperty('checked', true)
    w.unmount()
  },
)
it.each(['TRUE', '1', 'false%20', 'true&vacancyOnly=false', ''])(
  'invalid vacancy URL %s is rejected before reading lists',
  async (value) => {
    const { w } = await setup('/teams?vacancyOnly=' + value)
    expect(w.text()).toContain('筛选参数不正确')
    expect(publicRecruitmentApi.discover).not.toHaveBeenCalled()
    w.unmount()
  },
)
it('explicit false stays unchecked and default URLs remain compatible', async () => {
  const { w } = await setup('/teams?vacancyOnly=false')
  expect(w.get('#recruitment-vacancy').element).toHaveProperty('checked', false)
  expect(publicRecruitmentApi.discover).toHaveBeenLastCalledWith(1, { vacancyOnly: 'false' })
  expect(w.get('.recruitment-applied').text()).toContain('不限岗位空缺')
  w.unmount()
})
it('vacancy-only empty pages retain the first-page filter', async () => {
  vi.mocked(publicRecruitmentApi.discover).mockResolvedValue({
    items: [],
    page: 3,
    size: 20,
    total: 0,
  })
  const { w } = await setup('/teams?vacancyOnly=true&page=3')
  expect(w.text()).toContain('没有符合条件')
  expect(
    w
      .findAll('a')
      .find((a) => a.text() === '返回第一页')
      ?.attributes('href'),
  ).toBe('/teams?vacancyOnly=true')
  w.unmount()
})
it('retry uses applied vacancy rather than an unsubmitted draft', async () => {
  vi.mocked(publicRecruitmentApi.discover).mockRejectedValueOnce(new Error('offline'))
  const { w } = await setup('/teams?vacancyOnly=true')
  await w.get('#recruitment-vacancy').setValue(false)
  await button(w, '重新加载').trigger('click')
  await flushPromises()
  expect(publicRecruitmentApi.discover).toHaveBeenLastCalledWith(1, { vacancyOnly: 'true' })
  w.unmount()
})
it.each(['/teams', '/competitions/21/teams'])(
  'skill selection combines with position and survives paging/reset/back at %s',
  async (path) => {
    vi.mocked(skillCatalogApi.list).mockResolvedValue([
      { id: '7', name: 'Java', domain: 'TECHNOLOGY', code: 'JAVA' },
    ])
    const { w, router } = await setup(path + '?skillId=7&positionQ=DEV&page=2')
    expect(w.get('#recruitment-skill').element).toHaveProperty('value', '7')
    expect(w.get('.recruitment-applied').text()).toContain('编号 7')
    await w.get('#recruitment-skill').setValue('')
    expect(router.currentRoute.value.query.skillId).toBe('7')
    await w.get('#recruitment-skill').setValue('7')
    await w.get('form').trigger('submit')
    await flushPromises()
    expect(router.currentRoute.value.query).toEqual({ positionQ: 'DEV', skillId: '7' })
    await router.push(path + '?skillId=7&positionQ=DEV&page=2')
    await flushPromises()
    const api = path === '/teams' ? publicRecruitmentApi.discover : publicRecruitmentApi.list
    const args =
      path === '/teams'
        ? [2, { positionQ: 'DEV', skillId: '7' }]
        : ['21', 2, { positionQ: 'DEV', skillId: '7' }]
    expect(api).toHaveBeenLastCalledWith(...args)
    await button(w, '重置条件').trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.query).toEqual({})
    router.back()
    await flushPromises()
    expect(w.get('#recruitment-skill').element).toHaveProperty('value', '7')
    w.unmount()
  },
)
it.each(['0', '01', '-1', '1.2', '9223372036854775808', '7&skillId=8', ''])(
  'invalid skill ID %s never reaches a list request',
  async (id) => {
    const { w } = await setup('/teams?skillId=' + id)
    expect(w.text()).toContain('筛选参数不正确')
    expect(publicRecruitmentApi.discover).not.toHaveBeenCalled()
    w.unmount()
  },
)
it('unknown maximum bigint stays exact and skill-only emptiness preserves first-page conditions', async () => {
  vi.mocked(publicRecruitmentApi.discover).mockResolvedValue({
    items: [],
    page: 3,
    size: 20,
    total: 0,
  })
  const { w } = await setup('/teams?skillId=9223372036854775807&page=3')
  expect(publicRecruitmentApi.discover).toHaveBeenLastCalledWith(3, {
    skillId: '9223372036854775807',
  })
  expect(w.text()).toContain('没有符合条件')
  expect(
    w
      .findAll('a')
      .find((a) => a.text() === '返回第一页')
      ?.attributes('href'),
  ).toBe('/teams?skillId=9223372036854775807')
  w.unmount()
})
it('catalog failure does not stop list loading or erase the selected filter', async () => {
  vi.mocked(skillCatalogApi.list).mockRejectedValue(new Error('offline'))
  const { w } = await setup('/teams?skillId=7')
  expect(w.text()).toContain('技能字典暂不可用')
  expect(w.find('.public-recruitment-list').exists()).toBe(true)
  expect(publicRecruitmentApi.discover).toHaveBeenCalledWith(1, { skillId: '7' })
  w.unmount()
})
it('late older skill response cannot overwrite the current skill query', async () => {
  const old = deferred<PublicRecruitmentPage>()
  vi.mocked(publicRecruitmentApi.discover).mockReturnValueOnce(old.promise)
  const { w, router } = await setup('/teams?skillId=7')
  await router.push('/teams?skillId=8')
  await flushPromises()
  old.resolve({ items: [{ ...item, name: '过时技能结果' }], page: 1, size: 20, total: 1 })
  await flushPromises()
  expect(w.text()).not.toContain('过时技能结果')
  expect(w.get('.recruitment-applied').text()).toContain('编号 8')
  w.unmount()
})
it.each(['/teams', '/competitions/21/teams'])(
  'position search restores and applies with pagination at %s',
  async (path) => {
    const { w, router } = await setup(path + '?positionQ=design&page=2')
    const api = path === '/teams' ? publicRecruitmentApi.discover : publicRecruitmentApi.list
    expect(w.get('#recruitment-position').element).toHaveProperty('value', 'design')
    await w.get('#recruitment-position').setValue(' coding ')
    expect(w.get('.recruitment-applied').text()).toContain('design')
    expect(api).toHaveBeenCalledTimes(1)
    await w.get('form').trigger('submit')
    await flushPromises()
    expect(router.currentRoute.value.query).toEqual({ positionQ: 'coding' })
    await router.push(path + '?positionQ=coding&page=2')
    await flushPromises()
    const args =
      path === '/teams' ? [2, { positionQ: 'coding' }] : ['21', 2, { positionQ: 'coding' }]
    expect(api).toHaveBeenLastCalledWith(...args)
    await button(w, '重置条件').trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.fullPath).toBe(path)
    expect(w.get('#recruitment-position').element).toHaveProperty('value', '')
    router.back()
    await flushPromises()
    expect(w.get('#recruitment-position').element).toHaveProperty('value', 'coding')
    w.unmount()
  },
)
it.each([
  'positionQ=',
  'positionQ=a&positionQ=b',
  'positionQ=%0Ahi',
  'positionQ=' + 'x'.repeat(101),
])('invalid position query stays local: %s', async (query) => {
  const { w } = await setup('/teams?' + query)
  expect(w.text()).toContain('筛选参数不正确')
  expect(publicRecruitmentApi.discover).not.toHaveBeenCalled()
  w.unmount()
})
it('position-only empty result and first-page link preserve the applied position', async () => {
  vi.mocked(publicRecruitmentApi.discover).mockResolvedValue({
    items: [],
    page: 3,
    size: 20,
    total: 0,
  })
  const { w } = await setup('/teams?positionQ=missing&page=3')
  expect(w.text()).toContain('没有符合条件的招募')
  expect(
    w
      .findAll('a')
      .find((a) => a.text() === '返回第一页')
      ?.attributes('href'),
  ).toBe('/teams?positionQ=missing')
  w.unmount()
})
it('position validation uses Unicode code points and leaves applied conditions intact', async () => {
  const { w } = await setup('/teams?positionQ=old')
  await w.get('#recruitment-position').setValue('长'.repeat(101))
  await w.get('form').trigger('submit')
  expect(w.get('[role=alert]').text()).toContain('100')
  expect(publicRecruitmentApi.discover).toHaveBeenCalledTimes(1)
  await w.get('#recruitment-position').setValue('😀'.repeat(100))
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(publicRecruitmentApi.discover).toHaveBeenLastCalledWith(1, { positionQ: '😀'.repeat(100) })
  w.unmount()
})
it('retry uses applied position instead of unsaved position input', async () => {
  const { w } = await setup('/teams?positionQ=applied')
  await w.get('#recruitment-position').setValue('unsaved')
  vi.mocked(publicRecruitmentApi.discover).mockRejectedValueOnce(new Error('offline'))
  await button(w, '刷新招募列表').trigger('click')
  await flushPromises()
  expect(w.find('.public-recruitment-list').exists()).toBe(false)
  await button(w, '重新加载').trigger('click')
  await flushPromises()
  expect(publicRecruitmentApi.discover).toHaveBeenLastCalledWith(1, { positionQ: 'applied' })
  w.unmount()
})
it('late position search cannot overwrite a newer position result', async () => {
  const old = deferred<PublicRecruitmentPage>()
  vi.mocked(publicRecruitmentApi.discover).mockReturnValueOnce(old.promise)
  const { w, router } = await setup('/teams?positionQ=old')
  await router.push('/teams?positionQ=new')
  await flushPromises()
  old.resolve({ items: [{ ...item, name: '旧岗位迟到结果' }], page: 1, size: 20, total: 1 })
  await flushPromises()
  expect(w.text()).not.toContain('旧岗位迟到结果')
  expect(w.get('.recruitment-applied').text()).toContain('new')
  w.unmount()
})
const button = (w: Wrapper, text: string) => w.findAll('button').find((b) => b.text() === text)!
function deferred<T>() {
  let resolve!: (value: T) => void
  const promise = new Promise<T>((ok) => {
    resolve = ok
  })
  return { promise, resolve }
}
it('guests discover different scopes with explicit source links and no private detail fan-out', async () => {
  vi.mocked(publicRecruitmentApi.discover).mockResolvedValue({
    items: [item, { ...item, id: '12', scopeId: '22', name: '第二个合成赛事招募' }],
    page: 1,
    size: 20,
    total: 2,
  })
  const { w, session } = await setup()
  expect(session.user).toBeNull()
  expect(w.get('h1').text()).toBe('寻找队伍')
  expect(w.get('legend').text()).toBe('筛选全国招募')
  expect(publicRecruitmentApi.discover).toHaveBeenCalledWith(1)
  expect(publicRecruitmentApi.list).not.toHaveBeenCalled()
  expect(publicRecruitmentApi.detail).not.toHaveBeenCalled()
  expect(w.findAll('.public-recruitment-title').map((a) => a.attributes('href'))).toEqual([
    '/teams/11',
    '/teams/12',
  ])
  expect(w.get('a[aria-label="查看第二个合成赛事招募的关联赛事"]').attributes('href')).toBe(
    '/competitions/22',
  )
  expect(w.text()).toContain('含队长')
  expect(w.text()).toContain('不是官方报名人数')
  w.unmount()
})
it('restores a bookmark and distinguishes unsaved input from applied conditions', async () => {
  const { w } = await setup('/teams?q=design&cooperationMode=ONLINE&sort=DEADLINE_ASC&page=2')
  expect(publicRecruitmentApi.discover).toHaveBeenLastCalledWith(2, {
    q: 'design',
    cooperationMode: 'ONLINE',
    sort: 'DEADLINE_ASC',
  })
  expect(w.get('#recruitment-query').element).toHaveProperty('value', 'design')
  await w.get('#recruitment-query').setValue('unsaved')
  expect(w.get('.recruitment-applied').text()).toContain('design')
  expect(w.get('.recruitment-applied').text()).not.toContain('unsaved')
  expect(publicRecruitmentApi.discover).toHaveBeenCalledTimes(1)
  w.unmount()
})
it('applies at page one, preserves paging/back state, and resets to the nationwide root', async () => {
  const { w, router } = await setup('/teams?page=2')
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
  expect(publicRecruitmentApi.discover).toHaveBeenLastCalledWith(2, {
    q: 'design',
    cooperationMode: 'OFFLINE',
    sort: 'DEADLINE_ASC',
  })
  await button(w, '重置条件').trigger('click')
  await flushPromises()
  expect(router.currentRoute.value.fullPath).toBe('/teams')
  router.back()
  await flushPromises()
  expect(router.currentRoute.value.query.page).toBe('2')
  expect(w.get('#recruitment-mode').element).toHaveProperty('value', 'OFFLINE')
  w.unmount()
})
it.each([
  'q=a&q=b',
  'q=',
  'q=%20',
  'cooperationMode=unknown',
  'sort=name',
  'role=ADMIN',
  'scope=21',
  'q=%0Ahi',
])('invalid nationwide query %s is reset without sending it to the API', async (query) => {
  const { w } = await setup('/teams?' + query)
  expect(w.text()).toContain('筛选参数不正确')
  expect(publicRecruitmentApi.discover).not.toHaveBeenCalled()
  await button(w, '重置条件').trigger('click')
  await flushPromises()
  expect(publicRecruitmentApi.discover).toHaveBeenCalledWith(1)
  w.unmount()
})
it.each(['0', '-1', 'x', '', '1&page=2', '2147483648'])(
  'invalid nationwide page %s stays local',
  async (page) => {
    const { w } = await setup('/teams?page=' + page)
    expect(w.text()).toContain('页码不正确')
    expect(publicRecruitmentApi.discover).not.toHaveBeenCalled()
    expect(w.find('.public-recruitment-list').exists()).toBe(false)
    w.unmount()
  },
)
it.each([
  { path: '/teams', total: 0, page: 1, heading: '当前暂无可浏览招募', first: null },
  { path: '/teams?q=missing', total: 0, page: 1, heading: '没有符合条件的招募', first: null },
  {
    path: '/teams?q=design&page=3',
    total: 21,
    page: 3,
    heading: '这一页暂无招募',
    first: '/teams?q=design',
  },
])('explains empty nationwide results at $path', async ({ path, total, page, heading, first }) => {
  vi.mocked(publicRecruitmentApi.discover).mockResolvedValue({ items: [], page, size: 20, total })
  const { w } = await setup(path)
  expect(w.text()).toContain(heading)
  expect(button(w, '下一页').attributes('disabled')).toBeDefined()
  if (first)
    expect(
      w
        .findAll('a')
        .find((a) => a.text() === '返回第一页')
        ?.attributes('href'),
    ).toBe(first)
  if (!total && page === 1 && !path.includes('?'))
    expect(w.findAll('a').some((a) => a.text() === '浏览已审赛事')).toBe(true)
  w.unmount()
})
it('validates the Unicode keyword limit without changing applied results', async () => {
  const { w } = await setup()
  await w.get('#recruitment-query').setValue('长'.repeat(101))
  await w.get('form').trigger('submit')
  expect(w.get('[role=alert]').text()).toContain('100')
  expect(publicRecruitmentApi.discover).toHaveBeenCalledTimes(1)
  await w.get('#recruitment-query').setValue('😀'.repeat(100))
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(publicRecruitmentApi.discover).toHaveBeenCalledTimes(2)
  w.unmount()
})
it('loading disables actions and late results from the global route cannot overwrite a scoped list', async () => {
  const old = deferred<PublicRecruitmentPage>()
  vi.mocked(publicRecruitmentApi.discover).mockReturnValueOnce(old.promise)
  const { w, router } = await setup()
  expect(w.find('.el-skeleton').exists()).toBe(true)
  expect(w.get('fieldset').attributes('disabled')).toBeDefined()
  await router.push('/competitions/21/teams')
  await flushPromises()
  old.resolve({ items: [item], page: 1, size: 20, total: 1 })
  await flushPromises()
  expect(w.get('h1').text()).toBe('队伍招募')
  expect(w.text()).toContain('另一赛事的合成招募')
  expect(w.text()).not.toContain(item.name)
  expect(publicRecruitmentApi.list).toHaveBeenLastCalledWith('21', 1)
  w.unmount()
})
it('late scoped results cannot replace a nationwide route using the same component', async () => {
  const old = deferred<PublicRecruitmentPage>()
  vi.mocked(publicRecruitmentApi.list).mockReturnValueOnce(old.promise)
  const { w, router } = await setup('/competitions/21/teams')
  await router.push('/teams')
  await flushPromises()
  old.resolve({ items: [{ ...item, name: '过期的单赛事结果' }], page: 1, size: 20, total: 1 })
  await flushPromises()
  expect(w.get('h1').text()).toBe('寻找队伍')
  expect(w.text()).not.toContain('过期的单赛事结果')
  expect(publicRecruitmentApi.discover).toHaveBeenLastCalledWith(1)
  w.unmount()
})
it('a late earlier filter does not replace the latest nationwide result', async () => {
  const old = deferred<PublicRecruitmentPage>()
  vi.mocked(publicRecruitmentApi.discover).mockReturnValueOnce(old.promise)
  const { w, router } = await setup('/teams?q=old')
  await router.push('/teams?q=new')
  await flushPromises()
  old.resolve({ items: [{ ...item, name: '过期筛选' }], page: 1, size: 20, total: 1 })
  await flushPromises()
  expect(w.text()).not.toContain('过期筛选')
  expect(w.get('.recruitment-applied').text()).toContain('new')
  w.unmount()
})
it('refresh failure hides stale rows and retries only the applied URL', async () => {
  const { w } = await setup('/teams?q=applied&page=2')
  await w.get('#recruitment-query').setValue('unsaved')
  vi.mocked(publicRecruitmentApi.discover).mockRejectedValueOnce(new Error('offline'))
  await button(w, '刷新招募列表').trigger('click')
  await flushPromises()
  expect(w.text()).not.toContain(item.name)
  expect(w.find('.public-recruitment-pagination').exists()).toBe(false)
  await button(w, '重新加载').trigger('click')
  await flushPromises()
  expect(publicRecruitmentApi.discover).toHaveBeenLastCalledWith(2, { q: 'applied' })
  w.unmount()
})
it.each([403, 429, 500])('server %s hides rows and keeps controls usable', async (status) => {
  vi.mocked(publicRecruitmentApi.discover).mockRejectedValueOnce(
    new ApiError(status, {
      code: 'READ_FAILED',
      message: status === 429 ? '招募查询过于频繁，请稍后重试' : '读取失败',
    }),
  )
  const { w } = await setup()
  expect(w.find('.public-recruitment-list').exists()).toBe(false)
  expect(w.get('fieldset').attributes('disabled')).toBeUndefined()
  if (status === 429) expect(w.text()).toContain('查询过于频繁')
  if (status === 403) expect(w.text()).toContain('没有此页面的操作权限')
  w.unmount()
})
it('treats long HTML-like approved text as text in results and applied conditions', async () => {
  vi.mocked(publicRecruitmentApi.discover).mockResolvedValue({
    items: [
      {
        ...item,
        name: '<img src=x onerror=alert(1)>合成招募'.repeat(3),
        goal: '<script>合成文字</script>',
      },
    ],
    page: 1,
    size: 20,
    total: 1,
  })
  const { w } = await setup('/teams?q=%3Cimg%3E')
  expect(
    w.findAll(
      '.public-recruitment-list img,.public-recruitment-list script,.recruitment-applied img',
    ),
  ).toHaveLength(0)
  expect(w.text()).toContain('<script>合成文字</script>')
  w.unmount()
})

import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import { flushPromises, mount } from '@vue/test-utils'
import type { Component } from 'vue'
import { ApiError } from '../../../api/http'
import { useSessionStore } from '../../../stores/session'
import type { UserProfile } from '../../auth/types'
import { draftApi } from '../drafts/api'
import PublicCompetitionListPage from '../moderation/PublicCompetitionListPage.vue'
import FavoriteListPage from './FavoriteListPage.vue'
import FavoriteButton from './FavoriteButton.vue'
import { discoveryApi } from './api'
import { defaultFilters, filterQuery, readFilters, validateFilters } from './search'
import { boundValue, calendarValue, nextDays, preciseBound } from './deadlines'
import type { DiscoveryPage, FavoritePage, FavoriteState } from './types'

vi.mock('./api', () => ({
  discoveryApi: { list: vi.fn(), favoriteState: vi.fn(), setFavorite: vi.fn(), favorites: vi.fn() },
}))
vi.mock('../drafts/api', () => ({ draftApi: { categories: vi.fn() } }))
const profile: UserProfile = {
  id: '1',
  email: 'favorite-ui@example.test',
  nickname: '收藏界面测试',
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
const item = {
  id: '11',
  revisionId: '111',
  revisionNo: 1,
  title: '测试公开赛事',
  categoryCode: 'TECHNOLOGY',
  seriesName: '测试系列',
  organizer: '测试主办方',
  editionName: '2026测试届',
  scopeName: null,
  registrationOpensAt: null,
  registrationClosesAt: null,
  sourceVerifiedAt: '2026-11-05T00:00:00Z',
  entryMode: 'INDIVIDUAL',
  locationMode: 'ONLINE',
  locationText: null,
  registrationStatus: 'UNKNOWN',
}
const page: DiscoveryPage = {
  items: [item],
  page: 1,
  size: 20,
  total: 1,
  evaluatedAt: '2026-11-05T00:00:00Z',
}
const favorites: FavoritePage = {
  ...page,
  items: [{ id: '11', available: true, competition: item, favoritedAt: '2026-11-05T00:00:00Z' }],
}
function deferred<T>() {
  let resolve!: (value: T) => void
  const promise = new Promise<T>((done) => (resolve = done))
  return { promise, resolve }
}
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(draftApi.categories).mockResolvedValue([{ code: 'TECHNOLOGY', name: '科技创新' }])
  vi.mocked(discoveryApi.list).mockResolvedValue(structuredClone(page))
  vi.mocked(discoveryApi.favorites).mockResolvedValue(structuredClone(favorites))
  vi.mocked(discoveryApi.favoriteState).mockResolvedValue({ id: '11', favorited: false })
  vi.mocked(discoveryApi.setFavorite).mockResolvedValue({ id: '11', favorited: true })
})
async function setup(
  component: Component,
  path = '/competitions',
  loggedIn = false,
  props: Record<string, unknown> = {},
) {
  const pinia = createPinia()
  setActivePinia(pinia)
  const session = useSessionStore()
  session.initialized = true
  if (loggedIn) session.user = { ...profile }
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/competitions', component },
      { path: '/competitions/:id', component: { template: '<p>赛事详情</p>' } },
      { path: '/account/competition-favorites', component },
      { path: '/login', component: { template: '<p>登录</p>' } },
    ],
  })
  await router.push(path)
  const wrapper = mount(component, { props, global: { plugins: [pinia, router] } })
  await flushPromises()
  return { wrapper, router, session }
}
async function click(wrapper: ReturnType<typeof mount>, title: string) {
  const button = wrapper.findAll('button').find((value) => value.text() === title)
  expect(button, title).toBeDefined()
  await button!.trigger('click')
  await flushPromises()
}

describe('discovery filters and private favorites', () => {
  it('round-trips every progress record independently from registration and rejects invalid progress', () => {
    for (const eventProgress of ['UNREPORTED', 'SCHEDULED', 'ONGOING', 'ENDED', 'CANCELLED']) {
      const parsed = readFilters({ eventProgress, registrationStatus: 'OPEN' })
      expect(parsed.error).toBe('')
      expect(filterQuery(parsed.filters)).toEqual({ eventProgress, registrationStatus: 'OPEN' })
    }
    expect(readFilters({ eventProgress: 'UNKNOWN' }).error).toContain('赛事进行状态')
    expect(readFilters({ eventProgress: ['ENDED', 'ONGOING'] }).error).toContain('只能填写一个值')
    expect(filterQuery(defaultFilters())).not.toHaveProperty('eventProgress')
  })
  it('restores progress in the selector, submits at page one, and clears it on reset', async () => {
    const { wrapper, router } = await setup(
      PublicCompetitionListPage,
      '/competitions?eventProgress=ONGOING&page=2',
    )
    const select = wrapper
      .findAll('select')
      .find((s) => s.find('option[value="UNREPORTED"]').exists())!
    expect((select.element as HTMLSelectElement).value).toBe('ONGOING')
    await select.setValue('ENDED')
    expect(discoveryApi.list).toHaveBeenCalledTimes(1)
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(router.currentRoute.value.query).toEqual({ eventProgress: 'ENDED' })
    expect(discoveryApi.list).toHaveBeenLastCalledWith(
      expect.objectContaining({ eventProgress: 'ENDED', page: 1 }),
    )
    await click(wrapper, '重置筛选')
    expect(router.currentRoute.value.query).toEqual({})
    expect((select.element as HTMLSelectElement).value).toBe('')
  })
  it('keeps the original deadline instant until edited, and converts Beijing inclusive days to half-open bounds', async () => {
    const original = '2027-01-01T16:22:11.982011Z'
    const { wrapper, router } = await setup(
      PublicCompetitionListPage,
      '/competitions?closesFrom=' + original,
    )
    expect((wrapper.get('input[type=datetime-local]').element as HTMLInputElement).value).toBe(
      '2027-01-02T00:22:11',
    )
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(router.currentRoute.value.query.closesFrom).toBe(original)
    await click(wrapper, '改为整天')
    const dates = wrapper.findAll('input[type=date]')
    expect((dates[0].element as HTMLInputElement).value).toBe('2027-01-02')
    await dates[1].setValue('2027-01-03')
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(router.currentRoute.value.query).toEqual({
      closesFrom: '2027-01-02T00:00:00+08:00',
      closesBefore: '2027-01-04T00:00:00+08:00',
    })
    await click(wrapper, '清空时间')
    expect(
      wrapper.findAll('input[type=date]').map((n) => (n.element as HTMLInputElement).value),
    ).toEqual(['', ''])
  })
  it('distinguishes valid sub-millisecond ranges and rejects rolled-over or invalid calendar instants', () => {
    const pair = {
      ...defaultFilters(),
      closesFrom: '2028-02-29T16:00:00.000001Z',
      closesBefore: '2028-03-01T00:00:00.000002+08:00',
    }
    expect(validateFilters(pair)).toBe('')
    expect(
      validateFilters({ ...pair, closesFrom: pair.closesBefore, closesBefore: pair.closesFrom }),
    ).toContain('早于')
    for (const value of [
      '2026-02-29T01:00:00Z',
      '2027-04-31T01:30:00Z',
      '2026-01-01T12:00:00+18:01',
      '2026-01-31T24:30:00Z',
    ])
      expect(validateFilters({ ...pair, closesFrom: value })).toContain('时间无效')
    expect(boundValue('9999-12-31', true, false)).toBe('9999-12-31T16:00:00Z')
  })
  it('supports 7 and 30 day ranges and validates order and zone independent day boundaries', async () => {
    expect(preciseBound('2026-12-31T16:00:00Z')).toBe(false)
    expect(preciseBound('2026-12-31T16:00:00.000005Z')).toBe(true)
    expect(calendarValue('2026-12-31T16:00:00Z', true, false)).toBe('2026-12-31')
    expect(boundValue('2028-02-29', true, false)).toBe('2028-03-01T00:00:00+08:00')
    expect(boundValue('2027-01-02T06:00', true, true)).toBe('2027-01-02T06:00:00+08:00')
    expect(nextDays(7, Date.parse('2026-12-30T18:30:00Z'))).toEqual([
      '2026-12-31T02:30:00+08:00',
      '2027-01-07T02:30:00+08:00',
    ])
    const { wrapper, router } = await setup(PublicCompetitionListPage, '/competitions?q=abc&page=2')
    for (const days of [7, 30]) {
      await click(wrapper, '未来 ' + days + ' 天')
      expect(wrapper.findAll('input[type=datetime-local]')).toHaveLength(2)
      await wrapper.get('form').trigger('submit')
      await flushPromises()
      const q = router.currentRoute.value.query
      expect(q.page).toBeUndefined()
      expect(q.q).toBe('abc')
      expect(Date.parse(String(q.closesBefore)) - Date.parse(String(q.closesFrom))).toBe(
        days * 86400000,
      )
    }
  })
  it('restricts teams on the server, preserves the filter across pages and clears it for individual events', async () => {
    vi.mocked(discoveryApi.list).mockResolvedValue({
      ...page,
      total: 25,
      items: [{ ...item, entryMode: 'TEAM', teamCreationStatus: 'AVAILABLE' }],
    })
    const { wrapper, router } = await setup(PublicCompetitionListPage, '/competitions')
    await wrapper.get('.team-filter input').setValue(true)
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(router.currentRoute.value.query.teamCreatable).toBe('true')
    expect(wrapper.get('.team-ready').text()).toBe('可建队')
    await click(wrapper, '下一页')
    expect(router.currentRoute.value.query).toEqual({ teamCreatable: 'true', page: '2' })
    const mode = wrapper
      .findAll('select')
      .find((s) => s.find('option[value="INDIVIDUAL"]').exists())!
    await mode.setValue('INDIVIDUAL')
    expect((wrapper.get('.team-filter input').element as HTMLInputElement).checked).toBe(false)
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(router.currentRoute.value.query).toEqual({ entryMode: 'INDIVIDUAL' })
    expect(readFilters({ teamCreatable: '1' }).error).toContain('建队')
    expect(readFilters({ entryMode: 'INDIVIDUAL', teamCreatable: 'true' }).error).toContain(
      '个人赛',
    )
  })
  it('does not query when a saved progress filter is invalid', async () => {
    const { wrapper } = await setup(
      PublicCompetitionListPage,
      '/competitions?eventProgress=ARCHIVED',
    )
    expect(discoveryApi.list).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('赛事进行状态筛选值不正确')
  })
  it('round-trips literal keywords, time offsets and all conditions in URL without inventing missing values', () => {
    const filters = {
      ...defaultFilters(),
      page: 2,
      q: '  竞赛%_!  ',
      categoryCode: 'TECHNOLOGY',
      location: '上海',
      entryMode: 'TEAM',
      locationMode: 'OFFLINE',
      registrationStatus: 'OPEN',
      closesFrom: '2026-11-05T00:00:00+08:00',
      closesBefore: '2026-12-01T00:00:00+08:00',
      sort: 'DEADLINE_ASC' as const,
    }
    const query = filterQuery(filters)
    expect(readFilters(query as Record<string, string>).filters).toEqual({
      ...filters,
      q: '竞赛%_!',
    })
    expect(readFilters({ page: ['1', '2'] }).error).toContain('只能填写一个值')
    expect(validateFilters({ ...filters, closesBefore: filters.closesFrom })).toContain('早于')
    expect(validateFilters({ ...filters, q: '学'.repeat(101) })).toContain('100')
    expect(readFilters({ registrationStatus: 'SUSPENDED' }).error).toBe('')
    expect(readFilters({ registrationStatus: 'INVALID' }).error).toContain('筛选值不正确')
  })
  it('reads saved filters, changes them only on submit, and resets URL and results', async () => {
    const { wrapper, router } = await setup(
      PublicCompetitionListPage,
      '/competitions?q=old&categoryCode=TECHNOLOGY&page=2',
    )
    expect(discoveryApi.list).toHaveBeenLastCalledWith(
      expect.objectContaining({ q: 'old', categoryCode: 'TECHNOLOGY', page: 2 }),
    )
    await wrapper.get('input[type=search]').setValue('new%_!')
    expect(discoveryApi.list).toHaveBeenCalledTimes(1)
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(router.currentRoute.value.query).toEqual({ q: 'new%_!', categoryCode: 'TECHNOLOGY' })
    expect(discoveryApi.list).toHaveBeenLastCalledWith(
      expect.objectContaining({ q: 'new%_!', page: 1 }),
    )
    await click(wrapper, '重置筛选')
    expect(router.currentRoute.value.query).toEqual({})
    expect((wrapper.get('input[type=search]').element as HTMLInputElement).value).toBe('')
  })
  it('restores history and never renders a late response for an older query', async () => {
    const delayed = deferred<DiscoveryPage>()
    vi.mocked(discoveryApi.list)
      .mockReturnValueOnce(delayed.promise)
      .mockResolvedValue({ ...page, items: [{ ...item, title: '新查询结果' }] })
    const { wrapper, router } = await setup(PublicCompetitionListPage, '/competitions?q=old')
    await router.push('/competitions?q=new')
    await flushPromises()
    delayed.resolve({ ...page, items: [{ ...item, title: '旧请求迟到结果' }] })
    await flushPromises()
    expect(wrapper.text()).toContain('新查询结果')
    expect(wrapper.text()).not.toContain('旧请求迟到结果')
    router.back()
    await flushPromises()
    expect((wrapper.get('input[type=search]').element as HTMLInputElement).value).toBe('old')
  })
  it('rejects malformed URL filters without sending a public query', async () => {
    const { wrapper } = await setup(PublicCompetitionListPage, '/competitions?page=-1')
    expect(discoveryApi.list).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('有效正整数')
    await click(wrapper, '重置筛选')
    expect(discoveryApi.list).toHaveBeenCalledTimes(1)
  })
  it('distinguishes a failed query from empty results and offers an explicit retry', async () => {
    vi.mocked(discoveryApi.list)
      .mockRejectedValueOnce(new ApiError(503, { code: 'UNAVAILABLE', message: '服务暂不可用' }))
      .mockResolvedValue({ ...page, items: [], total: 0 })
    const { wrapper } = await setup(PublicCompetitionListPage)
    expect(wrapper.text()).toContain('服务暂不可用')
    expect(wrapper.text()).not.toContain('没有符合条件')
    await click(wrapper, '重新加载')
    expect(wrapper.text()).toContain('没有符合条件的公开赛事')
  })
  it('does not request private state for guests', async () => {
    const button = await setup(FavoriteButton, '/competitions', false, { id: '11' })
    expect(button.wrapper.text()).toContain('登录后收藏')
    expect(discoveryApi.favoriteState).not.toHaveBeenCalled()
    const list = await setup(FavoriteListPage, '/account/competition-favorites')
    expect(list.wrapper.text()).toContain('登录后继续')
    expect(discoveryApi.favorites).not.toHaveBeenCalled()
  })
  it('updates favorite state only after a successful server response and retains retryable errors', async () => {
    vi.mocked(discoveryApi.setFavorite)
      .mockRejectedValueOnce(new ApiError(503, { code: 'UNAVAILABLE', message: '收藏暂时失败' }))
      .mockResolvedValue({ id: '11', favorited: true })
    const { wrapper } = await setup(FavoriteButton, '/competitions', true, { id: '11' })
    await click(wrapper, '收藏赛事')
    expect(wrapper.text()).toContain('收藏暂时失败')
    expect(wrapper.text()).toContain('收藏赛事')
    await click(wrapper, '收藏赛事')
    expect(wrapper.text()).toContain('取消收藏')
    expect(discoveryApi.setFavorite).toHaveBeenLastCalledWith('11', true)
  })
  it('discards a favorite write after the same user logs in again', async () => {
    const delayed = deferred<FavoriteState>()
    vi.mocked(discoveryApi.setFavorite).mockReturnValueOnce(delayed.promise)
    const { wrapper, session } = await setup(FavoriteButton, '/competitions', true, { id: '11' })
    await click(wrapper, '收藏赛事')
    session.authGeneration++
    await flushPromises()
    delayed.resolve({ id: '11', favorited: true })
    await flushPromises()
    expect(wrapper.text()).toContain('收藏赛事')
    expect(wrapper.text()).not.toContain('取消收藏')
  })
  it('discards a late favorite read after moving to another event', async () => {
    const delayed = deferred<FavoriteState>()
    vi.mocked(discoveryApi.favoriteState)
      .mockReturnValueOnce(delayed.promise)
      .mockResolvedValue({ id: '22', favorited: false })
    const { wrapper } = await setup(FavoriteButton, '/competitions', true, { id: '11' })
    await wrapper.setProps({ id: '22' })
    await flushPromises()
    delayed.resolve({ id: '11', favorited: true })
    await flushPromises()
    expect(wrapper.text()).toContain('收藏赛事')
    expect(discoveryApi.favoriteState).toHaveBeenLastCalledWith('22')
  })
  it('clears unavailable state and directs existing favorites to the private list', async () => {
    vi.mocked(discoveryApi.setFavorite).mockRejectedValueOnce(
      new ApiError(404, { code: 'NOT_FOUND', message: '赛事暂不可公开' }),
    )
    const { wrapper } = await setup(FavoriteButton, '/competitions', true, { id: '11' })
    await click(wrapper, '收藏赛事')
    expect(wrapper.text()).toContain('我的收藏')
    expect(wrapper.find('button').exists()).toBe(false)
  })
  it('renders only a generic placeholder for unavailable favorites and permits cancellation', async () => {
    vi.mocked(discoveryApi.favorites)
      .mockResolvedValueOnce({
        ...favorites,
        items: [
          { id: '11', available: false, competition: null, favoritedAt: '2026-11-05T00:00:00Z' },
        ],
      })
      .mockResolvedValue({ ...favorites, items: [], total: 0 })
    vi.mocked(discoveryApi.setFavorite).mockResolvedValue({ id: '11', favorited: false })
    const { wrapper } = await setup(FavoriteListPage, '/account/competition-favorites', true)
    expect(wrapper.text()).toContain('赛事暂不可查看')
    expect(wrapper.text()).not.toContain(item.title)
    expect(wrapper.find('a[href="/competitions/11"]').exists()).toBe(false)
    await click(wrapper, '取消收藏')
    expect(discoveryApi.setFavorite).toHaveBeenCalledWith('11', false)
    expect(wrapper.text()).toContain('暂无收藏')
  })
  it('clears the old user list immediately and ignores a late private list', async () => {
    const delayed = deferred<FavoritePage>()
    vi.mocked(discoveryApi.favorites)
      .mockReturnValueOnce(delayed.promise)
      .mockResolvedValue({ ...favorites, items: [], total: 0 })
    const { wrapper, session } = await setup(
      FavoriteListPage,
      '/account/competition-favorites',
      true,
    )
    session.user = { ...profile, id: '2' }
    await flushPromises()
    delayed.resolve(favorites)
    await flushPromises()
    expect(wrapper.text()).toContain('暂无收藏')
    expect(wrapper.text()).not.toContain(item.title)
  })
})
